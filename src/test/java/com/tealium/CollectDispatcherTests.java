package com.tealium;

import com.fasterxml.jackson.jr.ob.JSON;
import mockwebserver3.MockResponse;
import mockwebserver3.MockWebServer;
import mockwebserver3.RecordedRequest;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.net.MalformedURLException;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

/**
 * Test logic related to CollectDispatcher
 *
 * Jason Koo, Chad Hartman, Karen Tamayo, Merritt Tidwell, Chris Anderberg
 */
public class CollectDispatcherTests {

    private MockWebServer server;

    @Before
    public void setUp() throws Exception {
        server = new MockWebServer();
        server.start();
    }

    @After
    public void tearDown() {
        server.close();
    }

    // SIMPLE START UP TEST
    @Test
    public void testInit() {
        new CollectDispatcher(server.url("/event").toString(), TestLibraryContext.newInstance(), 3000);
    }

    // MALFORMED ENDPOINT TESTS

    @Test
    public void testEndpointWithSpaceFailsAsMalformedUrl() {
        assertMalformedEndpointFails("http://local host/event");
    }

    @Test
    public void testRelativeEndpointFailsAsMalformedUrl() {
        assertMalformedEndpointFails("/event");
    }

    @Test
    public void testEndpointWithUnknownSchemeFailsAsMalformedUrl() {
        assertMalformedEndpointFails("foo://localhost/event");
    }

    private void assertMalformedEndpointFails(String endpoint) {
        CollectDispatcher collect = new CollectDispatcher(endpoint, TestLibraryContext.newInstance(), 3000);

        RecordingDispatchCallback callback = new RecordingDispatchCallback();

        CollectDispatchException thrown = assertThrows(CollectDispatchException.class,
                () -> collect.dispatch(new Udo(), callback));

        assertTrue(thrown.getCause() instanceof MalformedURLException);
        assertEquals(1, callback.getCallCount());
        assertFalse(callback.isSuccess());
        assertEquals("com.tealium.CollectDispatchException: Dispatch failed because connection url is malformed",
                callback.getError());
        assertEquals(0, server.getRequestCount());
    }

    // DISPATCH TESTS
    @Test
    public void testSuccessfulDispatch() throws Exception {
        server.enqueue(new MockResponse.Builder().code(200).build());

        CollectDispatcher collect = new CollectDispatcher(server.url("/event").toString(),
                TestLibraryContext.newInstance(), 3000);

        RecordingDispatchCallback callback = new RecordingDispatchCallback();

        Udo data = new Udo();
        data.put("autotracked", "false");
        data.put("tealium_account", "tealiummobile");
        data.put("tealium_profile", "demo");
        data.put("tealium_visitor_id", "612040730c8c11e6b4cbtest329f41b7");
        data.put("tealium_vid", "612040730c8c11e6b4cbtest329f41b7");
        collect.dispatch(data, callback);

        assertEquals(1, callback.getCallCount());
        assertTrue(callback.isSuccess());

        RecordedRequest recordedRequest = server.takeRequest(5, TimeUnit.SECONDS);
        assertNotNull(recordedRequest);
        assertEquals("POST", recordedRequest.getMethod());
        assertEquals("application/json; charset=UTF-8", recordedRequest.getHeaders().get("Content-Type"));

        String requestBody = recordedRequest.getBody().utf8();
        Map<String, Object> bodyMap = JSON.std.mapFrom(requestBody);
        for (Map.Entry<String, Object> entry : data.entrySet()) {
            assertEquals(entry.getValue(), bodyMap.get(entry.getKey()));
        }
    }

    @Test
    public void testServerErrorCallsCallbackWithFailure() throws Exception {
        server.enqueue(new MockResponse.Builder().code(500).build());

        CollectDispatcher collect = new CollectDispatcher(server.url("/event").toString(),
                TestLibraryContext.newInstance(), 3000);

        RecordingDispatchCallback callback = new RecordingDispatchCallback();

        collect.dispatch(new Udo(), callback);

        assertEquals(1, callback.getCallCount());
        assertFalse(callback.isSuccess());
    }

    @Test
    public void testReadTimeoutCallsCallbackWithFailureAndReturnsBeforeServerDelay() throws Exception {
        // the server waits well past the dispatcher's read timeout before sending response headers
        server.enqueue(new MockResponse.Builder()
                .code(200)
                .headersDelay(1, TimeUnit.SECONDS)
                .build());

        CollectDispatcher collect = new CollectDispatcher(server.url("/event").toString(),
                TestLibraryContext.newInstance(), 200);

        RecordingDispatchCallback callback = new RecordingDispatchCallback();

        long start = System.nanoTime();
        collect.dispatch(new Udo(), callback);
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

        assertEquals(1, callback.getCallCount());
        assertFalse(callback.isSuccess());
        assertEquals("com.tealium.FailedConnectionException: Could not get response from server: "
                        + "java.net.SocketTimeoutException: Read timed out",
                callback.getError());
        // bounded by the 200ms read timeout, well short of the server's 1000ms headers delay
        assertTrue("dispatch took " + elapsedMs + "ms, expected it to be bounded by the read timeout",
                elapsedMs < 600);
    }

    @Test
    public void testClosedPortCallsCallbackWithFailure() throws Exception {
        int closedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }

        CollectDispatcher collect = new CollectDispatcher("http://localhost:" + closedPort + "/event",
                TestLibraryContext.newInstance(), 3000);

        RecordingDispatchCallback callback = new RecordingDispatchCallback();

        collect.dispatch(new Udo(), callback);

        assertEquals(1, callback.getCallCount());
        assertFalse(callback.isSuccess());
        assertEquals("com.tealium.FailedConnectionException: Could not open connection with server: "
                        + "java.net.ConnectException: Connection refused",
                callback.getError());
    }

    // LOGGING TESTS
    @Test
    public void testFailedConnectionIsLoggedWhenCallbackIsNull() throws Exception {
        int closedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        CollectDispatcher collect = newDispatcher("http://localhost:" + closedPort + "/event", output);

        collect.dispatch(new Udo(), null);

        assertTrue(logged(output).contains(FailedConnectionException.class.getName()));
    }

    @Test
    public void testRejectedRequestIsLoggedWhenCallbackIsNull() throws Exception {
        server.enqueue(new MockResponse.Builder()
                .code(400)
                .addHeader("x-error", "invalid payload")
                .build());

        ByteArrayOutputStream output = new ByteArrayOutputStream();
        CollectDispatcher collect = newDispatcher(server.url("/event").toString(), output);

        collect.dispatch(new Udo(), null);

        assertTrue(logged(output).contains("Response code 400; x-error: invalid payload"));
    }

    @Test
    public void testSuccessfulDispatchLogsNothing() throws Exception {
        server.enqueue(new MockResponse.Builder().code(200).build());

        ByteArrayOutputStream output = new ByteArrayOutputStream();
        CollectDispatcher collect = newDispatcher(server.url("/event").toString(), output);

        collect.dispatch(new Udo(), null);

        assertEquals("", logged(output));
    }

    private static CollectDispatcher newDispatcher(String endpoint, ByteArrayOutputStream output) {
        Logger logger = new Logger(LogLevel.VERBOSE, new PrintStream(output, true));
        return new CollectDispatcher(endpoint, TestLibraryContext.newInstance(logger), 3000);
    }

    private static String logged(ByteArrayOutputStream output) {
        return new String(output.toByteArray(), StandardCharsets.UTF_8);
    }
}

package com.tealium;

import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import com.fasterxml.jackson.jr.ob.JSON;
import mockwebserver3.MockResponse;
import mockwebserver3.MockWebServer;
import mockwebserver3.RecordedRequest;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;


import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * Test logic related to Tealium
 *
 * Jason Koo, Chad Hartman, Karen Tamayo, Merritt Tidwell, Chris Anderberg
 */
public class TealiumTests {

    private MockWebServer server;

    @Before
    public void setUp() throws Exception {
        server = new MockWebServer();
        server.start();
        Files.deleteIfExists(configKeysFile());
    }

    @After
    public void tearDown() throws Exception {
        server.close();
        Files.deleteIfExists(configKeysFile());
    }

    @Test
    public void testTealiumInit() {
        new Tealium.Builder("tealiummobile", "main").build();
    }

    @Test
    public void testTealiumInitWithLogLevel() {
        new Tealium.Builder("tealiummobile", "main")
                .setLogLevel(LogLevel.WARNINGS)
                .build();

    }

    // TIMEOUT VALIDATION TESTS

    @Test
    public void testSetTimeoutZeroThrows() {
        assertThrows(IllegalArgumentException.class,
                () -> new Tealium.Builder("tealiummobile", "main").setTimeout(0));
    }

    @Test
    public void testSetTimeoutNegativeThrows() {
        assertThrows(IllegalArgumentException.class,
                () -> new Tealium.Builder("tealiummobile", "main").setTimeout(-1));
    }

    @Test
    public void testSetConnectTimeoutZeroThrows() {
        assertThrows(IllegalArgumentException.class,
                () -> new Tealium.Builder("tealiummobile", "main").setConnectTimeout(0));
    }

    @Test
    public void testSetConnectTimeoutNegativeThrows() {
        assertThrows(IllegalArgumentException.class,
                () -> new Tealium.Builder("tealiummobile", "main").setConnectTimeout(-1));
    }

    // TIMEOUT PLUMBING TESTS (Builder -> CollectDispatcher)

    @Test
    public void testDefaultBuilderNeverSetsConnectTimeoutAndUsesDefaultReadTimeout() throws Exception {
        Tealium tealium = new Tealium.Builder("tealiummobile", "main").build();
        HttpURLConnection connection = mock(HttpURLConnection.class);

        tealium.getCollectDispatcher().configureConnection(connection);

        verify(connection, never()).setConnectTimeout(anyInt());
        verify(connection).setReadTimeout(5000);
    }

    @Test
    public void testSetConnectTimeoutIsPassedToConnection() throws Exception {
        Tealium tealium = new Tealium.Builder("tealiummobile", "main")
                .setConnectTimeout(3000)
                .build();
        HttpURLConnection connection = mock(HttpURLConnection.class);

        tealium.getCollectDispatcher().configureConnection(connection);

        verify(connection).setConnectTimeout(3000);
    }

    @Test
    public void testSetTimeoutIsPassedToConnectionAsReadTimeout() throws Exception {
        Tealium tealium = new Tealium.Builder("tealiummobile", "main")
                .setTimeout(1234)
                .build();
        HttpURLConnection connection = mock(HttpURLConnection.class);

        tealium.getCollectDispatcher().configureConnection(connection);

        verify(connection).setReadTimeout(1234);
    }

    @Test
    public void testTrackPayloadContainsStandardKeysAndNoVisitorId() {
        server.enqueue(new MockResponse.Builder().code(200).build());

        // create a fake persistent data that just returns the default data
        PersistentUdo persistentUdoFake = new PersistentUdo(null) {
            @Override
            public Udo readOrCreateUdo(Udo defaultData) {
                return defaultData;
            }

            @Override
            public void writeData(Udo data) {

            }
        };

        RecordingDispatchCallback callback = new RecordingDispatchCallback();
        Tealium tealium = buildTealium(persistentUdoFake);

        tealium.track("test", null, callback);

        // Keys and values should have been checked by other class tests - just double-checking keys here
        assertEquals(1, callback.getCallCount());
        Udo payload = callback.getPayload();
        for (String key : new String[] { "event_name", "tealium_account", "tealium_environment",
                "tealium_datasource", "tealium_event", "tealium_event_type", "tealium_library_name",
                "tealium_library_version", "tealium_profile", "tealium_random", "tealium_session_id",
                "tealium_timestamp_epoch" }) {
            assertTrue("missing " + key, payload.containsKey(key));
        }
        assertFalse(payload.containsKey("tealium_visitor_id"));
        assertFalse(payload.containsKey("tealium_vid"));
    }

    @Test
    public void testTrackDoesNotAddEventDataToPersistentData() {
        server.enqueue(new MockResponse.Builder().code(200).build());

        Udo event = new Udo();
        event.put("event_data", "event_value");

        Tealium tealium = buildTealium(TestUtils.dummyPersistentUdo());
        RecordingDispatchCallback callback = new RecordingDispatchCallback();

        tealium.track("test", event, callback);

        assertEquals(1, callback.getCallCount());
        Udo persistentData = tealium.getDataManager().getPersistentData();
        assertNotSame(callback.getPayload(), persistentData);
        assertFalse(persistentData.containsKey("event_data"));
    }

    @Test
    public void testTrackSendsMergedPayloadToServer() throws Exception {
        server.enqueue(new MockResponse.Builder().code(200).build());

        // fake persistent data that returns the default data plus a marker key, so we can confirm it
        // ends up in the dispatched payload alongside the event data and account/profile.
        PersistentUdo persistentUdoFake = new PersistentUdo(null) {
            @Override
            public Udo readOrCreateUdo(Udo defaultData) {
                defaultData.put("custom_persistent_key", "custom_persistent_value");
                return defaultData;
            }

            @Override
            public void writeData(Udo data) {

            }
        };

        Tealium tealium = buildTealium(persistentUdoFake);

        Udo eventData = new Udo();
        eventData.put("event_data", "event_value");

        RecordingDispatchCallback callback = new RecordingDispatchCallback();
        tealium.track("test", eventData, callback);

        assertEquals(1, callback.getCallCount());
        assertTrue(callback.isSuccess());

        RecordedRequest recordedRequest = server.takeRequest(5, TimeUnit.SECONDS);
        assertNotNull(recordedRequest);
        Map<String, Object> bodyMap = JSON.std.mapFrom(recordedRequest.getBody().utf8());

        assertEquals("event_value", bodyMap.get("event_data"));
        assertEquals("tealiummobile", bodyMap.get("tealium_account"));
        assertEquals("demo", bodyMap.get("tealium_profile"));
        assertEquals("custom_persistent_value", bodyMap.get("custom_persistent_key"));
    }

    // CONFIG KEYS: taken from the Builder on every track, whatever the persisted file holds

    @Test
    public void testRebuildWithDifferentEnvironmentSendsNewEnvironment() throws Exception {
        Map<String, Object> devPayload = trackAndGetPayload(buildTealiumWithFile("dev", null), null);
        Map<String, Object> prodPayload = trackAndGetPayload(buildTealiumWithFile("prod", null), null);

        assertEquals("dev", devPayload.get("tealium_environment"));
        assertEquals("prod", prodPayload.get("tealium_environment"));
    }

    @Test
    public void testStaleLibraryKeysInFileSendCurrentLibraryKeys() throws Exception {
        writeConfigKeysFile("{\"tealium_library_name\":\"stale\",\"tealium_library_version\":\"1.3.2\"}");

        Map<String, Object> payload = trackAndGetPayload(buildTealiumWithFile(null, null), null);

        assertEquals(LibraryContext.name, payload.get("tealium_library_name"));
        assertEquals(LibraryContext.version, payload.get("tealium_library_version"));
    }

    @Test
    public void testUnconfiguredEnvironmentAndDatasourceAreNotSentEvenIfPersisted() throws Exception {
        writeConfigKeysFile("{\"tealium_environment\":\"dev\",\"tealium_datasource\":\"stale_ds\"}");

        Map<String, Object> payload = trackAndGetPayload(buildTealiumWithFile(null, null), null);

        assertFalse(payload.containsKey("tealium_environment"));
        assertFalse(payload.containsKey("tealium_datasource"));
    }

    @Test
    public void testEmptyEnvironmentAndDatasourceAreSentAsEmpty() throws Exception {
        writeConfigKeysFile("{\"tealium_environment\":\"dev\",\"tealium_datasource\":\"stale_ds\"}");

        Map<String, Object> payload = trackAndGetPayload(buildTealiumWithFile("", ""), null);

        assertEquals("", payload.get("tealium_environment"));
        assertEquals("", payload.get("tealium_datasource"));
    }

    @Test
    public void testPersistedAccountAndProfileAreReplacedByConfiguredOnes() throws Exception {
        writeConfigKeysFile("{\"tealium_account\":\"stale_account\",\"tealium_profile\":\"stale_profile\"}");

        Map<String, Object> payload = trackAndGetPayload(buildTealiumWithFile(null, null), null);

        assertEquals(CONFIG_KEYS_ACCOUNT, payload.get("tealium_account"));
        assertEquals(CONFIG_KEYS_PROFILE, payload.get("tealium_profile"));
    }

    @Test
    public void testEventDataOverridesConfigKeys() throws Exception {
        Udo eventData = new Udo();
        eventData.put("tealium_account", "event_account");
        eventData.put("tealium_profile", "event_profile");
        eventData.put("tealium_environment", "event_env");
        eventData.put("tealium_datasource", "event_ds");
        eventData.put("tealium_library_name", "event_name");
        eventData.put("tealium_library_version", "event_version");

        Map<String, Object> payload = trackAndGetPayload(buildTealiumWithFile("prod", "config_ds"), eventData);

        assertEquals("event_account", payload.get("tealium_account"));
        assertEquals("event_profile", payload.get("tealium_profile"));
        assertEquals("event_env", payload.get("tealium_environment"));
        assertEquals("event_ds", payload.get("tealium_datasource"));
        assertEquals("event_name", payload.get("tealium_library_name"));
        assertEquals("event_version", payload.get("tealium_library_version"));
    }

    @Test
    public void testTrackLeavesPersistedFileUnchanged() throws Exception {
        writeConfigKeysFile("{\"tealium_account\":\"stale_account\",\"tealium_profile\":\"stale_profile\","
                + "\"tealium_environment\":\"dev\",\"tealium_datasource\":\"stale_ds\","
                + "\"tealium_library_name\":\"java\",\"tealium_library_version\":\"1.3.2\"}");
        byte[] before = Files.readAllBytes(configKeysFile());

        Tealium tealium = buildTealiumWithFile("prod", "config_ds");
        trackAndGetPayload(tealium, null);

        assertArrayEquals(before, Files.readAllBytes(configKeysFile()));
        assertEquals("dev", tealium.getDataManager().getPersistentData().get("tealium_environment"));
    }

    // =========================================================================
    // HELPERS
    // =========================================================================

    private static final String CONFIG_KEYS_ACCOUNT = "tealiummobile";
    private static final String CONFIG_KEYS_PROFILE = "configkeys";

    private static Path configKeysFile() {
        return Paths.get(System.getProperty("user.home"), ".tealium",
                CONFIG_KEYS_ACCOUNT + "." + CONFIG_KEYS_PROFILE + ".data");
    }

    private static void writeConfigKeysFile(String json) throws Exception {
        Files.createDirectories(configKeysFile().getParent());
        Files.write(configKeysFile(), json.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Builds an instance that uses the real persisted file for {@link #CONFIG_KEYS_ACCOUNT} and
     * {@link #CONFIG_KEYS_PROFILE} under the test {@code user.home}, and dispatches to the MockWebServer.
     */
    @SuppressWarnings("deprecation")
    private Tealium buildTealiumWithFile(String environment, String datasource) {
        CollectDispatcher collectDispatcher = new CollectDispatcher(server.url("/event").toString(),
                TestLibraryContext.newInstance(), 3000);

        Tealium.Builder builder = new Tealium.Builder(CONFIG_KEYS_ACCOUNT, CONFIG_KEYS_PROFILE)
                .setCollectDispatcher(collectDispatcher);
        if (environment != null) {
            builder.setEnvironment(environment);
        }
        if (datasource != null) {
            builder.setDatasource(datasource);
        }
        return builder.build();
    }

    private Map<String, Object> trackAndGetPayload(Tealium tealium, Udo eventData) throws Exception {
        server.enqueue(new MockResponse.Builder().code(200).build());

        RecordingDispatchCallback callback = new RecordingDispatchCallback();
        tealium.track("test", eventData, callback);
        assertEquals(1, callback.getCallCount());
        assertTrue(callback.isSuccess());

        RecordedRequest recordedRequest = server.takeRequest(5, TimeUnit.SECONDS);
        assertNotNull(recordedRequest);
        return JSON.std.mapFrom(recordedRequest.getBody().utf8());
    }

    @SuppressWarnings("deprecation")
    private Tealium buildTealium(PersistentUdo persistentData) {
        CollectDispatcher collectDispatcher = new CollectDispatcher(server.url("/event").toString(),
                TestLibraryContext.newInstance(), 3000);

        return new Tealium.Builder("tealiummobile", "demo")
                .setEnvironment("env")
                .setDatasource("datasource")
                .setCollectDispatcher(collectDispatcher)
                .setPersistentData(persistentData)
                .build();
    }

}

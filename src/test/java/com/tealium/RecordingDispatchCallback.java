package com.tealium;

import java.util.Map;

/**
 * Records the result of a dispatch, like the example app's {@code CapturingDispatchCallback}. The SDK calls back
 * synchronously on the caller's thread, so the result can be read as soon as {@code track} or {@code dispatch}
 * returns.
 */
final class RecordingDispatchCallback implements Tealium.DispatchCallback {
    private int callCount;
    private boolean success;
    private Map<String, Object> info;
    private String error;

    @Override
    public void dispatchComplete(boolean success, Map<String, Object> info, String error) {
        this.callCount++;
        this.success = success;
        this.info = info;
        this.error = error;
    }

    int getCallCount() {
        return callCount;
    }

    boolean isSuccess() {
        return success;
    }

    Map<String, Object> getInfo() {
        return info;
    }

    String getError() {
        return error;
    }

    /**
     * @return The payload the dispatcher reported in the callback info.
     */
    Udo getPayload() {
        return (Udo) info.get(DataManager.InfoKey.PAYLOAD);
    }
}

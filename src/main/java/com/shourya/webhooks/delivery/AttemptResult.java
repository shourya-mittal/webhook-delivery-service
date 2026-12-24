package com.shourya.webhooks.delivery;

/** How one HTTP attempt went. statusCode is null when no response arrived. */
record AttemptResult(Integer statusCode, String error, int durationMs) {

    boolean succeeded() {
        return error == null;
    }
}

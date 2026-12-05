package com.slowdns.connect;

record ConnectionSettings(boolean keepAlive, boolean wakeLock, int retryLimit, int retryWaitSeconds) {
    static final ConnectionSettings DEFAULT = new ConnectionSettings(true, true, 5, 2);

    ConnectionSettings {
        if (retryLimit < 0 || retryLimit > 100) throw new IllegalArgumentException("Retry limit must be 0 to 100");
        if (retryWaitSeconds < 1 || retryWaitSeconds > 60) throw new IllegalArgumentException("Retry wait must be 1 to 60 seconds");
    }

    boolean shouldRetry(int failures) { return retryLimit == 0 || failures <= retryLimit; }
    long retryWaitMillis() { return retryWaitSeconds * 1000L; }
}

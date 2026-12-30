package com.wu.sitguard;

/** In-process hand-off from the monitor screen to the session report screen. */
public final class ReportBus {
    public static SessionReport report;

    private ReportBus() {
    }

    public static void clear() {
        report = null;
    }
}

package org.eblocker.server.history;

/** Remove a restored archive staging directory after a failed import projection. */
public final class HistoryRestoreCleanup {
    private HistoryRestoreCleanup() {}

    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("restored history name required");
        HistoryUsb.discardRestored(HistoryUsb.RESTORE, HistoryUsb.rootOwner(), args[0]);
    }
}

package org.eblocker.server.common.data.dns;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Result of reading DNS cache time bins. {@code readOk == false} marks a Redis
 * read failure so callers can report the source as unavailable instead of
 * confusing it with legacy data that has no time bins.
 */
public class DnsCacheBins {

    private final boolean readOk;
    private final List<DnsCacheBin> bins;

    private DnsCacheBins(boolean readOk, List<DnsCacheBin> bins) {
        this.readOk = readOk;
        this.bins = Collections.unmodifiableList(new ArrayList<>(bins));
    }

    public static DnsCacheBins ok(List<DnsCacheBin> bins) {
        return new DnsCacheBins(true, bins != null ? bins : Collections.emptyList());
    }

    public static DnsCacheBins failed() {
        return new DnsCacheBins(false, Collections.emptyList());
    }

    public boolean isReadOk() {
        return readOk;
    }

    public List<DnsCacheBin> getBins() {
        return bins;
    }
}

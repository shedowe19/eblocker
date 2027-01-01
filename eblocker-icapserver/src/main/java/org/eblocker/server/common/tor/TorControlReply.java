package org.eblocker.server.common.tor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Parsed Tor control-protocol reply (control-spec 2.3). Multi-line replies
 * ({@code 250-...}/{@code 250 ...}) and data replies ({@code 250+key=} followed
 * by data lines terminated by a single {@code .} line and a trailing
 * same-code final status line, e.g. {@code 250 OK}) are both collected into
 * unprefixed content lines plus a key/value map for {@code key=value} lines.
 */
public final class TorControlReply {

    public static final int TRANSPORT_FAILURE = -1;

    private final int code;
    private final List<String> lines;
    private final Map<String, String> values;
    private final String errorKey;

    public TorControlReply(int code, List<String> lines, Map<String, String> values, String errorKey) {
        this.code = code;
        this.lines = Collections.unmodifiableList(new ArrayList<>(lines != null ? lines : List.of()));
        this.values = Collections.unmodifiableMap(new LinkedHashMap<>(values != null ? values : Map.of()));
        this.errorKey = errorKey;
    }

    public static TorControlReply failure(String errorKey) {
        return new TorControlReply(TRANSPORT_FAILURE, List.of(), Map.of(),
                errorKey != null ? errorKey : "control_unavailable");
    }

    public int getCode() {
        return code;
    }

    public boolean isOk() {
        return code == 250;
    }

    public List<String> getLines() {
        return lines;
    }

    public Map<String, String> getValues() {
        return values;
    }

    public String getValue(String key) {
        return values.get(key);
    }

    public String getErrorKey() {
        return errorKey;
    }
}

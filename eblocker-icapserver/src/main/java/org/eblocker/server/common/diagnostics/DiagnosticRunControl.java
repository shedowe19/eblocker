package org.eblocker.server.common.diagnostics;

import java.util.Map;

/**
 * State transitions a runner may request while {@code onSync} is called under
 * the run service lock. All results/links are optional metadata; transitions
 * are applied only while the run is still active.
 */
public interface DiagnosticRunControl {

    void complete(Map<String, Object> result, Map<String, String> links);

    void fail(String errorKey, Map<String, Object> result, Map<String, String> links);

    void cancel(Map<String, Object> result, Map<String, String> links);

    void expire(Map<String, Object> result, Map<String, String> links);

    void updateResult(Map<String, Object> result, Map<String, String> links);
}

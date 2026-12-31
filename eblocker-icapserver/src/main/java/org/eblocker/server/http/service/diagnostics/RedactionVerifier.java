package org.eblocker.server.http.service.diagnostics;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Post-redaction self-check. Runs SecretGuard again (all profiles) and scans
 * SHORT/SUPPORT output for residual PII patterns and known collected values.
 * Any finding means the section must be withheld fail-closed; findings carry
 * only category labels, never raw values.
 */
final class RedactionVerifier {
    private RedactionVerifier() {
    }

    static final class Result {
        private final boolean clean;
        private final Set<String> categories;

        private Result(boolean clean, Set<String> categories) {
            this.clean = clean;
            this.categories = categories;
        }

        boolean isClean() {
            return clean;
        }

        Set<String> getCategories() {
            return categories;
        }
    }

    private static final Result CLEAN = new Result(true, Collections.emptySet());

    static Result check(String entryName, byte[] content, DiagnosticsProfile profile,
                        RedactionContext context, String systemToken, boolean checkKnownValues) {
        if (content == null) {
            return CLEAN;
        }
        SecretGuard.Result guarded = SecretGuard.sanitize(content, systemToken);
        if (guarded.getRedactions() > 0) {
            Set<String> categories = new LinkedHashSet<>();
            categories.add("secrets");
            return new Result(false, categories);
        }
        if (profile == DiagnosticsProfile.DETAIL) {
            return CLEAN;
        }
        String text = FreeTextRedactor.decode(content);
        Set<String> categories = new LinkedHashSet<>(
                new FreeTextRedactor(context).findResidualCategories(text, entryName, checkKnownValues));
        return categories.isEmpty() ? CLEAN : new Result(false, categories);
    }

    /**
     * Verification for generated metadata (README, manifest, snippets): no raw
     * archive content goes in, so only secret and PII-pattern checks apply.
     */
    static boolean checkGenerated(byte[] content, String systemToken) {
        if (content == null) {
            return true;
        }
        if (SecretGuard.sanitize(content, systemToken).getRedactions() > 0) {
            return false;
        }
        String text = FreeTextRedactor.decode(content);
        Set<String> categories = new FreeTextRedactor(new RedactionContext())
                .findGeneratedResidualCategories(text);
        return categories.isEmpty();
    }
}

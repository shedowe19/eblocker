package org.eblocker.server.common.diagnostics;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReturnToValidatorTest {

    @Test
    void acceptsRelativeRoutesWithQueryAndHash() {
        assertTrue(ReturnToValidator.isValid("/developer?tab=statistics&view=dns&preset=1h"));
        assertTrue(ReturnToValidator.isValid("/settings/#!/developer?tab=statistics&view=dns"));
        assertTrue(ReturnToValidator.isValid("#!/doctor?view=tools&tool=DEVICE_ANALYSIS"));
        assertTrue(ReturnToValidator.isValid("/doctor?tool=device-analysis&returnTo=%2Fdeveloper%3Ftab%3Dstatistics"));
        assertTrue(ReturnToValidator.isValid("#/statistics"));
    }

    @Test
    void rejectsAbsoluteExternalSchemeProtocolRelativeAndTraversal() {
        String[] invalid = {
                null,
                "",
                "https://evil.example/developer",
                "http://evil.example",
                "//evil.example/developer",
                "javascript:alert(1)",
                "data:text/html,<script>alert(1)</script>",
                "/developer/../admin",
                "/developer/..",
                "../admin",
                "/%2e%2e/admin",
                "/%2E%2E/admin",
                "/developer/%252e%252e/admin",
                "\\\\evil.example\\share",
                "/developer?x=\\evil",
                "/developer\n/admin",
                "/developer\r/admin",
                "/developer\t/admin",
                "developer?tab=x",
                "/" + "a".repeat(2049)
        };
        for (String value : invalid) {
            assertFalse(ReturnToValidator.isValid(value), "expected rejection: " + value);
        }
    }
}

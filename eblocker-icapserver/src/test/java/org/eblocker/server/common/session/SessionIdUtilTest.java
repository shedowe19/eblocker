/*
 * Copyright 2024 eBlocker Open Source UG (haftungsbeschraenkt)
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be
 * approved by the European Commission - subsequent versions of the EUPL
 * (the "License"); You may not use this work except in compliance with
 * the License. You may obtain a copy of the License at:
 *
 *   https://joinup.ec.europa.eu/page/eupl-text-11-12
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" basis,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package org.eblocker.server.common.session;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

public class SessionIdUtilTest {

    @Test
    public void getSessionId() {
        String deviceId = "device:abcdef012345";
        String userAgent = "SomeBrowser/1.0";
        Integer userId = 42;
        String sessionId = SessionIdUtil.getSessionId(deviceId, userAgent, userId);
        Assertions.assertEquals(256/8*2, sessionId.length());
        Assertions.assertEquals(sessionId, SessionIdUtil.getSessionId(deviceId, userAgent, userId));
        Assertions.assertNotEquals(sessionId, SessionIdUtil.getSessionId("device:cafecafecafe", userAgent, userId));
        Assertions.assertNotEquals(sessionId, SessionIdUtil.getSessionId(deviceId, "OtherBrowser/1.0", userId));
        Assertions.assertNotEquals(sessionId, SessionIdUtil.getSessionId(deviceId, userAgent, 43));
    }

    @Test
    public void normalizeUserAgent() {
        Assertions.assertNotNull(SessionIdUtil.normalizeUserAgent(null));
        String userAgent = "SomeBrowser/1.0";
        Assertions.assertEquals(userAgent, SessionIdUtil.normalizeUserAgent(userAgent));
    }
}
/*
 * Copyright 2026 eBlocker Open Source GmbH
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be
 * approved by the European Commission - subsequent versions of the EUPL
 * (the "License"); You may not use this work except in compliance with
 * the License. You may obtain a copy of the License at:
 *
 *   https://joinup.ec.europa.eu/page/eupl-text-11-12
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package org.eblocker.server.http.security;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AppContextTest {

    @Test
    void consoleAllowsLegacyAdminAndDashboardRoutes() {
        assertTrue(AppContext.CONSOLE.isValidContextFor("adminconsole.devices.get"));
        assertTrue(AppContext.CONSOLE.isValidContextFor("adminconsole.authentication.renew.route"));
        assertTrue(AppContext.CONSOLE.isValidContextFor("admindashboard.devices.get"));
        assertTrue(AppContext.CONSOLE.isValidContextFor("dashboard.device.get"));
        assertTrue(AppContext.CONSOLE.isValidContextFor("dashboard.vpn.server.status.get"));
    }

    @Test
    void consoleRejectsUnrelatedPublicAndSystemRoutes() {
        assertFalse(AppContext.CONSOLE.isValidContextFor("public.token.get.route"));
        assertFalse(AppContext.CONSOLE.isValidContextFor("public.controlbar.filterlists.get.route"));
        assertFalse(AppContext.CONSOLE.isValidContextFor("controlbar.vpn.profiles.get.route"));
        assertFalse(AppContext.CONSOLE.isValidContextFor("errorpage.vpn.profiles.get.status.device"));
        assertFalse(AppContext.CONSOLE.isValidContextFor("errorpageExclusive.whitelist.set.route"));
        assertFalse(AppContext.CONSOLE.isValidContextFor("static.route"));
        assertFalse(AppContext.CONSOLE.isValidContextFor("system"));
        assertFalse(AppContext.CONSOLE.isValidContextFor("ssl.failed.connections.get"));
        assertFalse(AppContext.CONSOLE.isValidContextFor("advice.reminder.get"));
    }

    @Test
    void publicContextRejectsConsoleRoutes() {
        assertFalse(AppContext.PUBLIC.isValidContextFor("adminconsole.devices.get"));
        assertFalse(AppContext.PUBLIC.isValidContextFor("admindashboard.devices.get"));
        assertFalse(AppContext.PUBLIC.isValidContextFor("dashboard.device.get"));
    }
}

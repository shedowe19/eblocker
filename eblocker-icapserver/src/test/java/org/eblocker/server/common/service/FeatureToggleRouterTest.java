/*
 * Copyright 2023 eBlocker Open Source UG (haftungsbeschraenkt)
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
package org.eblocker.server.common.service;

import org.eblocker.server.common.data.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.junit.jupiter.api.Assertions;
import org.mockito.Mockito;

public class FeatureToggleRouterTest {
    private FeatureToggleRouter featureToggleRouter;
    private DataSource dataSource;

    @BeforeEach
    public void setUp() {
        dataSource = Mockito.mock(DataSource.class);
    }

    @Test
    public void testRouterAdvertisements() {
        setFlags(true, true, false);
        Assertions.assertTrue(featureToggleRouter.shouldSendRouterAdvertisements());

        setFlags(true, false, false);
        Assertions.assertFalse(featureToggleRouter.shouldSendRouterAdvertisements());

        setFlags(false, true, false);
        Assertions.assertFalse(featureToggleRouter.shouldSendRouterAdvertisements());
    }

    @Test
    public void testPrivacyExtensions() {
        setFlags(true, true, true);
        Assertions.assertTrue(featureToggleRouter.arePrivacyExtensionsEnabled());

        setFlags(true, true, false);
        Assertions.assertFalse(featureToggleRouter.arePrivacyExtensionsEnabled());

        setFlags(false, true, true);
        Assertions.assertFalse(featureToggleRouter.arePrivacyExtensionsEnabled());
    }

    private void setFlags(boolean ip6Enabled, boolean rasEnabled, boolean privacyExtensionsEnabled) {
        Mockito.when(dataSource.areRouterAdvertisementsEnabled()).thenReturn(rasEnabled);
        Mockito.when(dataSource.arePrivacyExtensionsEnabled()).thenReturn(privacyExtensionsEnabled);
        featureToggleRouter = new FeatureToggleRouter(dataSource, ip6Enabled);
    }
}

/*
 * Copyright 2020 eBlocker Open Source UG (haftungsbeschraenkt)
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
package org.eblocker.server.http.service;

import org.eblocker.registration.ProductInfo;
import org.eblocker.registration.TosContainer;
import org.eblocker.server.common.registration.DeviceRegistrationProperties;
import org.eblocker.server.common.registration.DeviceRegistrationTestBase;
import org.eblocker.server.common.registration.RegistrationState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class LocalLicenseServiceTest extends DeviceRegistrationTestBase {

    private static final String FALLBACK_ID = "FAMLFT";
    private static final String FALLBACK_NAME = "eBlocker Family Lifetime (Cube)";
    private static final String FALLBACK_FEATURES = "WOL, BAS, PRO, FAM";

    private ProductInfoService productInfoService;
    private AtomicReference<ProductInfo> storedProductInfo;

    @BeforeEach
    public void setUpProductInfo() {
        productInfoService = Mockito.mock(ProductInfoService.class);
        storedProductInfo = new AtomicReference<>();
        Mockito.when(productInfoService.get()).thenAnswer(inv -> storedProductInfo.get());
        Mockito.doAnswer(inv -> {
            storedProductInfo.set(inv.getArgument(0));
            return null;
        }).when(productInfoService).save(Mockito.any(ProductInfo.class));
    }

    @Test
    public void testInitProvisionsFreshDeviceWithLocalLicense() throws Exception {
        DeviceRegistrationProperties properties = createLocalDeviceRegistrationProperties();
        LocalLicenseService service = new LocalLicenseService(FALLBACK_ID, FALLBACK_NAME, FALLBACK_FEATURES,
                properties, productInfoService);

        assertEquals(RegistrationState.OK_UNREGISTERED, properties.getRegistrationState());
        assertEquals("My eBlocker", properties.getDeviceName());
        assertNotNull(properties.getDeviceId());
        assertTrue(properties.isLocalMode());

        service.init();

        assertEquals(RegistrationState.OK_UNREGISTERED, properties.getRegistrationState());
        assertEquals("My eBlocker", properties.getDeviceName());

        ProductInfo saved = storedProductInfo.get();
        assertNotNull(saved);
        assertEquals(FALLBACK_ID, saved.getProductId());
        assertEquals(FALLBACK_NAME, saved.getProductName());
        assertArrayEquals(new String[]{ "WOL", "BAS", "PRO", "FAM" }, saved.getProductFeatures());

        String deviceId = properties.getDeviceId();
        service.init();
        assertEquals(deviceId, properties.getDeviceId());
        assertEquals(RegistrationState.OK_UNREGISTERED, properties.getRegistrationState());
    }

    @Test
    public void testInitProvisionsNewStateFromPropertiesAndStoresProductInfo() {
        DeviceRegistrationProperties properties = Mockito.mock(DeviceRegistrationProperties.class);
        Mockito.when(properties.isLocalMode()).thenReturn(true);
        Mockito.when(properties.getRegistrationState()).thenReturn(RegistrationState.NEW);
        LocalLicenseService service = new LocalLicenseService(FALLBACK_ID, FALLBACK_NAME, FALLBACK_FEATURES,
                properties, productInfoService);

        service.init();

        Mockito.verify(properties).registrationFallback(null);
        ProductInfo saved = storedProductInfo.get();
        assertNotNull(saved);
        assertEquals(FALLBACK_ID, saved.getProductId());
        assertEquals(FALLBACK_NAME, saved.getProductName());
    }

    @Test
    public void testCloudOptInDoesNotProvisionLocalLicense() throws Exception {
        DeviceRegistrationProperties properties = createDeviceRegistrationProperties(REG_TYPE_0, true);
        LocalLicenseService service = new LocalLicenseService(FALLBACK_ID, FALLBACK_NAME, FALLBACK_FEATURES,
                properties, productInfoService);

        service.init();

        assertEquals(RegistrationState.NEW, properties.getRegistrationState());
        Mockito.verifyNoInteractions(productInfoService);
    }

    @Test
    public void testLocalTosContainerIsStaticAndComplete() throws Exception {
        DeviceRegistrationProperties properties = createLocalDeviceRegistrationProperties();
        LocalLicenseService service = new LocalLicenseService(FALLBACK_ID, FALLBACK_NAME, FALLBACK_FEATURES,
                properties, productInfoService);

        TosContainer container = service.getLocalTosContainer();

        assertNotNull(container.getVersion());
        assertNotNull(container.getDate());
        assertNotNull(container.getText());
        assertTrue(container.getText().containsKey("en"));
        assertTrue(container.getText().containsKey("de"));
    }
}

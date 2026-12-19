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
package org.eblocker.server.http.controller.impl;

import org.eblocker.registration.DeviceRegistrationRequest;
import org.eblocker.registration.DeviceRegistrationResponse;
import org.eblocker.registration.ProductInfo;
import org.junit.jupiter.api.Assertions;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.DeviceRegistrationParameters;
import org.eblocker.server.common.registration.DeviceRegistrationClient;
import org.eblocker.server.common.registration.DeviceRegistrationInfo;
import org.eblocker.server.common.registration.DeviceRegistrationProperties;
import org.eblocker.server.common.registration.RegistrationState;
import org.eblocker.server.common.ssl.SslService;
import org.eblocker.server.common.update.SystemUpdater;
import org.eblocker.server.http.service.CustomerInfoService;
import org.eblocker.server.http.service.ProductInfoService;
import org.eblocker.server.http.service.RegistrationServiceAvailabilityCheck;
import org.eblocker.server.http.service.ReminderService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;
import org.eblocker.server.http.web.exception.BadRequestException;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertThrows;
public class DeviceRegistrationControllerImplTest {

    private static final String FALLBACK_PRODUCT_ID = "fallback-product-id";
    private static final String FALLBACK_PRODUCT_NAME = "fallback-product-name";
    private static final String FALLBACK_PRODUCT_FEATURES = "feature-1, feature-2,feature-3,  feature-4  ";

    private CustomerInfoService customerInfoService;
    private DataSource dataSource;
    private DeviceRegistrationProperties deviceRegistrationProperties;
    private DeviceRegistrationClient deviceRegistrationClient;
    private ProductInfoService productInfoService;
    private RegistrationServiceAvailabilityCheck registrationServiceAvailabilityCheck;
    private ReminderService reminderService;
    private SslService sslService;
    private SystemUpdater systemUpdater;

    private DeviceRegistrationControllerImpl controller;

    @BeforeEach
    public void setUp() {
        customerInfoService = Mockito.mock(CustomerInfoService.class);
        dataSource = Mockito.mock(DataSource.class);
        deviceRegistrationProperties = Mockito.mock(DeviceRegistrationProperties.class);
        deviceRegistrationClient = Mockito.mock(DeviceRegistrationClient.class);
        reminderService = Mockito.mock(ReminderService.class);
        registrationServiceAvailabilityCheck = Mockito.mock(RegistrationServiceAvailabilityCheck.class);
        systemUpdater = Mockito.mock(SystemUpdater.class);

        productInfoService = Mockito.mock(ProductInfoService.class);
        Mockito.when(productInfoService.get()).thenReturn(new ProductInfo(null, null, new String[]{ "WOL" }));

        sslService = Mockito.mock(SslService.class);
        Mockito.when(sslService.isCaAvailable()).thenReturn(true);

        controller = createController();
    }

    private DeviceRegistrationControllerImpl createController() {
        return new DeviceRegistrationControllerImpl(FALLBACK_PRODUCT_ID, FALLBACK_PRODUCT_NAME,
                FALLBACK_PRODUCT_FEATURES, deviceRegistrationProperties, deviceRegistrationClient, productInfoService,
                reminderService, null, sslService, systemUpdater, null, null, dataSource, customerInfoService,
                registrationServiceAvailabilityCheck);
    }

    private ProductInfo fallbackProductInfo() {
        return new ProductInfo(FALLBACK_PRODUCT_ID, FALLBACK_PRODUCT_NAME,
                new String[]{ "feature-1", "feature-2", "feature-3", "feature-4" });
    }

    @Test
    public void testNormalRegistration() {
        Request request = Mockito.mock(Request.class);
        Mockito.when(request.getBodyAs(DeviceRegistrationParameters.class)).thenReturn(new DeviceRegistrationParameters("mail@mail.com", "name", "1234-5678", "12345678", null, "2.3", false));
        Response response = Mockito.mock(Response.class);

        DeviceRegistrationRequest registrationRequest = Mockito.mock(DeviceRegistrationRequest.class);
        Mockito.when(deviceRegistrationProperties.generateRequest("mail@mail.com", "name", "1234-5678", "12345678", null, "2.3")).thenReturn(registrationRequest);

        DeviceRegistrationResponse registrationResponse = new DeviceRegistrationResponse("mail@mail.com", "name", "5678", new byte[0], new byte[0], "test", "false", false, null, null);
        Mockito.when(deviceRegistrationClient.register(registrationRequest)).thenReturn(registrationResponse);
        Mockito.when(deviceRegistrationProperties.getRegistrationState()).thenReturn(RegistrationState.OK);
        Mockito.when(deviceRegistrationProperties.getDeviceName()).thenReturn("name");

        ProductInfo productInfo = new ProductInfo("product-id", "product-name", new String[]{ "feature" });
        Mockito.when(deviceRegistrationClient.getProductInfo()).thenReturn(productInfo);

        DeviceRegistrationInfo info = controller.register(request, response);

        Assertions.assertEquals(RegistrationState.OK, info.getRegistrationState());
        Assertions.assertEquals(productInfo, info.getProductInfo());
        Assertions.assertEquals("name", info.getDeviceName());

        Mockito.verify(deviceRegistrationProperties).processResponse(registrationResponse);
        Mockito.verify(reminderService).setReminder();
        Mockito.verify(productInfoService).save(productInfo);
    }

    @Test
    public void testFallbackRegistrationAvailable() {
        assertThrows(BadRequestException.class, () -> {
            Request request = Mockito.mock(Request.class);
            Mockito.when(request.getBodyAs(DeviceRegistrationParameters.class)).thenReturn(new DeviceRegistrationParameters(null, null, null, null, null, null, true));

            Response response = Mockito.mock(Response.class);
            Mockito.when(registrationServiceAvailabilityCheck.isRegistrationAvailable()).thenReturn(true);

            controller.register(request, response);
        });
    }

    @Test
    public void testFallbackRegistrationNotAvailable() {
        Request request = Mockito.mock(Request.class);
        Mockito.when(request.getBodyAs(DeviceRegistrationParameters.class)).thenReturn(new DeviceRegistrationParameters(null, "name", null, null, null, null, true));

        Response response = Mockito.mock(Response.class);
        Mockito.when(deviceRegistrationProperties.getRegistrationState()).thenReturn(RegistrationState.OK_UNREGISTERED);
        Mockito.when(deviceRegistrationProperties.getDeviceName()).thenReturn("name");

        DeviceRegistrationInfo info = controller.register(request, response);

        Assertions.assertEquals(RegistrationState.OK_UNREGISTERED, info.getRegistrationState());
        Assertions.assertEquals("name", info.getDeviceName());
        Assertions.assertNotNull(info.getProductInfo());
        Assertions.assertEquals(FALLBACK_PRODUCT_ID, info.getProductInfo().getProductId());
        Assertions.assertEquals(FALLBACK_PRODUCT_NAME, info.getProductInfo().getProductName());
        Assertions.assertArrayEquals(new String[]{ "feature-1", "feature-2", "feature-3", "feature-4" }, info.getProductInfo().getProductFeatures());

        Mockito.verify(deviceRegistrationProperties).registrationFallback("name");
    }

    @Test
    public void testLocalModeConstructorProvisionsWithoutCloudCalls() {
        Mockito.when(deviceRegistrationProperties.isLocalMode()).thenReturn(true);
        Mockito.when(deviceRegistrationProperties.getRegistrationState()).thenReturn(RegistrationState.NEW);
        AtomicReference<ProductInfo> stored = new AtomicReference<>();
        Mockito.when(productInfoService.get()).thenAnswer(inv -> stored.get());
        Mockito.doAnswer(inv -> {
            stored.set(inv.getArgument(0));
            return null;
        }).when(productInfoService).save(Mockito.any(ProductInfo.class));

        createController();

        Mockito.verify(deviceRegistrationProperties).registrationFallback(null);
        Mockito.verify(deviceRegistrationClient, Mockito.never()).getProductInfo();
        Mockito.verifyNoInteractions(deviceRegistrationClient);
        Mockito.verifyNoInteractions(registrationServiceAvailabilityCheck);
        Assertions.assertNotNull(stored.get());
        Assertions.assertEquals(FALLBACK_PRODUCT_ID, stored.get().getProductId());
        Assertions.assertEquals(FALLBACK_PRODUCT_NAME, stored.get().getProductName());
        Assertions.assertArrayEquals(new String[]{ "feature-1", "feature-2", "feature-3", "feature-4" },
                stored.get().getProductFeatures());
    }

    @Test
    public void testLocalModeRegistrationStatusReturnsFamlftProductInfo() {
        Mockito.when(deviceRegistrationProperties.isLocalMode()).thenReturn(true);
        Mockito.when(deviceRegistrationProperties.getRegistrationState()).thenReturn(RegistrationState.OK_UNREGISTERED);
        Mockito.when(deviceRegistrationProperties.getDeviceName()).thenReturn("My eBlocker");
        AtomicReference<ProductInfo> stored = new AtomicReference<>(fallbackProductInfo());
        Mockito.when(productInfoService.get()).thenAnswer(inv -> stored.get());

        DeviceRegistrationControllerImpl localController = createController();
        DeviceRegistrationInfo info = localController.registrationStatus(Mockito.mock(Request.class), Mockito.mock(Response.class));

        Assertions.assertEquals(RegistrationState.OK_UNREGISTERED, info.getRegistrationState());
        Assertions.assertEquals("My eBlocker", info.getDeviceName());
        Assertions.assertTrue(info.isLocalMode());
        Assertions.assertNotNull(info.getProductInfo());
        Assertions.assertEquals(FALLBACK_PRODUCT_ID, info.getProductInfo().getProductId());
        Assertions.assertArrayEquals(new String[]{ "feature-1", "feature-2", "feature-3", "feature-4" },
                info.getProductInfo().getProductFeatures());
        Mockito.verifyNoInteractions(deviceRegistrationClient);
        Mockito.verifyNoInteractions(registrationServiceAvailabilityCheck);
    }

    @Test
    public void testLocalModeFallbackAndNormalRequestsActivateLocalLicenseWithoutGuard() {
        Mockito.when(deviceRegistrationProperties.isLocalMode()).thenReturn(true);
        Mockito.when(deviceRegistrationProperties.getRegistrationState()).thenReturn(RegistrationState.OK_UNREGISTERED);
        Mockito.when(deviceRegistrationProperties.getDeviceName()).thenReturn("Local eBlocker");
        Mockito.when(productInfoService.get()).thenReturn(fallbackProductInfo());

        DeviceRegistrationControllerImpl localController = createController();

        Request fallbackRequest = Mockito.mock(Request.class);
        Mockito.when(fallbackRequest.getBodyAs(DeviceRegistrationParameters.class))
                .thenReturn(new DeviceRegistrationParameters(null, "Local eBlocker", null, null, null, null, true));
        DeviceRegistrationInfo fallbackInfo = localController.register(fallbackRequest, Mockito.mock(Response.class));
        Assertions.assertEquals(RegistrationState.OK_UNREGISTERED, fallbackInfo.getRegistrationState());
        Assertions.assertEquals("Local eBlocker", fallbackInfo.getDeviceName());
        Assertions.assertEquals(FALLBACK_PRODUCT_ID, fallbackInfo.getProductInfo().getProductId());

        Request normalRequest = Mockito.mock(Request.class);
        Mockito.when(normalRequest.getBodyAs(DeviceRegistrationParameters.class))
                .thenReturn(new DeviceRegistrationParameters("ignored@example.org", "Local eBlocker", null, null, null, null, false));
        DeviceRegistrationInfo normalInfo = localController.register(normalRequest, Mockito.mock(Response.class));
        Assertions.assertEquals(RegistrationState.OK_UNREGISTERED, normalInfo.getRegistrationState());
        Assertions.assertEquals(FALLBACK_PRODUCT_ID, normalInfo.getProductInfo().getProductId());

        Mockito.verify(deviceRegistrationProperties, Mockito.times(2)).registrationFallback("Local eBlocker");
        Mockito.verify(productInfoService, Mockito.times(2)).save(Mockito.argThat(info ->
                FALLBACK_PRODUCT_ID.equals(info.getProductId())
                        && FALLBACK_PRODUCT_NAME.equals(info.getProductName())));
        Mockito.verifyNoInteractions(deviceRegistrationClient);
        Mockito.verifyNoInteractions(registrationServiceAvailabilityCheck);
    }

    @Test
    public void testLocalModeProductInfoMethodsNeverUseCloud() {
        Mockito.when(deviceRegistrationProperties.isLocalMode()).thenReturn(true);
        Mockito.when(deviceRegistrationProperties.getRegistrationState()).thenReturn(RegistrationState.OK_UNREGISTERED);
        AtomicReference<ProductInfo> stored = new AtomicReference<>();
        Mockito.when(productInfoService.get()).thenAnswer(inv -> stored.get());
        Mockito.doAnswer(inv -> {
            stored.set(inv.getArgument(0));
            return null;
        }).when(productInfoService).save(Mockito.any(ProductInfo.class));

        DeviceRegistrationControllerImpl localController = createController();
        ProductInfo fromGet = localController.getProductInfo();
        ProductInfo fromUpdate = localController.updateProductInfo();

        Assertions.assertEquals(FALLBACK_PRODUCT_ID, fromGet.getProductId());
        Assertions.assertEquals(FALLBACK_PRODUCT_ID, fromUpdate.getProductId());
        Assertions.assertEquals(FALLBACK_PRODUCT_NAME, stored.get().getProductName());
        Mockito.verifyNoInteractions(deviceRegistrationClient);
        Mockito.verifyNoInteractions(registrationServiceAvailabilityCheck);
    }
}

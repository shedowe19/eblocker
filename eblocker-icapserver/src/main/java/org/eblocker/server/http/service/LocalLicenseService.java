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

import com.google.common.base.Splitter;
import com.google.common.collect.Iterables;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import org.eblocker.registration.ProductInfo;
import org.eblocker.registration.TosContainer;
import org.eblocker.server.common.data.systemstatus.SubSystem;
import org.eblocker.server.common.registration.DeviceRegistrationProperties;
import org.eblocker.server.common.registration.RegistrationState;
import org.eblocker.server.common.startup.SubSystemInit;
import org.eblocker.server.common.startup.SubSystemService;

import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Provides the local standard licence without any contact to eBlocker cloud or licence servers.
 */
@Singleton
@SubSystemService(value = SubSystem.EVENT_LISTENER, initPriority = 10)
public class LocalLicenseService {

    public static final String DEFAULT_DEVICE_NAME = "My eBlocker";
    public static final String LOCAL_TOS_VERSION = "local";
    public static final long LOCAL_TOS_DATE_MILLIS = 1735689600000L; // 2025-01-01T00:00:00Z

    private static final Map<String, String> LOCAL_TOS_TEXT;

    static {
        Map<String, String> text = new LinkedHashMap<>();
        text.put("en", "eBlocker local license. No eBlocker cloud terms of service apply.");
        text.put("de", "eBlocker Lokallizenz. Es gelten keine Nutzungsbedingungen des eBlocker-Cloud-Dienstes.");
        LOCAL_TOS_TEXT = Collections.unmodifiableMap(text);
    }

    private final String fallbackProductId;
    private final String fallbackProductName;
    private final String[] fallbackProductFeatures;
    private final DeviceRegistrationProperties deviceRegistrationProperties;
    private final ProductInfoService productInfoService;

    @Inject
    public LocalLicenseService(
            @Named("registration.fallback.product.id") String fallbackProductId,
            @Named("registration.fallback.product.name") String fallbackProductName,
            @Named("registration.fallback.product.features") String fallbackProductFeatures,
            DeviceRegistrationProperties deviceRegistrationProperties,
            ProductInfoService productInfoService) {
        this.fallbackProductId = fallbackProductId;
        this.fallbackProductName = fallbackProductName;
        this.fallbackProductFeatures = Iterables.toArray(
                Splitter.on(',').trimResults().omitEmptyStrings().split(fallbackProductFeatures), String.class);
        this.deviceRegistrationProperties = deviceRegistrationProperties;
        this.productInfoService = productInfoService;
    }

    @SubSystemInit
    public void init() {
        provisionLocalLicenseIfNeeded();
    }

    public boolean isLocalMode() {
        return deviceRegistrationProperties.isLocalMode();
    }

    public ProductInfo getLocalProductInfo() {
        return new ProductInfo(fallbackProductId, fallbackProductName, fallbackProductFeatures.clone());
    }

    public ProductInfo ensureLocalProductInfo() {
        ProductInfo productInfo = getLocalProductInfo();
        productInfoService.save(productInfo);
        return productInfo;
    }

    public void provisionLocalLicenseIfNeeded() {
        if (!isLocalMode()) {
            return;
        }
        if (deviceRegistrationProperties.getRegistrationState() == RegistrationState.NEW) {
            deviceRegistrationProperties.registrationFallback(null);
        }
        ProductInfo productInfo = productInfoService.get();
        if (productInfo == null || !fallbackProductId.equals(productInfo.getProductId())) {
            ensureLocalProductInfo();
        }
    }

    public ProductInfo activateLocalLicense(String deviceName) {
        deviceRegistrationProperties.registrationFallback(deviceName);
        return ensureLocalProductInfo();
    }

    public TosContainer getLocalTosContainer() {
        return createLocalTosContainer();
    }

    public static TosContainer createLocalTosContainer() {
        return new TosContainer(LOCAL_TOS_VERSION, new Date(LOCAL_TOS_DATE_MILLIS), LOCAL_TOS_TEXT);
    }
}

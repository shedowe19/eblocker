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
package org.eblocker.certificate.validator.squid;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.Mockito;

import java.security.cert.CertificateEncodingException;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class CachingValidatorTest {

    private final int ttl = 3;

    private CertificateValidator mockValidator;
    private CachingValidator cachingValidator;

    @BeforeEach
    void setup() {
        mockValidator = Mockito.mock(CertificateValidator.class);
        cachingValidator = new CachingValidator(3, 1, ttl, mockValidator);
    }

    @Test
    void testCaching() throws CertificateEncodingException {
        // setup mocks
        List<X509Certificate> certificates = new ArrayList<>();
        List<CertificateValidationRequest> requests = new ArrayList<>();
        List<CertificateValidationResponse> responses = new ArrayList<>();
        int size = 3;
        for (int i = 0; i <= size; ++i) {
            certificates.add(createCertificate(new byte[i]));
            requests.add(createRequest(i, certificates.get(i)));
            responses.add(createResponse(requests.get(i)));
        }
        Mockito.when(mockValidator.validate(Mockito.any(CertificateValidationRequest.class), Mockito.anyBoolean()))
                .thenAnswer(im -> responses.get(((CertificateValidationRequest) im.getArgument(0)).getId().intValue()));

        InOrder validatorInOrder = Mockito.inOrder(mockValidator);

        // query validator to fill cache
        for (int i = 0; i < size; ++i) {
            CertificateValidationResponse response = cachingValidator.validate(requests.get(i), false);
            assertSame(response, responses.get(i));
            validatorInOrder.verify(mockValidator).validate(requests.get(i), false);
        }

        // query validator again verifying cached results are returned
        for (int i = 0; i < size; ++i) {
            CertificateValidationResponse response = cachingValidator.validate(requests.get(i), false);
            assertSame(response, responses.get(i));
            validatorInOrder.verifyNoMoreInteractions();
        }

        // issue a new query which should evict the first entry
        CertificateValidationResponse nonCachedResponse = cachingValidator.validate(requests.get(size), false);
        assertSame(nonCachedResponse, responses.get(size));
        validatorInOrder.verify(mockValidator).validate(requests.get(size), false);

        // check entries 2 .. size are cached
        for (int i = 1; i <= size; ++i) {
            CertificateValidationResponse response = cachingValidator.validate(requests.get(i), false);
            assertSame(response, responses.get(i));
            validatorInOrder.verifyNoMoreInteractions();
        }

        // check first entry is not anymore in cache
        CertificateValidationResponse evictedResponse = cachingValidator.validate(requests.get(0), false);
        assertSame(evictedResponse, responses.get(0));
        validatorInOrder.verify(mockValidator).validate(requests.get(0), false);
    }

    @Test
    void testExpiration() throws InterruptedException, CertificateEncodingException {
        CertificateValidationRequest request = createRequest(0, createCertificate(new byte[0]));
        CertificateValidationResponse response = createResponse(request);
        Mockito.when(mockValidator.validate(request, false)).thenReturn(response);

        InOrder validatorInOrder = Mockito.inOrder(mockValidator);

        // issue query which will be cached
        cachingValidator.validate(request, false);
        validatorInOrder.verify(mockValidator).validate(request, false);

        // wait until expiration
        Thread.sleep(ttl * 1000);

        // issue query which must be refreshed
        cachingValidator.validate(request, false);
        validatorInOrder.verify(mockValidator).validate(request, false);
    }

    @Test
    void testCacheKeyUsesCertificateContent() throws CertificateEncodingException {
        byte[] encoded = new byte[]{ 1, 2, 3 };
        X509Certificate cert1 = createCertificateCopy(encoded);
        X509Certificate cert2 = createCertificateCopy(encoded);
        X509Certificate certChanged = createCertificateCopy(new byte[]{ 1, 2, 4 });

        Mockito.when(mockValidator.validate(Mockito.any(CertificateValidationRequest.class), Mockito.anyBoolean()))
                .thenAnswer(im -> createResponse((CertificateValidationRequest) im.getArgument(0)));

        CertificateValidationRequest request1 = createRequest(100, cert1);
        CertificateValidationRequest request2 = createRequest(101, cert2);
        CertificateValidationRequest request3 = createRequest(102, certChanged);

        CertificateValidationResponse response1 = cachingValidator.validate(request1, false);
        CertificateValidationResponse response2 = cachingValidator.validate(request2, false);
        Mockito.verify(mockValidator, Mockito.times(1)).validate(Mockito.any(CertificateValidationRequest.class), Mockito.anyBoolean());
        assertEquals(request1.getId(), response1.getId());
        assertEquals(request2.getId(), response2.getId());

        cachingValidator.validate(request3, false);
        Mockito.verify(mockValidator, Mockito.times(2)).validate(Mockito.any(CertificateValidationRequest.class), Mockito.anyBoolean());
    }

    @Test
    void testCacheKeyIncludesCertificateChain() throws CertificateEncodingException {
        X509Certificate leaf = createCertificateCopy(new byte[]{ 1, 2, 3 });
        X509Certificate issuer1 = createCertificateCopy(new byte[]{ 10, 11 });
        X509Certificate issuer2 = createCertificateCopy(new byte[]{ 10, 12 });

        Mockito.when(mockValidator.validate(Mockito.any(CertificateValidationRequest.class), Mockito.anyBoolean()))
                .thenAnswer(im -> createResponse((CertificateValidationRequest) im.getArgument(0)));

        CertificateValidationRequest request1 = new CertificateValidationRequest(200L, null, null, null,
                new X509Certificate[]{ leaf, issuer1 }, null, null, false);
        CertificateValidationRequest request2 = new CertificateValidationRequest(201L, null, null, null,
                new X509Certificate[]{ createCertificateCopy(new byte[]{ 1, 2, 3 }), createCertificateCopy(new byte[]{ 10, 11 }) }, null, null, false);
        CertificateValidationRequest request3 = new CertificateValidationRequest(202L, null, null, null,
                new X509Certificate[]{ createCertificateCopy(new byte[]{ 1, 2, 3 }), issuer2 }, null, null, false);

        cachingValidator.validate(request1, false);
        cachingValidator.validate(request2, false);
        Mockito.verify(mockValidator, Mockito.times(1)).validate(Mockito.any(CertificateValidationRequest.class), Mockito.anyBoolean());

        cachingValidator.validate(request3, false);
        Mockito.verify(mockValidator, Mockito.times(2)).validate(Mockito.any(CertificateValidationRequest.class), Mockito.anyBoolean());
    }

    private X509Certificate createCertificateCopy(byte[] encoded) throws CertificateEncodingException {
        X509Certificate certificate = Mockito.mock(X509Certificate.class);
        Mockito.when(certificate.getEncoded()).thenAnswer(im -> encoded.clone());
        return certificate;
    }

    private CertificateValidationRequest createRequest(long id, X509Certificate certificate) {
        return new CertificateValidationRequest(id, null, null, null, new X509Certificate[]{ certificate }, null, null, false);
    }

    private CertificateValidationResponse createResponse(CertificateValidationRequest request) {
        return new CertificateValidationResponse(request.getId(), null, null, false, false, null);
    }

    private X509Certificate createCertificate(byte[] encoded) throws CertificateEncodingException {
        X509Certificate certificate = Mockito.mock(X509Certificate.class);
        Mockito.when(certificate.getEncoded()).thenReturn(encoded);
        return certificate;
    }
}

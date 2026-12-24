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
package org.eblocker.certificate.validator.http;

import com.google.common.io.ByteStreams;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockserver.integration.ClientAndServer;
import org.mockserver.model.HttpRequest;
import org.mockserver.model.HttpResponse;
import org.mockserver.model.NottableString;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.MalformedURLException;
import java.net.SocketTimeoutException;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DefaultHttpUrlConnectionBuilderTest {

    private static ClientAndServer SERVER;

    private DefaultHttpUrlConnectionBuilder builder;

    private static String previousAllowPrivate;

    @BeforeAll
    public static void beforeClass() {
        previousAllowPrivate = System.getProperty(UrlSecurityPolicy.ALLOW_PRIVATE_PROPERTY);
        System.setProperty(UrlSecurityPolicy.ALLOW_PRIVATE_PROPERTY, "true");
        SERVER = new ClientAndServer(18080);
    }

    @AfterAll
    public static void afterClass() {
        SERVER.stop();
        if (previousAllowPrivate == null) {
            System.clearProperty(UrlSecurityPolicy.ALLOW_PRIVATE_PROPERTY);
        } else {
            System.setProperty(UrlSecurityPolicy.ALLOW_PRIVATE_PROPERTY, previousAllowPrivate);
        }
    }

    @BeforeEach
    public void setUp() {
        builder = new DefaultHttpUrlConnectionBuilder();
    }

    @AfterEach
    public void tearDown() {
        SERVER.reset();
    }

    @Test
    void testGetRequest() throws IOException {
        byte[] responseBody = "<xml></xml>".getBytes();
        SERVER
                .when(HttpRequest.request()
                        .withMethod("GET")
                        .withHeader("Accept", "application/xml")
                        .withPath("/get"))
                .respond(HttpResponse.response()
                        .withStatusCode(200)
                        .withBody(responseBody));

        HttpURLConnection connection = builder
                .setUrl("http://127.0.0.1:18080/get")
                .setRequestProperty("Accept", "application/xml")
                .get();

        assertEquals(200, connection.getResponseCode());
        assertArrayEquals(responseBody, ByteStreams.toByteArray(connection.getInputStream()));
    }

    @Test
    void testPostRequest() throws IOException {
        byte[] requestBody = "test test test".getBytes();
        byte[] responseBody = "<xml></xml>".getBytes();
        SERVER
                .when(HttpRequest.request()
                        .withMethod("POST")
                        .withHeader("Accept", "application/xml")
                        .withHeader("Content-Type", "application/text")
                        .withBody(requestBody)
                        .withPath("/post"))
                .respond(HttpResponse.response()
                        .withStatusCode(200)
                        .withBody(responseBody));

        HttpURLConnection connection = builder
                .setUrl("http://127.0.0.1:18080/post")
                .setRequestProperty("Accept", "application/xml")
                .setRequestProperty("Content-Type", "application/text")
                .post(requestBody);

        assertEquals(200, connection.getResponseCode());
        assertArrayEquals(responseBody, ByteStreams.toByteArray(connection.getInputStream()));
    }

    @Test
    void testIfModifiedSince() throws IOException {
        SERVER
                .when(HttpRequest.request()
                        .withMethod("GET")
                        .withPath("/get")
                        .withHeader(NottableString.not("If-Modified-Since"), NottableString.string(".*")))
                .respond(HttpResponse.response()
                        .withStatusCode(200)
                        .withBody("header-not-present"));

        SERVER
                .when(HttpRequest.request()
                        .withMethod("GET")
                        .withPath("/get")
                        .withHeader("If-Modified-Since", ""))
                .respond(HttpResponse.response()
                        .withStatusCode(200)
                        .withBody("header-present"));

        HttpURLConnection connectionWithoutIfModifiedSince = builder.setUrl("http://127.0.0.1:18080/get").get();
        HttpURLConnection connectionWithIfModifiedSince = builder.setUrl("http://127.0.0.1:18080/get").setIfModifiedSince(System.currentTimeMillis()).get();

        assertEquals(200, connectionWithoutIfModifiedSince.getResponseCode());
        assertEquals("header-not-present", new String(ByteStreams.toByteArray(connectionWithoutIfModifiedSince.getInputStream())));
        assertEquals(200, connectionWithIfModifiedSince.getResponseCode());
        assertEquals("header-present", new String(ByteStreams.toByteArray(connectionWithIfModifiedSince.getInputStream())));
    }

    @Test
    void testReadTimeout() throws IOException {
        SERVER
                .when(HttpRequest.request()
                        .withMethod("GET")
                        .withPath("/get"))
                .respond(HttpResponse.response()
                        .withDelay(TimeUnit.SECONDS, 1)
                        .withStatusCode(204));

        HttpURLConnection connection = builder.setUrl("http://127.0.0.1:18080/get").setReadTimeout(50).get();
        Assertions.assertThrows(SocketTimeoutException.class, connection::getResponseCode);
    }

    @Test
    void testRejectsUnsafeUrlsByDefault() {
        DefaultHttpUrlConnectionBuilder restrictedBuilder = new DefaultHttpUrlConnectionBuilder(new UrlSecurityPolicy(false));
        assertThrows(MalformedURLException.class, () -> restrictedBuilder.setUrl("http://127.0.0.1:18080/get"));
        assertThrows(MalformedURLException.class, () -> restrictedBuilder.setUrl("http://10.0.0.1/crl"));
        assertThrows(MalformedURLException.class, () -> restrictedBuilder.setUrl("ftp://127.0.0.1/get"));
    }

    @Test
    void testRedirectsAreNotFollowed() throws IOException {
        SERVER
                .when(HttpRequest.request().withMethod("GET").withPath("/redirect"))
                .respond(HttpResponse.response()
                        .withStatusCode(302)
                        .withHeader("Location", "http://127.0.0.1:18080/get"));
        SERVER
                .when(HttpRequest.request().withMethod("GET").withPath("/get"))
                .respond(HttpResponse.response()
                        .withStatusCode(200)
                        .withBody("followed"));

        HttpURLConnection connection = builder
                .setUrl("http://127.0.0.1:18080/redirect")
                .get();

        assertEquals(302, connection.getResponseCode());
        assertEquals("http://127.0.0.1:18080/get", connection.getHeaderField("Location"));
    }

    @Test
    void testConnectionTimeout() throws IOException {
        // 192.0.2.0/24 is reserved for documentation according to RFC 5737
        HttpURLConnection connection = builder.setUrl("http://192.0.2.1:18080/get").setConnectionTimeout(50).get();
        Assertions.assertThrows(SocketTimeoutException.class, connection::getResponseCode);
    }

    @Test
    void orderAddressesPrefersIpv4AndRemovesDuplicates() throws Exception {
        List<InetAddress> ordered = DefaultHttpUrlConnectionBuilder.orderAddresses(new InetAddress[]{
                InetAddress.getByName("2001:db8::1"),
                InetAddress.getByName("192.0.2.1"),
                InetAddress.getByName("2001:db8::1"),
                InetAddress.getByName("127.0.0.1")
        });

        assertEquals(List.of(
                InetAddress.getByName("192.0.2.1"),
                InetAddress.getByName("127.0.0.1"),
                InetAddress.getByName("2001:db8::1")), ordered);
    }

    @Test
    void multiAddressGetFallsBackAndKeepsOriginalHostHeader() throws IOException {
        SERVER
                .when(HttpRequest.request()
                        .withMethod("GET")
                        .withPath("/multi-get")
                        .withHeader("Host", "crl.test:18080"))
                .respond(HttpResponse.response()
                        .withStatusCode(200)
                        .withBody("fallback-get"));

        HttpURLConnection connection = multiAddressBuilder("192.0.2.1", "127.0.0.1")
                .setUrl("http://crl.test:18080/multi-get")
                .setConnectionTimeout(50)
                .get();

        assertEquals(200, connection.getResponseCode());
        assertArrayEquals("fallback-get".getBytes(), ByteStreams.toByteArray(connection.getInputStream()));
    }

    @Test
    void multiAddressPostFallsBackAndKeepsOriginalHostHeader() throws IOException {
        byte[] requestBody = "ocsp-request".getBytes();
        SERVER
                .when(HttpRequest.request()
                        .withMethod("POST")
                        .withPath("/multi-post")
                        .withHeader("Host", "ocsp.test:18080")
                        .withHeader("Content-Type", "application/ocsp-request")
                        .withBody(requestBody))
                .respond(HttpResponse.response()
                        .withStatusCode(200)
                        .withBody("fallback-post"));

        HttpURLConnection connection = multiAddressBuilder("192.0.2.1", "127.0.0.1")
                .setUrl("http://ocsp.test:18080/multi-post")
                .setConnectionTimeout(50)
                .setRequestProperty("Content-Type", "application/ocsp-request")
                .post(requestBody);

        assertEquals(200, connection.getResponseCode());
        assertArrayEquals("fallback-post".getBytes(), ByteStreams.toByteArray(connection.getInputStream()));
    }

    private DefaultHttpUrlConnectionBuilder multiAddressBuilder(String... addresses) {
        UrlSecurityPolicy policy = new UrlSecurityPolicy(true, host -> {
            InetAddress[] result = new InetAddress[addresses.length];
            for (int i = 0; i < addresses.length; ++i) {
                result[i] = InetAddress.getByName(addresses[i]);
            }
            return result;
        });
        return new DefaultHttpUrlConnectionBuilder(policy);
    }
}

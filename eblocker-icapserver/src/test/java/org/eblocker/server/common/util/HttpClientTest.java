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
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package org.eblocker.server.common.util;

import org.apache.http.HttpEntity;
import org.apache.http.StatusLine;
import org.apache.http.client.config.RequestConfig;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.Configurable;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.impl.client.CloseableHttpClient;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;

import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class HttpClientTest {

    private static final String URL = "http://unit.test/blocker.txt";

    @Test
    public void testDownloadStreamsAndClosesIdempotently() throws IOException {
        CloseableHttpClient client = Mockito.mock(CloseableHttpClient.class);
        CloseableHttpResponse response = Mockito.mock(CloseableHttpResponse.class);
        HttpEntity entity = Mockito.mock(HttpEntity.class);
        TrackingInputStream content = new TrackingInputStream("abc".getBytes());
        mockResponse(response, 200);
        when(response.getEntity()).thenReturn(entity);
        when(entity.getContent()).thenReturn(content);
        when(client.execute(Mockito.any(HttpGet.class))).thenReturn(response);

        InputStream in = createTestHttpClient(client).download(URL);

        verify(entity).getContent();
        Assertions.assertEquals(0, content.readCount);
        verify(response, never()).close();
        verify(client, never()).close();

        Assertions.assertEquals('a', in.read());
        Assertions.assertEquals(1, content.readCount);
        Assertions.assertEquals('b', in.read());
        Assertions.assertEquals(2, content.readCount);

        in.close();
        in.close();

        Assertions.assertEquals(1, content.closeCount);
        verify(response, times(1)).close();
        verify(client, times(1)).close();
    }

    @Test
    public void testDownloadClosesResponseAndClientWhenContentCloseFails() throws IOException {
        CloseableHttpClient client = Mockito.mock(CloseableHttpClient.class);
        CloseableHttpResponse response = Mockito.mock(CloseableHttpResponse.class);
        HttpEntity entity = Mockito.mock(HttpEntity.class);
        InputStream content = Mockito.mock(InputStream.class);
        mockResponse(response, 200);
        when(response.getEntity()).thenReturn(entity);
        when(entity.getContent()).thenReturn(content);
        Mockito.doThrow(new IOException("close failed")).when(content).close();
        when(client.execute(Mockito.any(HttpGet.class))).thenReturn(response);

        InputStream in = createTestHttpClient(client).download(URL);

        Assertions.assertThrows(IOException.class, in::close);
        verify(content, times(1)).close();
        verify(response, times(1)).close();
        verify(client, times(1)).close();
    }

    @Test
    public void testDownloadClosesResponseAndClientOnNon200() throws IOException {
        CloseableHttpClient client = Mockito.mock(CloseableHttpClient.class);
        CloseableHttpResponse response = Mockito.mock(CloseableHttpResponse.class);
        mockResponse(response, 404);
        when(client.execute(Mockito.any(HttpGet.class))).thenReturn(response);

        IOException exception = Assertions.assertThrows(IOException.class,
                () -> createTestHttpClient(client).download(URL));

        Assertions.assertTrue(exception.getMessage().contains("404"));
        verify(response).close();
        verify(client).close();
    }

    @Test
    public void testDownloadClosesResponseAndClientOnNullEntity() throws IOException {
        CloseableHttpClient client = Mockito.mock(CloseableHttpClient.class);
        CloseableHttpResponse response = Mockito.mock(CloseableHttpResponse.class);
        mockResponse(response, 200);
        when(response.getEntity()).thenReturn(null);
        when(client.execute(Mockito.any(HttpGet.class))).thenReturn(response);

        Assertions.assertThrows(IOException.class, () -> createTestHttpClient(client).download(URL));

        verify(response).close();
        verify(client).close();
    }

    @Test
    public void testDownloadClosesResponseAndClientOnNullContent() throws IOException {
        CloseableHttpClient client = Mockito.mock(CloseableHttpClient.class);
        CloseableHttpResponse response = Mockito.mock(CloseableHttpResponse.class);
        HttpEntity entity = Mockito.mock(HttpEntity.class);
        mockResponse(response, 200);
        when(response.getEntity()).thenReturn(entity);
        when(entity.getContent()).thenReturn(null);
        when(client.execute(Mockito.any(HttpGet.class))).thenReturn(response);

        Assertions.assertThrows(IOException.class, () -> createTestHttpClient(client).download(URL));

        verify(response).close();
        verify(client).close();
    }

    @Test
    public void testDownloadClosesClientOnExecuteException() throws IOException {
        CloseableHttpClient client = Mockito.mock(CloseableHttpClient.class);
        when(client.execute(Mockito.any(HttpGet.class))).thenThrow(new IOException("connect failed"));

        IOException exception = Assertions.assertThrows(IOException.class,
                () -> createTestHttpClient(client).download(URL));

        Assertions.assertEquals("connect failed", exception.getMessage());
        verify(client).close();
    }

    @Test
    public void testCreateHttpClientConfiguresTimeouts() throws IOException {
        HttpClient httpClient = new HttpClient();
        try (CloseableHttpClient client = httpClient.createHttpClient()) {
            RequestConfig config = ((Configurable) client).getConfig();
            Assertions.assertEquals(30000, config.getConnectTimeout());
            Assertions.assertEquals(30000, config.getConnectionRequestTimeout());
            Assertions.assertEquals(60000, config.getSocketTimeout());
        }
    }

    private HttpClient createTestHttpClient(CloseableHttpClient client) {
        return new HttpClient() {
            @Override
            protected CloseableHttpClient createHttpClient() {
                return client;
            }
        };
    }

    private void mockResponse(CloseableHttpResponse response, int statusCode) {
        StatusLine statusLine = Mockito.mock(StatusLine.class);
        when(response.getStatusLine()).thenReturn(statusLine);
        when(statusLine.getStatusCode()).thenReturn(statusCode);
    }

    private static class TrackingInputStream extends ByteArrayInputStream {
        private int readCount;
        private int closeCount;

        private TrackingInputStream(byte[] buf) {
            super(buf);
        }

        @Override
        public synchronized int read() {
            readCount++;
            return super.read();
        }

        @Override
        public void close() throws IOException {
            closeCount++;
            super.close();
        }
    }
}

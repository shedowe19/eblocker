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
package org.eblocker.server.icap.transaction.processor;

import ch.mimo.netty.handler.codec.icap.DefaultIcapRequest;
import ch.mimo.netty.handler.codec.icap.IcapMethod;
import ch.mimo.netty.handler.codec.icap.IcapRequest;
import ch.mimo.netty.handler.codec.icap.IcapVersion;
import com.google.common.io.ByteStreams;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.http.DefaultFullHttpRequest;
import io.netty.handler.codec.http.DefaultFullHttpResponse;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpHeaders;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.HttpVersion;
import org.eblocker.server.icap.ch.mimo.icap.IcapTransaction;
import org.eblocker.server.icap.transaction.ContentEncoding;
import org.eblocker.server.icap.transaction.Transaction;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.GZIPOutputStream;

public class DecompressProcessorTest {

    private static String UNCOMPRESSED_CONTENT;

    private DecompressProcessor processor;

    @BeforeAll
    public static void beforeClass() throws IOException {
        UNCOMPRESSED_CONTENT = new String(loadResource("test-data/compressed/html"), StandardCharsets.ISO_8859_1);
    }

    @BeforeEach
    public void setUp() {
        processor = new DecompressProcessor();
    }

    @Test
    public void gzippedContent() throws IOException {
        byte[] content = loadResource("test-data/compressed/html.gz");
        Transaction transaction = makeTransaction(content, "gzip");

        processor.process(transaction);

        Assertions.assertEquals(ContentEncoding.GZIP, transaction.getContentEncoding());
        Assertions.assertEquals(UNCOMPRESSED_CONTENT, transaction.getContent().toString());
    }

    @Test
    public void badGzippedContent() {
        byte[] content = "NOT GZIPPED".getBytes(StandardCharsets.ISO_8859_1);

        Transaction transaction = makeTransaction(content, "gzip");
        processor.process(transaction);

        Assertions.assertEquals(ContentEncoding.UNKNOWN, transaction.getContentEncoding());
        Assertions.assertNull(transaction.getContent());
    }

    @Test
    public void deflatedContent() throws IOException {
        byte[] content = loadResource("test-data/compressed/html.deflate");
        Transaction transaction = makeTransaction(content, "deflate");

        processor.process(transaction);

        Assertions.assertEquals(ContentEncoding.DEFLATE, transaction.getContentEncoding());
        Assertions.assertEquals(UNCOMPRESSED_CONTENT, transaction.getContent().toString());
    }

    /*
     * Some servers send Content-Encoding: deflate, but omit the zlib wrapper (RFC 1950).
     * Example: sueddeutsche.de
     * See also: https://zoompf.com/blog/2012/02/lose-the-wait-http-compression*/

    @Test
    public void deflatedNotWrappedContent() throws IOException {
        byte[] content = loadResource("test-data/compressed/html.deflate-noWrap");
        Transaction transaction = makeTransaction(content, "deflate");

        processor.process(transaction);

        Assertions.assertEquals(ContentEncoding.DEFLATE_NO_WRAP, transaction.getContentEncoding());
        Assertions.assertEquals(UNCOMPRESSED_CONTENT, transaction.getContent().toString());
    }

    @Test
    public void badDeflatedContent() {
        byte[] content = "NOT DEFLATED".getBytes(StandardCharsets.ISO_8859_1);
        Transaction transaction = makeTransaction(content, "deflate");

        processor.process(transaction);

        Assertions.assertEquals(ContentEncoding.UNKNOWN, transaction.getContentEncoding());
        Assertions.assertNull(transaction.getContent());
    }

    @Test
    public void testNoCompression() {
        String content = "NOT COMPRESSED";
        Transaction transaction = makeTransaction(content.getBytes(StandardCharsets.ISO_8859_1), null);

        processor.process(transaction);

        Assertions.assertEquals(ContentEncoding.NONE, transaction.getContentEncoding());
        Assertions.assertEquals("NOT COMPRESSED", transaction.getContent().toString());
    }

    @Test
    public void testUnknown() {
        String content = "UNKNOWN";
        Transaction transaction = makeTransaction(content.getBytes(StandardCharsets.ISO_8859_1), "x-lzh");

        processor.process(transaction);

        Assertions.assertEquals(ContentEncoding.UNKNOWN, transaction.getContentEncoding());
        Assertions.assertNull(transaction.getContent());
    }

    @Test
    public void brotliContent() {
        byte[] content = Base64.getDecoder().decode("HxkA+I1Utb/kQaNLH7a2okWY8gQY9MkB");
        Transaction transaction = makeTransaction(content, "br");

        processor.process(transaction);

        Assertions.assertEquals(ContentEncoding.BROTLI, transaction.getContentEncoding());
        Assertions.assertEquals(UNCOMPRESSED_CONTENT, transaction.getContent().toString());
    }

    @Test
    public void badBrotliContent() {
        byte[] content = "NOT BROTLI".getBytes(StandardCharsets.ISO_8859_1);
        Transaction transaction = makeTransaction(content, "br");

        processor.process(transaction);

        Assertions.assertEquals(ContentEncoding.UNKNOWN, transaction.getContentEncoding());
        Assertions.assertNull(transaction.getContent());
    }

    @Test
    public void emptyDeflatedContent() {
        Transaction transaction = makeTransaction(new byte[0], "deflate");

        processor.process(transaction);

        Assertions.assertEquals(ContentEncoding.NONE, transaction.getContentEncoding());
        Assertions.assertEquals("", transaction.getContent().toString());
    }

    @Test
    public void emptyBodyDoesNotThrow() {
        for (String encoding : new String[]{ "gzip", "br" }) {
            Transaction transaction = makeTransaction(new byte[0], encoding);
            processor.process(transaction);
            Assertions.assertNotNull(transaction.getContentEncoding());
        }
    }

    @Test
    public void largeHtmlBeyondPreviousLimitIsAccepted() throws IOException {
        byte[] data = new byte[16 * 1024 * 1024 + 1024];
        Arrays.fill(data, (byte) 'A');

        Transaction transaction = makeTransaction(gzip(data), "gzip");
        processor.process(transaction);

        Assertions.assertEquals(ContentEncoding.GZIP, transaction.getContentEncoding());
        Assertions.assertNotNull(transaction.getContent());
        Assertions.assertEquals(data.length, transaction.getContent().length());
    }

    @Test
    public void oversizedDecompressedContentRejected() throws IOException {
        DecompressProcessor limitedProcessor = new DecompressProcessor(1024);
        byte[] data = new byte[10000];
        Arrays.fill(data, (byte) 'A');

        Transaction gzipTransaction = makeTransaction(gzip(data), "gzip");
        limitedProcessor.process(gzipTransaction);
        Assertions.assertEquals(ContentEncoding.UNKNOWN, gzipTransaction.getContentEncoding());
        Assertions.assertNull(gzipTransaction.getContent());

        Transaction deflateTransaction = makeTransaction(deflate(data), "deflate");
        limitedProcessor.process(deflateTransaction);
        Assertions.assertEquals(ContentEncoding.UNKNOWN, deflateTransaction.getContentEncoding());
        Assertions.assertNull(deflateTransaction.getContent());

        Transaction brotliTransaction = makeTransaction(Base64.getDecoder().decode("Hw8n+CWC4rFAINkDAA=="), "br");
        limitedProcessor.process(brotliTransaction);
        Assertions.assertEquals(ContentEncoding.UNKNOWN, brotliTransaction.getContentEncoding());
        Assertions.assertNull(brotliTransaction.getContent());
    }

    private static byte[] gzip(byte[] data) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(out)) {
            gzip.write(data);
        }
        return out.toByteArray();
    }

    private static byte[] deflate(byte[] data) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (DeflaterOutputStream deflate = new DeflaterOutputStream(out)) {
            deflate.write(data);
        }
        return out.toByteArray();
    }

    private Transaction makeTransaction(byte[] content, String contentEncoding) {
        IcapRequest request = new DefaultIcapRequest(IcapVersion.ICAP_1_0, IcapMethod.RESPMOD, "/some/path", "myhost");

        Transaction transaction = new IcapTransaction(request);
        FullHttpResponse httpResponse = new DefaultFullHttpResponse(HttpVersion.HTTP_1_1, HttpResponseStatus.OK, Unpooled.wrappedBuffer(content));

        httpResponse.headers().add(HttpHeaders.Names.CONTENT_TYPE, "text/html");

        if (contentEncoding != null) {
            httpResponse.headers().add("Content-Encoding", contentEncoding);
        }

        FullHttpRequest httpRequest = new DefaultFullHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, "/some/path");
        transaction.setRequest(httpRequest);
        transaction.setResponse(httpResponse);

        return transaction;
    }

    private static byte[] loadResource(String resource) throws IOException {
        return ByteStreams.toByteArray(ClassLoader.getSystemResourceAsStream(resource));
    }
}

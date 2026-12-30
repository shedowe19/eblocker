/*
 * Copyright 2026 eBlocker Open Source UG (haftungsbeschraenkt)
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
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.eblocker.server.icap.server;

import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.EventLoop;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.util.concurrent.EventExecutorGroup;
import org.eblocker.server.common.system.FatalErrorHandler;
import org.eblocker.server.icap.ch.mimo.icap.IcapRequestHandler;
import org.eblocker.server.icap.transaction.TransactionHandler;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EblockerIcapServerTest {

    private static final String REQMOD_REQUEST =
            "REQMOD icap://icap.mimo.ch:1344/reqmod ICAP/1.0\r\n"
                    + "Host: icap-server.net\r\n"
                    + "Encapsulated: req-hdr=0, null-body=170\r\n"
                    + "\r\n"
                    + "GET / HTTP/1.1\r\n"
                    + "Host: www.origin-server.com\r\n"
                    + "Accept: text/html, text/plain\r\n"
                    + "Accept-Encoding: compress\r\n"
                    + "Cookie: ff39fk3jur@4ii0e02i\r\n"
                    + "If-None-Match: \"xyzzy\", \"r2d2xxxx\"\r\n"
                    + "\r\n";

    @Test
    void bindsToLoopbackByDefault() throws Exception {
        NioEventLoopGroup bossGroup = new NioEventLoopGroup(1);
        NioEventLoopGroup workerGroup = new NioEventLoopGroup(1);
        FatalErrorHandler fatalErrorHandler = Mockito.mock(FatalErrorHandler.class);
        EblockerIcapServer server = new EblockerIcapServer(
                Mockito.mock(EblockerIcapServerChannelPipelineFactory.class),
                0,
                bossGroup,
                workerGroup,
                fatalErrorHandler);
        try {
            server.run();
            InetSocketAddress address = (InetSocketAddress) getChannelFuture(server).channel().localAddress();
            assertTrue(address.getAddress().isLoopbackAddress(), "ICAP must bind to loopback only");
            assertFalse(address.getAddress().isAnyLocalAddress(), "ICAP must not bind to wildcard 0.0.0.0");
            assertEquals("127.0.0.1", address.getAddress().getHostAddress());
        } finally {
            server.shutdown();
            stopGroup(bossGroup);
            stopGroup(workerGroup);
        }
    }

    @Test
    void gracefulShutdownDoesNotEscalate() {
        NioEventLoopGroup bossGroup = new NioEventLoopGroup(1);
        NioEventLoopGroup workerGroup = new NioEventLoopGroup(1);
        FatalErrorHandler fatalErrorHandler = Mockito.mock(FatalErrorHandler.class);
        EblockerIcapServer server = new EblockerIcapServer(
                Mockito.mock(EblockerIcapServerChannelPipelineFactory.class),
                0,
                bossGroup,
                workerGroup,
                fatalErrorHandler);
        try {
            server.run();
            server.shutdown();
        } finally {
            stopGroup(bossGroup);
            stopGroup(workerGroup);
        }

        Mockito.verifyNoInteractions(fatalErrorHandler);
    }

    @Test
    void unexpectedChannelCloseEscalates() throws Exception {
        NioEventLoopGroup bossGroup = new NioEventLoopGroup(1);
        NioEventLoopGroup workerGroup = new NioEventLoopGroup(1);
        FatalErrorHandler fatalErrorHandler = Mockito.mock(FatalErrorHandler.class);
        EblockerIcapServer server = new EblockerIcapServer(
                Mockito.mock(EblockerIcapServerChannelPipelineFactory.class),
                0,
                bossGroup,
                workerGroup,
                fatalErrorHandler);
        try {
            server.run();
            ChannelFuture channelFuture = getChannelFuture(server);
            channelFuture.channel().close().syncUninterruptibly();

            Mockito.verify(fatalErrorHandler, Mockito.timeout(2000))
                    .onFatalError(Mockito.eq("ICAP server channel closed unexpectedly"), Mockito.nullable(Throwable.class));

            server.shutdown();
        } finally {
            stopGroup(bossGroup);
            stopGroup(workerGroup);
        }

        Mockito.verifyNoMoreInteractions(fatalErrorHandler);
    }

    @Test
    void pipelineFactoryPassesFatalErrorHandlerToRequestHandler() throws Exception {
        FatalErrorHandler fatalErrorHandler = Mockito.mock(FatalErrorHandler.class);
        EblockerIcapServerChannelPipelineFactory factory = new EblockerIcapServerChannelPipelineFactory(
                Mockito.mock(TransactionHandler.class), 1024, fatalErrorHandler);

        Field requestorField = EblockerIcapServerChannelPipelineFactory.class.getDeclaredField("icapRequestor");
        requestorField.setAccessible(true);
        IcapRequestHandler requestHandler = (IcapRequestHandler) requestorField.get(factory);
        Field fatalErrorHandlerField = IcapRequestHandler.class.getDeclaredField("fatalErrorHandler");
        fatalErrorHandlerField.setAccessible(true);

        assertSame(fatalErrorHandler, fatalErrorHandlerField.get(requestHandler));
    }

    @Test
    void transactorIsAssignedToDedicatedDaemonExecutorGroup() throws Exception {
        TransactionHandler transactor = Mockito.mock(TransactionHandler.class);
        EblockerIcapServerChannelPipelineFactory factory = new EblockerIcapServerChannelPipelineFactory(transactor, 1048576);
        configurePipelineFactory(factory);
        EmbeddedChannel channel = new EmbeddedChannel();
        try {
            factory.initChannel(channel);
            ChannelHandlerContext transactorCtx = channel.pipeline().context("transactor");
            assertNotNull(transactorCtx);
            assertFalse(transactorCtx.executor() instanceof EventLoop);
            assertNotSame(channel.eventLoop(), transactorCtx.executor());
            EventExecutorGroup group = factory.getTransactorExecutorGroup();
            assertNotNull(group);

            AtomicReference<Thread> threadRef = new AtomicReference<>();
            CountDownLatch done = new CountDownLatch(1);
            transactorCtx.executor().execute(() -> {
                threadRef.set(Thread.currentThread());
                done.countDown();
            });
            assertTrue(done.await(2, TimeUnit.SECONDS));
            assertNotNull(threadRef.get());
            assertTrue(threadRef.get().isDaemon());
            assertTrue(threadRef.get().getName().startsWith("icap-transaction"));
        } finally {
            channel.finishAndReleaseAll();
            factory.shutdown();
        }
        assertTrue(factory.getTransactorExecutorGroup().isTerminated());
    }

    @Test
    void shutdownStopsTransactorExecutorGroup() throws Exception {
        NioEventLoopGroup bossGroup = new NioEventLoopGroup(1);
        NioEventLoopGroup workerGroup = new NioEventLoopGroup(1);
        TransactionHandler transactor = Mockito.mock(TransactionHandler.class);
        EblockerIcapServerChannelPipelineFactory factory = new EblockerIcapServerChannelPipelineFactory(transactor, 1048576);
        EblockerIcapServer server = new EblockerIcapServer(factory, 0, bossGroup, workerGroup);
        try {
            CountDownLatch started = new CountDownLatch(1);
            factory.getTransactorExecutorGroup().execute(started::countDown);
            assertTrue(started.await(2, TimeUnit.SECONDS));
            server.run();
            server.shutdown();
            assertTrue(factory.getTransactorExecutorGroup().isTerminated());
        } finally {
            if (!factory.getTransactorExecutorGroup().isTerminated()) {
                factory.shutdown();
            }
            stopGroup(bossGroup);
            stopGroup(workerGroup);
        }
    }

    @Test
    void blockingTransactionDoesNotBlockNettyEventLoop() throws Exception {
        NioEventLoopGroup bossGroup = new NioEventLoopGroup(1);
        NioEventLoopGroup workerGroup = new NioEventLoopGroup(1);
        CountDownLatch firstEntered = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        BlockingTransactionHandler transactor = new BlockingTransactionHandler(firstEntered, releaseFirst);
        EblockerIcapServerChannelPipelineFactory factory = new EblockerIcapServerChannelPipelineFactory(transactor, 1048576);
        configurePipelineFactory(factory);
        FatalErrorHandler fatalErrorHandler = Mockito.mock(FatalErrorHandler.class);
        EblockerIcapServer server = new EblockerIcapServer(factory, 0, bossGroup, workerGroup, fatalErrorHandler);
        Socket first = null;
        Socket second = null;
        try {
            server.run();
            int port = ((InetSocketAddress) getChannelFuture(server).channel().localAddress()).getPort();

            first = new Socket("127.0.0.1", port);
            first.setSoTimeout(5000);
            first.getOutputStream().write(REQMOD_REQUEST.getBytes(StandardCharsets.US_ASCII));
            first.getOutputStream().flush();
            assertTrue(firstEntered.await(2, TimeUnit.SECONDS), "first ICAP transaction did not reach transactor");

            second = new Socket("127.0.0.1", port);
            second.setSoTimeout(2000);
            second.getOutputStream().write(REQMOD_REQUEST.getBytes(StandardCharsets.US_ASCII));
            second.getOutputStream().flush();
            BufferedReader reader = new BufferedReader(new InputStreamReader(second.getInputStream(), StandardCharsets.US_ASCII));
            String statusLine = reader.readLine();
            assertNotNull(statusLine, "second ICAP request timed out: Netty event loop is blocked by transaction processing");
            assertTrue(statusLine.startsWith("ICAP/1.0 200"), "unexpected ICAP response: " + statusLine);

            assertFalse(transactor.threadNames.isEmpty());
            assertTrue(transactor.threadNames.stream().allMatch(name -> name.startsWith("icap-transaction")),
                    "transactor ran on unexpected threads: " + transactor.threadNames);
            assertTrue(transactor.allDaemon.get(), "transactor threads must be daemon threads");
            Mockito.verifyNoInteractions(fatalErrorHandler);
        } finally {
            releaseFirst.countDown();
            if (first != null) {
                first.close();
            }
            if (second != null) {
                second.close();
            }
            try {
                server.shutdown();
            } finally {
                stopGroup(bossGroup);
                stopGroup(workerGroup);
            }
        }
    }

    private static void configurePipelineFactory(EblockerIcapServerChannelPipelineFactory factory) throws Exception {
        setField(factory, "maxAggregationSize", 33554432L);
        setField(factory, "maxInitialLineLength", 65536);
        setField(factory, "maxIcapHeaderSize", 65536);
        setField(factory, "maxHttpHeaderSize", 65536);
        setField(factory, "maxChunkSize", 16384);
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private ChannelFuture getChannelFuture(EblockerIcapServer server) throws Exception {
        Field field = EblockerIcapServer.class.getDeclaredField("channelFuture");
        field.setAccessible(true);
        return (ChannelFuture) field.get(server);
    }

    private void stopGroup(NioEventLoopGroup group) {
        group.shutdownGracefully(0, 1, TimeUnit.SECONDS).syncUninterruptibly();
    }

    @ChannelHandler.Sharable
    private static class BlockingTransactionHandler extends TransactionHandler {
        private final CountDownLatch firstEntered;
        private final CountDownLatch releaseFirst;
        private final AtomicInteger calls = new AtomicInteger();
        private final AtomicBoolean allDaemon = new AtomicBoolean(true);
        private final Set<String> threadNames = ConcurrentHashMap.newKeySet();

        private BlockingTransactionHandler(CountDownLatch firstEntered, CountDownLatch releaseFirst) {
            super(null, null);
            this.firstEntered = firstEntered;
            this.releaseFirst = releaseFirst;
        }

        @Override
        public void channelRead(ChannelHandlerContext ctx, Object msg) {
            Thread thread = Thread.currentThread();
            threadNames.add(thread.getName());
            if (!thread.isDaemon()) {
                allDaemon.set(false);
            }
            if (calls.incrementAndGet() == 1) {
                firstEntered.countDown();
                try {
                    releaseFirst.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            ctx.channel().writeAndFlush(msg);
        }
    }
}

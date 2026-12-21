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
import io.netty.channel.nio.NioEventLoopGroup;
import org.eblocker.server.common.system.FatalErrorHandler;
import org.eblocker.server.icap.ch.mimo.icap.IcapRequestHandler;
import org.eblocker.server.icap.transaction.TransactionHandler;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.lang.reflect.Field;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertSame;

class EblockerIcapServerTest {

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

    private ChannelFuture getChannelFuture(EblockerIcapServer server) throws Exception {
        Field field = EblockerIcapServer.class.getDeclaredField("channelFuture");
        field.setAccessible(true);
        return (ChannelFuture) field.get(server);
    }

    private void stopGroup(NioEventLoopGroup group) {
        group.shutdownGracefully(0, 1, TimeUnit.SECONDS).syncUninterruptibly();
    }
}

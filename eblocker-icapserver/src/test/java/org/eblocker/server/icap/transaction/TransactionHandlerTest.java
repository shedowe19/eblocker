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
package org.eblocker.server.icap.transaction;

import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import org.eblocker.server.common.recorder.TransactionRecorder;
import org.eblocker.server.common.system.FatalErrorHandler;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

public class TransactionHandlerTest {

    private TransactionProcessorsConfiguration configuration;
    private TransactionRecorder recorder;
    private FatalErrorHandler fatalErrorHandler;
    private TransactionHandler handler;

    private Transaction transaction;
    private ChannelHandlerContext channelHandlerContext;
    private Channel channel;

    private TransactionProcessor successProcessor;
    private TransactionProcessor failProcessor;

    @BeforeEach
    public void setup() {
        configuration = Mockito.mock(TransactionProcessorsConfiguration.class);
        recorder = Mockito.mock(TransactionRecorder.class);
        fatalErrorHandler = Mockito.mock(FatalErrorHandler.class);
        handler = new TransactionHandler(configuration, recorder, fatalErrorHandler);

        transaction = Mockito.mock(Transaction.class);
        Mockito.when(transaction.getUrl()).thenReturn("unit test");

        channel = Mockito.mock(Channel.class);
        channelHandlerContext = Mockito.mock(ChannelHandlerContext.class);
        Mockito.when(channelHandlerContext.channel()).thenReturn(channel);

        successProcessor = Mockito.mock(TransactionProcessor.class);
        Mockito.when(successProcessor.process(Mockito.any(Transaction.class))).thenReturn(true);

        failProcessor = Mockito.mock(TransactionProcessor.class);
    }

    @Test
    public void testRequest() {
        Mockito.when(transaction.isRequest()).thenReturn(true);
        List<TransactionProcessor> requestProcessors = Arrays.asList(
                successProcessor,
                successProcessor,
                successProcessor
        );
        Mockito.when(configuration.getRequestProcessors()).thenReturn(requestProcessors);

        handler.channelRead(channelHandlerContext, transaction);

        Mockito.verify(successProcessor, Mockito.times(3)).process(transaction);
        Mockito.verify(channel).writeAndFlush(Mockito.any());
    }

    @Test
    public void testRequestAbort() {
        Mockito.when(transaction.isRequest()).thenReturn(true);
        List<TransactionProcessor> requestProcessors = Arrays.asList(
                successProcessor,
                failProcessor,
                successProcessor
        );
        Mockito.when(configuration.getRequestProcessors()).thenReturn(requestProcessors);

        handler.channelRead(channelHandlerContext, transaction);

        Mockito.verify(successProcessor, Mockito.times(1)).process(transaction);
        Mockito.verify(failProcessor, Mockito.times(1)).process(transaction);
        Mockito.verify(channel).writeAndFlush(Mockito.any());
    }

    @Test
    public void testRequestProcessorsRefresh() {
        Mockito.when(transaction.isRequest()).thenReturn(true);
        List<TransactionProcessor> requestProcessors = Collections.singletonList(successProcessor);
        Mockito.when(configuration.getRequestProcessors()).thenReturn(requestProcessors);

        int n = 10;
        for (int i = 0; i < n; ++i) {
            handler.channelRead(channelHandlerContext, transaction);
        }

        Mockito.verify(configuration, Mockito.times(n)).getRequestProcessors();
        Mockito.verify(successProcessor, Mockito.times(n)).process(transaction);
        Mockito.verify(channel, Mockito.times(n)).writeAndFlush(Mockito.any());
    }

    @Test
    public void testResponse() {
        Mockito.when(transaction.isResponse()).thenReturn(true);
        List<TransactionProcessor> responseProcessors = Arrays.asList(
                successProcessor,
                successProcessor,
                successProcessor
        );
        Mockito.when(configuration.getResponseProcessors()).thenReturn(responseProcessors);

        handler.channelRead(channelHandlerContext, transaction);

        Mockito.verify(successProcessor, Mockito.times(3)).process(transaction);
        Mockito.verify(channel).writeAndFlush(Mockito.any());
    }

    @Test
    public void testResponseAbort() {
        Mockito.when(transaction.isResponse()).thenReturn(true);
        List<TransactionProcessor> responseProcessors = Arrays.asList(
                successProcessor,
                failProcessor,
                successProcessor
        );
        Mockito.when(configuration.getResponseProcessors()).thenReturn(responseProcessors);

        handler.channelRead(channelHandlerContext, transaction);

        Mockito.verify(successProcessor, Mockito.times(1)).process(transaction);
        Mockito.verify(failProcessor, Mockito.times(1)).process(transaction);
        Mockito.verify(channel).writeAndFlush(Mockito.any());
    }

    @Test
    public void testResponseProcessorsRefresh() {
        Mockito.when(transaction.isResponse()).thenReturn(true);
        List<TransactionProcessor> responseProcessors = Collections.singletonList(successProcessor);
        Mockito.when(configuration.getResponseProcessors()).thenReturn(responseProcessors);

        int n = 10;
        for (int i = 0; i < n; ++i) {
            handler.channelRead(channelHandlerContext, transaction);
        }

        Mockito.verify(configuration, Mockito.times(n)).getResponseProcessors();
        Mockito.verify(successProcessor, Mockito.times(n)).process(transaction);
        Mockito.verify(channel, Mockito.times(n)).writeAndFlush(Mockito.any());
    }

    @Test
    public void testUpstreamForwardedResponseRunsResponseProcessors() {
        AtomicBoolean response = new AtomicBoolean(false);
        Mockito.when(transaction.isRequest()).thenAnswer(invocation -> !response.get());
        Mockito.when(transaction.isResponse()).thenAnswer(invocation -> response.get());
        Mockito.when(transaction.isComplete()).thenReturn(false);
        TransactionProcessor requestForwarder = Mockito.mock(TransactionProcessor.class);
        Mockito.when(requestForwarder.process(transaction)).thenAnswer(invocation -> {
            response.set(true);
            return false;
        });
        List<TransactionProcessor> requestProcessors = Collections.singletonList(requestForwarder);
        List<TransactionProcessor> responseProcessors = Arrays.asList(successProcessor, successProcessor);
        Mockito.when(configuration.getRequestProcessors()).thenReturn(requestProcessors);
        Mockito.when(configuration.getResponseProcessors()).thenReturn(responseProcessors);

        handler.channelRead(channelHandlerContext, transaction);

        Mockito.verify(requestForwarder).process(transaction);
        Mockito.verify(successProcessor, Mockito.times(2)).process(transaction);
        Mockito.verify(recorder).addTransaction(transaction, false);
        Mockito.verify(channel).writeAndFlush(transaction);
    }

    @Test
    public void testCompletedUpstreamForwardedResponseSkipsResponseProcessors() {
        AtomicBoolean response = new AtomicBoolean(false);
        Mockito.when(transaction.isRequest()).thenAnswer(invocation -> !response.get());
        Mockito.when(transaction.isResponse()).thenAnswer(invocation -> response.get());
        Mockito.when(transaction.isComplete()).thenReturn(true);
        TransactionProcessor requestForwarder = Mockito.mock(TransactionProcessor.class);
        Mockito.when(requestForwarder.process(transaction)).thenAnswer(invocation -> {
            response.set(true);
            return false;
        });
        Mockito.when(configuration.getRequestProcessors()).thenReturn(Collections.singletonList(requestForwarder));

        handler.channelRead(channelHandlerContext, transaction);

        Mockito.verify(requestForwarder).process(transaction);
        Mockito.verify(configuration, Mockito.never()).getResponseProcessors();
        Mockito.verify(channel).writeAndFlush(transaction);
    }

    @Test
    public void testProcessorRuntimeExceptionFailsOpen() {
        Mockito.when(transaction.isRequest()).thenReturn(true);
        TransactionProcessor failingProcessor = Mockito.mock(TransactionProcessor.class);
        Mockito.when(failingProcessor.process(transaction)).thenThrow(new RuntimeException("processor failed"));
        Mockito.when(configuration.getRequestProcessors()).thenReturn(Collections.singletonList(failingProcessor));

        handler.channelRead(channelHandlerContext, transaction);

        Mockito.verify(transaction).setComplete(true);
        Mockito.verify(channel, Mockito.times(1)).writeAndFlush(transaction);
    }

    @Test
    public void testProcessorErrorIsRethrownAfterWritingTransaction() {
        Mockito.when(transaction.isRequest()).thenReturn(true);
        TransactionProcessor failingProcessor = Mockito.mock(TransactionProcessor.class);
        AssertionError error = new AssertionError("fatal processor error");
        Mockito.when(failingProcessor.process(transaction)).thenThrow(error);
        Mockito.when(configuration.getRequestProcessors()).thenReturn(Collections.singletonList(failingProcessor));

        Assertions.assertThrows(AssertionError.class, () -> handler.channelRead(channelHandlerContext, transaction));

        Mockito.verify(transaction).setComplete(true);
        Mockito.verify(channel, Mockito.times(1)).writeAndFlush(transaction);
        Mockito.verify(fatalErrorHandler).onFatalError("ICAP TransactionHandler channelRead", error);
    }

    @Test
    public void testRecorderRuntimeExceptionFailsOpen() {
        Mockito.when(transaction.isRequest()).thenReturn(true);
        Mockito.when(configuration.getRequestProcessors()).thenReturn(Collections.singletonList(successProcessor));
        Mockito.doThrow(new RuntimeException("recorder failed")).when(recorder).addTransaction(transaction, true);

        handler.channelRead(channelHandlerContext, transaction);

        Mockito.verify(transaction).setComplete(true);
        Mockito.verify(channel, Mockito.times(1)).writeAndFlush(transaction);
    }

    @Test
    public void testExceptionCaughtClosesChannel() {
        Throwable cause = new RuntimeException("pipeline failure");

        handler.exceptionCaught(channelHandlerContext, cause);

        Mockito.verify(channelHandlerContext).close();
        Mockito.verifyNoInteractions(fatalErrorHandler);
    }

    @Test
    public void testExceptionCaughtEscalatesError() {
        AssertionError cause = new AssertionError("pipeline failure");

        handler.exceptionCaught(channelHandlerContext, cause);

        Mockito.verify(channelHandlerContext).close();
        Mockito.verify(fatalErrorHandler).onFatalError("ICAP TransactionHandler exceptionCaught", cause);
    }
}

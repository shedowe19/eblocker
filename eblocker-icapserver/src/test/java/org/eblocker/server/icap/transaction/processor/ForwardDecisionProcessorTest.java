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
package org.eblocker.server.icap.transaction.processor;

import org.eblocker.server.common.session.Session;
import org.eblocker.server.common.transaction.Decision;
import org.eblocker.server.icap.transaction.Transaction;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class ForwardDecisionProcessorTest {

    private ForwardDecisionProcessor processor;
    private Session session;
    private Transaction transaction;
    private static final String URL = "https://www.ikarussecurity.com/testviren-kostenlos-downloaden/";

    @BeforeEach
    public void setUp() {
        processor = new ForwardDecisionProcessor();
        session = Mockito.mock(Session.class);
        transaction = Mockito.mock(Transaction.class);
        Mockito.when(transaction.getSession()).thenReturn(session);
        Mockito.when(transaction.getUrl()).thenReturn(URL);
        Mockito.when(transaction.getDecision()).thenReturn(Decision.NO_DECISION);
    }

    @Test
    public void passDecisionIsExposedToDownstreamProcessorsAndResponsePhase() {
        Mockito.when(session.popForwardDecision(URL)).thenReturn(Decision.PASS);

        assertTrue(processor.process(transaction));

        Mockito.verify(transaction).setDecision(Decision.PASS);
        Mockito.verify(transaction, Mockito.never()).block();
    }

    @Test
    public void blockDecisionBlocksAndStopsProcessing() {
        Mockito.when(session.popForwardDecision(URL)).thenReturn(Decision.BLOCK);

        assertFalse(processor.process(transaction));

        Mockito.verify(transaction).block();
    }

    @Test
    public void noDecisionContinuesWithoutChangingTransactionDecision() {
        Mockito.when(session.popForwardDecision(URL)).thenReturn(Decision.NO_DECISION);

        assertTrue(processor.process(transaction));

        Mockito.verify(transaction, Mockito.never()).setDecision(Mockito.any());
        Mockito.verify(transaction, Mockito.never()).block();
    }
}

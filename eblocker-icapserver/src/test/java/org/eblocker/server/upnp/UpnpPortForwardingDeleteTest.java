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
package org.eblocker.server.upnp;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Configuration;
import org.apache.logging.log4j.core.config.LoggerConfig;
import org.apache.logging.log4j.core.config.Property;
import org.apache.logging.log4j.core.layout.PatternLayout;
import org.jupnp.controlpoint.ControlPoint;
import org.jupnp.model.action.ActionInvocation;
import org.jupnp.model.message.UpnpResponse;
import org.jupnp.model.meta.Action;
import org.jupnp.model.meta.ActionArgument;
import org.jupnp.model.meta.Service;
import org.jupnp.model.types.Datatype;
import org.jupnp.support.model.PortMapping.Protocol;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.List;

public class UpnpPortForwardingDeleteTest {
    private UpnpPortForwardingDelete add;

    private Service service;
    private UpnpPortForwarding forwarding;
    private UpnpManagementService callingService;

    @BeforeEach
    public void setup() {
        Datatype dataType = Mockito.mock(Datatype.class);
        Mockito.when(dataType.isValid(Mockito.any())).thenReturn(true);
        Mockito.when(dataType.getString(Mockito.any())).thenReturn("");

        ActionArgument actionArgument = Mockito.mock(ActionArgument.class);
        Mockito.when(actionArgument.getDatatype()).thenReturn(dataType);

        Action action = Mockito.mock(Action.class);
        Mockito.when(action.getInputArgument(Mockito.anyString())).thenReturn(actionArgument);

        service = Mockito.mock(Service.class);
        Mockito.when(service.getAction("DeletePortMapping")).thenReturn(action);

        ControlPoint controlpoint = Mockito.mock(ControlPoint.class);

        callingService = Mockito.mock(UpnpManagementService.class);

        forwarding = new UpnpPortForwarding(1, 2, "3.3.3.3", 4, "5", Protocol.TCP, true);
        add = new UpnpPortForwardingDelete(service, controlpoint, forwarding, callingService);
    }

    @AfterEach
    public void teardown() {

    }

    @Test
    public void testSuccess() {
        ActionInvocation invocation = Mockito.mock(ActionInvocation.class);

        add.success(invocation);

        Assertions.assertTrue(add.getResult().isSuccess());
    }

    @Test
    public void testFailure() {
        ActionInvocation invocation = Mockito.mock(ActionInvocation.class);
        UpnpResponse operation = null;// parameter not used in function
        String defaultMsg = "defaultMsg";

        add.failure(invocation, operation, defaultMsg);

        Assertions.assertFalse(add.getResult().isSuccess());
        Assertions.assertEquals(defaultMsg, add.getResult().getErrorMsg());
    }

    @Test
    public void testFailureLogsAtWarn() {
        Logger logger = (Logger) LogManager.getLogger(UpnpPortForwardingDelete.class);
        Configuration configuration = logger.getContext().getConfiguration();
        LoggerConfig loggerConfig = configuration.getLoggerConfig(logger.getName());
        Level previousLevel = loggerConfig.getLevel();
        CapturingAppender appender = new CapturingAppender();
        appender.start();
        loggerConfig.addAppender(appender, Level.WARN, null);
        loggerConfig.setLevel(Level.WARN);
        logger.getContext().updateLoggers();
        try {
            ActionInvocation invocation = Mockito.mock(ActionInvocation.class);
            add.failure(invocation, null, "defaultMsg");
        } finally {
            loggerConfig.removeAppender(appender.getName());
            appender.stop();
            loggerConfig.setLevel(previousLevel);
            logger.getContext().updateLoggers();
        }

        Assertions.assertTrue(appender.getMessages().stream()
                .anyMatch(message -> message.startsWith("WARN ") && message.contains("Removing port mapping failed")
                        && message.contains("defaultMsg")));
    }

    private static class CapturingAppender extends AbstractAppender {
        private final List<String> messages = new ArrayList<>();

        private CapturingAppender() {
            super("capturing", null, PatternLayout.newBuilder().withPattern("%m").build(), true, Property.EMPTY_ARRAY);
        }

        @Override
        public void append(LogEvent event) {
            if (event.getLoggerName().equals(UpnpPortForwardingDelete.class.getName())) {
                messages.add(event.getLevel() + " " + event.getMessage().getFormattedMessage());
            }
        }

        private List<String> getMessages() {
            return messages;
        }
    }
}

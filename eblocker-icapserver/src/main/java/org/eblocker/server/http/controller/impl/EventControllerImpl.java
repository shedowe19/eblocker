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
package org.eblocker.server.http.controller.impl;

import com.google.inject.Inject;
import org.eblocker.server.common.data.events.Event;
import org.eblocker.server.http.controller.EventController;
import org.eblocker.server.http.service.EventService;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;
import org.eblocker.server.http.web.exception.ForbiddenException;

import java.util.List;

/**
 * Allows loading of events for display
 */
public class EventControllerImpl implements EventController {

    private final EventService service;

    @Inject
    public EventControllerImpl(EventService service) {
        this.service = service;
    }

    /**
     * Returns a list of all events
     */
    @Override
    public List<Event> getEvents(Request request, Response response) {
        return service.getEvents();
    }

    @Override
    public void deleteSeveralEvents(Request request, Response response) {
        throw new ForbiddenException("adminconsole.developer.error.historyProtected");
    }
}

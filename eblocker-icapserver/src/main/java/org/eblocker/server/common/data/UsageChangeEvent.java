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
package org.eblocker.server.common.data;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZonedDateTime;

public class UsageChangeEvent {
    private LocalDateTime time;
    private boolean active;
    private Instant instant;

    public UsageChangeEvent(LocalDateTime time, boolean active) {
        this(time, active, null);
    }

    public UsageChangeEvent(ZonedDateTime time, boolean active) {
        this(time.toLocalDateTime(), active, time.toInstant());
    }

    @JsonCreator
    public UsageChangeEvent(@JsonProperty("time") LocalDateTime time,
                            @JsonProperty("active") boolean active,
                            @JsonProperty("instant") Instant instant) {
        this.time = time;
        this.active = active;
        this.instant = instant;
    }

    public LocalDateTime getTime() {
        return time;
    }

    public Instant getInstant() {
        return instant;
    }

    public boolean isActive() {
        return active;
    }
}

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
package org.eblocker.server.common.squid;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

@JsonIgnoreProperties(ignoreUnknown = true)
public class FailedConnection {
    // Keep enough recent occurrences to evaluate repeated TLS failures without growing the persisted entity unbounded.
    static final int MAX_OCCURRENCES = 32;

    private final List<String> deviceIds;
    private final List<String> domains;
    private final List<String> errors;
    private final Instant lastOccurrence;
    private final List<Instant> occurrences;
    private final int totalCount;
    private final Instant firstOccurrence;

    public FailedConnection(List<String> deviceIds,
                            List<String> domains,
                            List<String> errors,
                            Instant lastOccurrence) {
        this(deviceIds, domains, errors, lastOccurrence, null, null, null);
    }

    public FailedConnection(List<String> deviceIds,
                            List<String> domains,
                            List<String> errors,
                            Instant lastOccurrence,
                            List<Instant> occurrences) {
        this(deviceIds, domains, errors, lastOccurrence, occurrences, null, null);
    }

    public FailedConnection(List<String> deviceIds,
                            List<String> domains,
                            List<String> errors,
                            Instant lastOccurrence,
                            List<Instant> occurrences,
                            Integer totalCount,
                            Instant firstOccurrence) {
        this.deviceIds = deviceIds;
        this.domains = domains;
        this.errors = errors;
        this.lastOccurrence = lastOccurrence;
        this.occurrences = normalizeOccurrences(occurrences, lastOccurrence);
        this.totalCount = totalCount == null
                ? this.occurrences.size()
                : Math.max(totalCount, this.occurrences.size());
        if (firstOccurrence != null) {
            this.firstOccurrence = firstOccurrence;
        } else if (!this.occurrences.isEmpty()) {
            this.firstOccurrence = this.occurrences.get(0);
        } else {
            this.firstOccurrence = lastOccurrence;
        }
    }

    @JsonCreator
    public static FailedConnection fromJson(@JsonProperty("deviceIds") List<String> deviceIds,
                                            @JsonProperty("domains") List<String> domains,
                                            @JsonProperty("errors") List<String> errors,
                                            @JsonProperty("lastOccurrence") Instant lastOccurrence,
                                            @JsonProperty("occurrences") List<Instant> occurrences,
                                            @JsonProperty("totalCount") Integer totalCount,
                                            @JsonProperty("firstOccurrence") Instant firstOccurrence) {
        return new FailedConnection(deviceIds, domains, errors, lastOccurrence, occurrences, totalCount,
                firstOccurrence != null ? firstOccurrence : lastOccurrence);
    }

    private static List<Instant> normalizeOccurrences(List<Instant> occurrences, Instant lastOccurrence) {
        List<Instant> normalized = occurrences == null ? Collections.emptyList() : occurrences.stream()
                .filter(Objects::nonNull)
                .sorted(Comparator.naturalOrder())
                .collect(Collectors.toList());
        if (normalized.isEmpty()) {
            normalized = lastOccurrence == null
                    ? Collections.emptyList()
                    : Collections.singletonList(lastOccurrence);
        }
        if (normalized.size() > MAX_OCCURRENCES) {
            normalized = new ArrayList<>(normalized.subList(normalized.size() - MAX_OCCURRENCES, normalized.size()));
        }
        return Collections.unmodifiableList(new ArrayList<>(normalized));
    }

    public List<String> getDeviceIds() {
        return deviceIds;
    }

    public List<String> getDomains() {
        return domains;
    }

    public List<String> getErrors() {
        return errors;
    }

    public Instant getLastOccurrence() {
        return lastOccurrence;
    }

    public List<Instant> getOccurrences() {
        return occurrences;
    }

    public int getTotalCount() {
        return totalCount;
    }

    public Instant getFirstOccurrence() {
        return firstOccurrence;
    }

    @Override
    public String toString() {
        return "FailedConnection{" +
                "deviceIds=" + deviceIds +
                ", domains=" + domains +
                ", errors=" + errors +
                ", lastOccurrence=" + lastOccurrence +
                ", occurrences=" + occurrences +
                ", totalCount=" + totalCount +
                ", firstOccurrence=" + firstOccurrence +
                '}';
    }

    @Override
    public boolean equals(Object o) {
        if (this == o)
            return true;
        if (o == null || getClass() != o.getClass())
            return false;
        FailedConnection that = (FailedConnection) o;
        return totalCount == that.totalCount
                && Objects.equals(deviceIds, that.deviceIds)
                && Objects.equals(domains, that.domains)
                && Objects.equals(errors, that.errors)
                && Objects.equals(lastOccurrence, that.lastOccurrence)
                && Objects.equals(occurrences, that.occurrences)
                && Objects.equals(firstOccurrence, that.firstOccurrence);
    }

    @Override
    public int hashCode() {
        return Objects.hash(deviceIds, domains, errors, lastOccurrence, occurrences, totalCount, firstOccurrence);
    }
}

/*
 * Copyright 2026 eBlocker Open Source GmbH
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
package org.eblocker.server.common.network;

import org.eblocker.server.common.data.IpAddress;

import java.util.Optional;

/**
 * Looks up the link-layer address currently associated with an IP address in the
 * operating system's neighbor table.
 */
public interface NeighborTable {
    /**
     * @param ipAddress IP address to look up
     * @return lower-case, colon-separated MAC address if a valid neighbor entry exists
     */
    Optional<String> findHardwareAddress(IpAddress ipAddress);
}

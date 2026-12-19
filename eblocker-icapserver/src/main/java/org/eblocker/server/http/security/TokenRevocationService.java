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
 * distributed under the License is distributed on an "AS IS" basis,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package org.eblocker.server.http.security;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.http.web.exception.UnauthorizedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Global revocation epoch for user-session JWTs. Every credential change increments the epoch; tokens
 * carrying an older (or missing) version claim are rejected. Internal system and Squid error-page tokens
 * are exempt so diagnostics and blocker pages keep working across admin password changes.
 */
@Singleton
public class TokenRevocationService {

    public static final String TOKEN_VERSION_CLAIM = "tv";
    public static final long INITIAL_EPOCH = 0L;
    public static final String TOKEN_INVALID_ERROR = "error.token.invalid";

    private static final Logger LOG = LoggerFactory.getLogger(TokenRevocationService.class);

    private final DataSource dataSource;
    private final Object lock = new Object();
    private volatile boolean loaded;
    private volatile long epoch = INITIAL_EPOCH;

    @Inject
    public TokenRevocationService(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /**
     * Returns the current revocation epoch, loading it lazily from persistent storage on first use.
     */
    public long getCurrentEpoch() {
        if (!loaded) {
            ensureLoaded();
        }
        return epoch;
    }

    private void ensureLoaded() {
        synchronized (lock) {
            if (loaded) {
                return;
            }
            if (dataSource == null) {
                loaded = true;
                return;
            }
            try {
                long persisted = dataSource.getTokenRevocationEpoch();
                if (persisted > epoch) {
                    epoch = persisted;
                }
                loaded = true;
                LOG.debug("Loaded authentication token revocation epoch {}", epoch);
            } catch (RuntimeException e) {
                // Keep the service usable; retry on the next access. Issued tokens use the in-memory epoch
                // and are rejected if a later successful load finds a newer persisted epoch.
                LOG.warn("Could not load authentication token revocation epoch; using in-memory epoch {}: {}",
                        epoch, e.toString());
            }
        }
    }

    /**
     * Invalidates all previously issued user-session tokens by incrementing the persisted epoch.
     */
    public long revokeAll() {
        if (!loaded) {
            ensureLoaded();
        }
        synchronized (lock) {
            long next = epoch + 1;
            epoch = next;
            if (dataSource != null) {
                try {
                    dataSource.setTokenRevocationEpoch(next);
                } catch (RuntimeException e) {
                    LOG.error("Could not persist authentication token revocation epoch {}; previously issued "
                            + "tokens are rejected in this process but may become valid again after a restart",
                            next, e);
                }
            }
            LOG.info("Invalidated all issued user session tokens (revocation epoch {})", next);
            return next;
        }
    }

    /**
     * System tokens (diagnostics) and Squid error-page tokens are not tied to an admin user session and
     * must keep working across credential changes.
     */
    public boolean isExempt(AppContext appContext) {
        return appContext == AppContext.SYSTEM || appContext == AppContext.SQUID_ERROR;
    }

    /**
     * Rejects a verified token if its version claim does not match the current revocation epoch.
     * Legacy tokens without a version claim are treated as epoch 0.
     */
    public void validateToken(TokenInfo tokenInfo) {
        if (tokenInfo == null) {
            throw new UnauthorizedException(TOKEN_INVALID_ERROR);
        }
        if (isExempt(tokenInfo.getAppContext())) {
            return;
        }
        long currentEpoch = getCurrentEpoch();
        if (tokenInfo.getTokenVersion() != currentEpoch) {
            throw new UnauthorizedException(TOKEN_INVALID_ERROR);
        }
    }
}

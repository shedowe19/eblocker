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
package org.eblocker.server.http.security;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import org.eblocker.registration.ProductFeature;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.IpAddress;
import org.eblocker.server.common.data.UserModule;
import org.eblocker.server.common.data.events.EventLogger;
import org.eblocker.server.common.data.events.Events;
import org.eblocker.server.common.system.ScriptRunner;
import org.eblocker.server.common.update.AutomaticUpdater;
import org.eblocker.server.common.update.SystemUpdater;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.service.ProductInfoService;
import org.eblocker.server.http.service.UserService;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.eblocker.server.http.web.exception.ServiceException;
import org.eblocker.server.http.web.exception.UnauthorizedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;

@Singleton
public class SecurityService {

    private static final Logger LOG = LoggerFactory.getLogger(SecurityService.class);
    private static final String EXCEPTION_STRING_ERROR_CREDENTIALS_INVALID = "error.credentials.invalid";
    private static final IpAddress UNKNOWN_IP = IpAddress.parse("0.0.0.0");

    private final JsonWebTokenHandler tokenHandler;
    private final TokenRevocationService tokenRevocationService;
    private final long tokenUserValiditySeconds;
    private final long passwordResetValiditySeconds;
    private final long passwordResetGracePeriodSeconds;
    private final long tokenDashboardValiditySeconds;
    private final DataSource dataSource;
    private final SystemUpdater systemUpdater;
    private final AutomaticUpdater automaticUpdater;
    private ScriptRunner scriptRunner;
    private String prepareShutdownScript;
    private EventLogger eventLogger;
    private final DeviceService deviceService;
    private final UserService userService;
    private final ProductInfoService productInfoService;
    private Map<IpAddress, Instant> nextPasswordEntryPermittedAt = new ConcurrentHashMap<>();
    private Map<IpAddress, Integer> failedPasswordAttempts = new ConcurrentHashMap<>();
    private final Semaphore semaphore = new Semaphore(1);
    private final long passwordFailedMaxPenaltySeconds;
    private final long passwordFailedPenaltyIncrementSeconds;
    private final BootIdProvider bootIdProvider;
    private Clock clock;

    public SecurityService(
            JsonWebTokenHandler tokenHandler,
            long tokenUserValiditySeconds,
            long tokenDashboardValiditySeconds,
            long passwordResetValiditySeconds,
            long passwordResetGracePeriodSeconds,
            DataSource dataSource,
            SystemUpdater systemUpdater,
            AutomaticUpdater automaticUpdater,
            ScriptRunner scriptRunner,
            String prepareShutdownScript,
            EventLogger eventLogger,
            DeviceService deviceService,
            UserService userService,
            ProductInfoService productInfoService,
            long passwordFailedMaxPenaltySeconds,
            long passwordFailedPenaltyIncrementSeconds,
            Clock clock
    ) {
        this(tokenHandler, tokenUserValiditySeconds, tokenDashboardValiditySeconds, passwordResetValiditySeconds,
                passwordResetGracePeriodSeconds, dataSource, systemUpdater, automaticUpdater, scriptRunner,
                prepareShutdownScript, eventLogger, deviceService, userService, productInfoService,
                passwordFailedMaxPenaltySeconds, passwordFailedPenaltyIncrementSeconds, clock, new BootIdProvider(),
                resolveRevocationService(tokenHandler));
    }

    public SecurityService(
            JsonWebTokenHandler tokenHandler,
            long tokenUserValiditySeconds,
            long tokenDashboardValiditySeconds,
            long passwordResetValiditySeconds,
            long passwordResetGracePeriodSeconds,
            DataSource dataSource,
            SystemUpdater systemUpdater,
            AutomaticUpdater automaticUpdater,
            ScriptRunner scriptRunner,
            String prepareShutdownScript,
            EventLogger eventLogger,
            DeviceService deviceService,
            UserService userService,
            ProductInfoService productInfoService,
            long passwordFailedMaxPenaltySeconds,
            long passwordFailedPenaltyIncrementSeconds,
            Clock clock,
            BootIdProvider bootIdProvider
    ) {
        this(tokenHandler, tokenUserValiditySeconds, tokenDashboardValiditySeconds, passwordResetValiditySeconds,
                passwordResetGracePeriodSeconds, dataSource, systemUpdater, automaticUpdater, scriptRunner,
                prepareShutdownScript, eventLogger, deviceService, userService, productInfoService,
                passwordFailedMaxPenaltySeconds, passwordFailedPenaltyIncrementSeconds, clock, bootIdProvider,
                resolveRevocationService(tokenHandler));
    }

    @Inject
    public SecurityService(
            JsonWebTokenHandler tokenHandler,
            @Named("authentication.token.user.validity.seconds") long tokenUserValiditySeconds,
            @Named("authentication.token.dashboard.validity.seconds") long tokenDashboardValiditySeconds,
            @Named("authentication.passwordReset.validity.seconds") long passwordResetValiditySeconds,
            @Named("authentication.passwordReset.gracePeriod.seconds") long passwordResetGracePeriodSeconds,
            DataSource dataSource,
            SystemUpdater systemUpdater,
            AutomaticUpdater automaticUpdater,
            ScriptRunner scriptRunner,
            @Named("prepare.shutdown.command") String prepareShutdownScript,
            EventLogger eventLogger,
            DeviceService deviceService,
            UserService userService,
            ProductInfoService productInfoService,
            @Named("authentication.passwordFailed.maxPenalty.seconds") long passwordFailedMaxPenaltySeconds,
            @Named("authentication.passwordFailed.penaltyIncrement.seconds") long passwordFailedPenaltyIncrementSeconds,
            Clock clock,
            BootIdProvider bootIdProvider,
            TokenRevocationService tokenRevocationService
    ) {
        this.tokenHandler = tokenHandler;
        this.tokenRevocationService = tokenRevocationService != null
                ? tokenRevocationService
                : resolveRevocationService(tokenHandler);
        this.tokenUserValiditySeconds = tokenUserValiditySeconds;
        this.tokenDashboardValiditySeconds = tokenDashboardValiditySeconds;
        this.passwordResetValiditySeconds = passwordResetValiditySeconds;
        this.passwordResetGracePeriodSeconds = passwordResetGracePeriodSeconds;
        this.dataSource = dataSource;
        this.systemUpdater = systemUpdater;
        this.automaticUpdater = automaticUpdater;
        this.scriptRunner = scriptRunner;
        this.prepareShutdownScript = prepareShutdownScript;
        this.eventLogger = eventLogger;
        this.deviceService = deviceService;
        this.userService = userService;
        this.productInfoService = productInfoService;
        this.passwordFailedMaxPenaltySeconds = passwordFailedMaxPenaltySeconds;
        this.passwordFailedPenaltyIncrementSeconds = passwordFailedPenaltyIncrementSeconds;
        this.clock = clock;
        this.bootIdProvider = bootIdProvider;
    }

    private static TokenRevocationService resolveRevocationService(JsonWebTokenHandler tokenHandler) {
        if (tokenHandler == null) {
            return new TokenRevocationService(null);
        }
        TokenRevocationService revocationService = tokenHandler.getTokenRevocationService();
        return revocationService != null ? revocationService : new TokenRevocationService(null);
    }

    public JsonWebToken generateToken(Credentials credentials, IpAddress ip, AppContext appContext) {
        verifyPassword(credentials, ip);
        // isPasswordRequired: is PW hash in redis
        return generateToken(isPasswordRequired(), appContext, tokenUserValiditySeconds, true);
    }

    public JsonWebToken generateConsoleToken(AppContext appContext) {
        // FIXME: generalize -- this probably does not need to be a special 'console' method
        // This token can be generated w/o password
        // Last param
        return generateToken(isPasswordRequired(), appContext, tokenUserValiditySeconds, !isPasswordRequired());
    }

    public JsonWebToken generateToken(AppContext appContext) {
        if (appContext.isPasswordRequired()) {
            LOG.info("Need password to access context {}", appContext);
            throw new UnauthorizedException("error.token.noPassword");
        }
        return generateToken(false, appContext, tokenDashboardValiditySeconds, true);
    }

    private JsonWebToken generateToken(boolean passwordRequired, AppContext context, long tokenValiditySeconds, boolean isAuthenticationValid) {
        if (context == AppContext.SYSTEM) {
            LOG.error("System app context can only be accessed internally");
            throw new UnauthorizedException("error.token.invalidContext");
        }
        return tokenHandler.generateToken(passwordRequired, context, tokenValiditySeconds, isAuthenticationValid);
    }

    public JsonWebToken renewToken(TokenInfo tokenInfo) {
        tokenRevocationService.validateToken(tokenInfo);
        //TODO: isPasswordRequired() should take AppContext into account.
        //      Currently, renewToken() is only used in Console context, so that there is no difference.
        //      But as soon as we use renewToken() also for the Dashboard, this becomes relevant!
        return generateToken(isPasswordRequired(), tokenInfo.getAppContext(), tokenInfo.getTokenValiditySeconds(), tokenInfo.isAuthenticationValid());
    }

    public JsonWebToken renewToken(AppContext appContext) {
        // if the securityProcessor has passed this call, then we can renew the token w/o another password entry
        return generateToken(isPasswordRequired(), appContext, tokenUserValiditySeconds, true);
    }

    public void verifyPassword(Credentials credentials, IpAddress ip) {
        byte[] passwordHash = dataSource.getPasswordHash();
        if (passwordHash == null) {
            return;
        }
        if (credentials.getCurrentPassword() == null) {
            throw new UnauthorizedException(EXCEPTION_STRING_ERROR_CREDENTIALS_INVALID);
        }
        IpAddress rateLimitIp = rateLimitKey(ip);
        // Is a password required at all?
        if ("".equals(credentials.getCurrentPassword())) {
            if (!PasswordUtil.verifyPassword(credentials.getCurrentPassword(), passwordHash)) {
                // Password is required
                throw new UnauthorizedException(EXCEPTION_STRING_ERROR_CREDENTIALS_INVALID);
            } else {
                // No password required
                upgradePasswordHashIfNeeded(credentials.getCurrentPassword(), passwordHash);
                return;
            }
        }
        try {
            // Can the user enter a password or is a waiting period required?
            semaphore.acquire();
            long secondsToWait = passwordEntryInSeconds(rateLimitIp);
            semaphore.release();
            if (secondsToWait > 0) {
                // Need to wait longer
                throw new UnauthorizedException("error.credentials.too.soon");
            }

            if (!PasswordUtil.verifyPassword(credentials.getCurrentPassword(), passwordHash)) {
                // Invalid password, start waiting-time
                semaphore.acquire();
                // Depends on number of previous failed logins
                int previousFailedLogins = failedPasswordAttempts.getOrDefault(rateLimitIp, 0);
                long nextPasswordEntryInSeconds = Math.min(
                        (previousFailedLogins + 1) * passwordFailedPenaltyIncrementSeconds,
                        passwordFailedMaxPenaltySeconds);

                nextPasswordEntryPermittedAt.put(rateLimitIp, clock.instant().plusSeconds(nextPasswordEntryInSeconds));

                // Remember this failed login
                failedPasswordAttempts.put(rateLimitIp, previousFailedLogins + 1);
                semaphore.release();
                throw new UnauthorizedException(EXCEPTION_STRING_ERROR_CREDENTIALS_INVALID);
            }
            semaphore.acquire();
            // Everything fine, no delay till next entry needed
            nextPasswordEntryPermittedAt.remove(rateLimitIp);
            // No recent failed logins to remember
            failedPasswordAttempts.remove(rateLimitIp);
            semaphore.release();
            upgradePasswordHashIfNeeded(credentials.getCurrentPassword(), passwordHash);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new UnauthorizedException("error.credentials.interrupted");
        }
    }

    private IpAddress rateLimitKey(IpAddress ip) {
        return ip != null ? ip : UNKNOWN_IP;
    }

    private void upgradePasswordHashIfNeeded(String password, byte[] passwordHash) {
        if (PasswordUtil.needsRehash(passwordHash)) {
            dataSource.setPasswordHash(PasswordUtil.hashPassword(password));
        }
    }

    public long passwordEntryInSeconds(IpAddress ip) {
        Instant now = clock.instant();
        return Duration.between(now, this.nextPasswordEntryPermittedAt.getOrDefault(rateLimitKey(ip), now)).getSeconds();
    }

    public boolean isPasswordRequired() {
        return dataSource.getPasswordHash() != null;
    }

    private Map<String, String> preparePasswordChangeDetails(IpAddress ipAddress) {
        Map<String, String> details = new HashMap<>();
        if (ipAddress == null) {
            details.put("ipAddress", "unknown");
            return details;
        }
        details.put("ipAddress", ipAddress.toString());
        Device device = deviceService.getDeviceByIp(ipAddress);
        if (device != null) {
            details.put("deviceName", device.getName());
            int userId = device.getOperatingUser();
            // Only if FAM-feature is available, otherwise there are no users
            if (productInfoService.hasFeature(ProductFeature.FAM)) {
                UserModule user = userService.getUserById(userId);
                // Only if user is not system user
                if (!user.isSystem()) {
                    details.put("userName", user.getName());
                }
            }
        }
        return details;
    }

    public void setPassword(Credentials credentials, IpAddress ipAddress) {
        verifyPassword(credentials, ipAddress);
        // Log change of password in events
        eventLogger.log(Events.adminPasswordChanged(preparePasswordChangeDetails(ipAddress)));

        dataSource.setPasswordHash(PasswordUtil.hashPassword(credentials.getNewPassword()));
        tokenRevocationService.revokeAll();
    }

    public void removePassword(Credentials credentials, IpAddress ipAddress) {
        verifyPassword(credentials, ipAddress);
        // Log removal of password in events
        eventLogger.log(Events.adminPasswordRemoved(preparePasswordChangeDetails(ipAddress)));

        dataSource.deletePasswordHash();
        tokenRevocationService.revokeAll();
    }

    public PasswordResetToken initiateReset() {
        //
        // Remember the current auto update status and switch auto-updates off
        //
        boolean autoUpdateActivated = automaticUpdater.isActivated();
        automaticUpdater.setActivated(false);

        //
        // Is update currently running?
        // If yes, or if error occurs, restore auto-update state
        //
        try {
            if (systemUpdater.getUpdateStatus() == SystemUpdater.State.UPDATING) {
                restoreAutoUpdateState(autoUpdateActivated);
                throw new BadRequestException("error.password.reset.update.running");
            }
        } catch (IOException e) {
            restoreAutoUpdateState(autoUpdateActivated);
            throw new ServiceException("error.password.reset.update.unknown", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            restoreAutoUpdateState(autoUpdateActivated);
            throw new ServiceException("error.password.reset.update.unknown", e);
        }

        Date validTill = new Date(System.currentTimeMillis() + 1000L * passwordResetValiditySeconds);
        PasswordResetToken passwordResetToken = new PasswordResetToken(
                UUID.randomUUID().toString(),
                validTill,
                passwordResetGracePeriodSeconds,
                autoUpdateActivated,
                bootIdProvider.getBootId()
        );

        dataSource.save(passwordResetToken);

        dataSource.saveSynchronously();

        try {
            scriptRunner.runScript(prepareShutdownScript);
        } catch (IOException e) {
            throw new ServiceException("error.password.reset.cannot.prepare.shutdown", e);

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ServiceException("error.password.reset.cannot.prepare.shutdown", e);
        }

        return passwordResetToken;
    }

    private void restoreAutoUpdateState(boolean autoUpdateActivated) {
        if (autoUpdateActivated) {
            automaticUpdater.setActivated(true);
        }
    }

    public void executeReset(PasswordResetToken passwordResetToken, IpAddress ipAddress) {
        completeReset(passwordResetToken, true, ipAddress);
    }

    public void cancelReset(PasswordResetToken passwordResetToken) {
        completeReset(passwordResetToken, false, null);
    }

    private void completeReset(PasswordResetToken passwordResetToken, boolean executeReset, IpAddress ipAddress) {
        PasswordResetToken savedToken = dataSource.get(PasswordResetToken.class);
        if (savedToken == null) {
            throw new UnauthorizedException("error.password.reset.not.initiated");
        }
        if (savedToken.getResetToken() == null || !savedToken.getResetToken().equals(passwordResetToken.getResetToken())) {
            throw new UnauthorizedException("error.password.reset.invalid.token");
        }
        if (savedToken.getValidTill() == null || savedToken.getValidTill().before(new Date())) {
            throw new UnauthorizedException("error.password.reset.token.expired");
        }
        if (executeReset) {
            String currentBootId = bootIdProvider.getBootId();
            String savedBootId = savedToken.getBootId();
            if (savedBootId == null || currentBootId == null || savedBootId.equals(currentBootId)) {
                LOG.warn("Password reset requires a reboot before execution");
                throw new UnauthorizedException("error.password.reset.reboot.required");
            }
        }

        //
        // restore update functionality
        //
        if (savedToken.isAutoUpdateActive()) {
            automaticUpdater.setActivated(true);
        }

        //
        // Delete password hash
        //
        if (executeReset) {
            // Create event to log password removal
            eventLogger.log(Events.adminPasswordReset(preparePasswordChangeDetails(ipAddress)));
            dataSource.deletePasswordHash();
            tokenRevocationService.revokeAll();
        }
        dataSource.delete(PasswordResetToken.class);
    }

    public TokenInfo verifyToken(String encodedToken) {
        return tokenHandler.verifyToken(encodedToken);
    }
}

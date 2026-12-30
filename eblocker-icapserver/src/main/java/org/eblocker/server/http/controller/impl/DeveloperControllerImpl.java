package org.eblocker.server.http.controller.impl;

import com.google.inject.Inject;
import org.eblocker.server.common.developer.DeveloperActivationError;
import org.eblocker.server.common.developer.DeveloperActivationException;
import org.eblocker.server.common.developer.DeveloperActivationRequest;
import org.eblocker.server.common.developer.DeveloperModeStatus;
import org.eblocker.server.common.developer.DeveloperPrivilegedService;
import org.eblocker.server.common.developer.DeveloperRootPasswordRequest;
import org.eblocker.server.common.developer.DeveloperSshKey;
import org.eblocker.server.common.developer.DeveloperSshKeysRequest;
import org.eblocker.server.common.developer.DeveloperSshState;
import org.eblocker.server.common.developer.DeveloperStatus;
import org.eblocker.server.common.developer.DeveloperTokenException;
import org.eblocker.server.http.controller.DeveloperController;
import org.eblocker.server.http.service.DeveloperModeService;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.eblocker.server.http.web.exception.ConflictException;
import org.eblocker.server.http.web.exception.ForbiddenException;

import java.util.Arrays;
import java.util.List;

public class DeveloperControllerImpl implements DeveloperController {

    private static final int MIN_PASSWORD_LENGTH = 8;

    private final DeveloperModeService modeService;
    private final DeveloperPrivilegedService privilegedService;

    @Inject
    public DeveloperControllerImpl(DeveloperModeService modeService,
                                   DeveloperPrivilegedService privilegedService) {
        this.modeService = modeService;
        this.privilegedService = privilegedService;
    }

    @Override
    public DeveloperStatus status(Request request, Response response) {
        return buildStatus();
    }

    @Override
    public DeveloperStatus activate(Request request, Response response) {
        DeveloperActivationRequest activationRequest = request.getBodyAs(DeveloperActivationRequest.class);
        String key = activationRequest == null ? null : activationRequest.getKey();
        if (key == null || key.isBlank()) {
            throw new BadRequestException("adminconsole.developer.error.invalidKey");
        }
        try {
            modeService.activate(key);
        } catch (DeveloperActivationException e) {
            throw new BadRequestException(activationErrorKey(e.getError()), e);
        } catch (DeveloperTokenException e) {
            throw new BadRequestException("adminconsole.developer.error.invalidToken", e);
        }
        return buildStatus();
    }

    @Override
    public DeveloperStatus deactivate(Request request, Response response) {
        requireActive();
        modeService.deactivate();
        return buildStatus();
    }

    @Override
    public void setRootPassword(Request request, Response response) {
        requireActive();
        DeveloperRootPasswordRequest passwordRequest = request.getBodyAs(DeveloperRootPasswordRequest.class);
        String password = passwordRequest == null ? null : passwordRequest.getPassword();
        char[] passwordChars = password == null ? new char[0] : password.toCharArray();
        try {
            if (passwordChars.length < MIN_PASSWORD_LENGTH) {
                throw new BadRequestException("adminconsole.developer.error.passwordTooShort");
            }
            try {
                privilegedService.setRootPassword(passwordChars);
            } catch (IllegalArgumentException e) {
                throw new BadRequestException("adminconsole.developer.error.invalidPassword", e);
            }
        } finally {
            Arrays.fill(passwordChars, '\0');
        }
        response.setResponseNoContent();
    }

    @Override
    public DeveloperSshState getSshState(Request request, Response response) {
        requireActive();
        return new DeveloperSshState(privilegedService.isSshEnabled());
    }

    @Override
    public DeveloperSshState setSshState(Request request, Response response) {
        requireActive();
        DeveloperSshState sshState = request.getBodyAs(DeveloperSshState.class);
        if (sshState == null || sshState.getEnabled() == null) {
            throw new BadRequestException("adminconsole.developer.error.invalidRequest");
        }
        if (sshState.isEnabled()) {
            if (!privilegedService.isRootPasswordSet() && privilegedService.listSshKeys().isEmpty()) {
                throw new ConflictException("adminconsole.developer.error.credentialsRequired");
            }
            privilegedService.enableSsh();
        } else {
            privilegedService.disableSsh();
        }
        return new DeveloperSshState(privilegedService.isSshEnabled());
    }

    @Override
    public List<DeveloperSshKey> getSshKeys(Request request, Response response) {
        requireActive();
        return privilegedService.listSshKeys();
    }

    @Override
    public List<DeveloperSshKey> setSshKeys(Request request, Response response) {
        requireActive();
        DeveloperSshKeysRequest keysRequest = request.getBodyAs(DeveloperSshKeysRequest.class);
        if (keysRequest == null || keysRequest.getKeys() == null) {
            throw new BadRequestException("adminconsole.developer.error.invalidRequest");
        }
        try {
            privilegedService.setSshKeys(keysRequest.getKeys());
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("adminconsole.developer.error.invalidSshKey", e);
        }
        return privilegedService.listSshKeys();
    }

    private void requireActive() {
        if (!modeService.isActive()) {
            throw new ForbiddenException("adminconsole.developer.error.inactive");
        }
    }

    private DeveloperStatus buildStatus() {
        DeveloperModeStatus modeStatus = modeService.getStatus();
        if (!modeService.isActive()) {
            return new DeveloperStatus(false, null,
                    modeStatus == null ? null : modeStatus.getDeviceId(),
                    modeStatus == null ? null : modeStatus.getServerUrl(),
                    false, false, false, 0);
        }
        if (modeStatus == null) {
            return new DeveloperStatus(true, null, null, null, false, false, false, 0);
        }
        List<DeveloperSshKey> sshKeys = privilegedService.listSshKeys();
        int sshKeyCount = sshKeys == null ? 0 : sshKeys.size();
        return new DeveloperStatus(modeStatus.isActive(), modeStatus.getActivatedAt(),
                modeStatus.getDeviceId(), modeStatus.getServerUrl(),
                privilegedService.isSshEnabled(), privilegedService.isSshRunning(),
                privilegedService.isRootPasswordSet(), sshKeyCount);
    }

    private static String activationErrorKey(DeveloperActivationError error) {
        if (error == null) {
            return "adminconsole.developer.error.invalidResponse";
        }
        switch (error) {
            case INVALID_KEY:
                return "adminconsole.developer.error.invalidKey";
            case RATE_LIMITED:
                return "adminconsole.developer.error.rateLimited";
            case SERVER_UNREACHABLE:
                return "adminconsole.developer.error.serverUnreachable";
            case SERVER_ERROR:
                return "adminconsole.developer.error.serverError";
            case INVALID_RESPONSE:
                return "adminconsole.developer.error.invalidResponse";
            default:
                return "adminconsole.developer.error.invalidResponse";
        }
    }
}

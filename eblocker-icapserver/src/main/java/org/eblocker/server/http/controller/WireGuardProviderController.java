package org.eblocker.server.http.controller;

import io.netty.buffer.ByteBuf;
import org.eblocker.server.http.model.WireGuardProviderClientConfigView;
import org.eblocker.server.http.model.WireGuardProviderImportResult;
import org.eblocker.server.http.model.WireGuardProviderKeypairResponse;
import org.eblocker.server.http.model.WireGuardProviderPreflightReport;
import org.eblocker.server.http.model.WireGuardProviderProfileView;
import org.eblocker.server.http.model.WireGuardProviderRoutingView;
import org.eblocker.server.http.model.WireGuardProviderStatusView;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;

import java.util.List;

/**
 * Developer-gated WireGuard provider API under
 * {@code /api/adminconsole/developer/wireguard/provider}.
 */
public interface WireGuardProviderController {

    WireGuardProviderStatusView getStatus(Request request, Response response);

    List<WireGuardProviderProfileView> getProfiles(Request request, Response response);

    Object createProfile(Request request, Response response);

    WireGuardProviderImportResult importProfile(Request request, Response response);

    WireGuardProviderProfileView getProfile(Request request, Response response);

    Object updateProfile(Request request, Response response);

    Object deleteProfile(Request request, Response response);

    Object generateKeypair(Request request, Response response);

    WireGuardProviderRoutingView getRouting(Request request, Response response);

    Object updateRouting(Request request, Response response);

    Object setDevices(Request request, Response response);

    Object setEnabled(Request request, Response response);

    WireGuardProviderPreflightReport getPreflight(Request request, Response response);

    WireGuardProviderStatusView reset(Request request, Response response);

    WireGuardProviderClientConfigView getClientConfig(Request request, Response response);

    ByteBuf getQrCode(Request request, Response response);
}

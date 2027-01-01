package org.eblocker.server.common.network;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;

import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Default system probe for provider preflight. Uses the system resolver and
 * {@code /usr/sbin/ip route get}; the commands are fixed absolute paths and
 * receive validated literal addresses only.
 */
@Singleton
public class WireGuardProviderSystemProbeImpl implements WireGuardProviderSystemProbe {

    private static final String IP_COMMAND = "/usr/sbin/ip";
    private static final Path WIREGUARD_MODULE_PATH = Paths.get("/sys/module/wireguard");
    private static final String DEFAULT_WG_COMMAND = "/usr/bin/wg";

    private final String standardInterface;
    private final String wgCommand;
    private final WireGuardSystemProbe wireGuardSystemProbe;
    private final NetworkInterfaceWrapper networkInterface;

    @Inject
    public WireGuardProviderSystemProbeImpl(@Named("network.interface.name") String standardInterface,
                                            @Named("wireguard.command") String wgCommand,
                                            WireGuardSystemProbe wireGuardSystemProbe,
                                            NetworkInterfaceWrapper networkInterface) {
        this.standardInterface = standardInterface;
        this.wgCommand = wgCommand;
        this.wireGuardSystemProbe = wireGuardSystemProbe;
        this.networkInterface = networkInterface;
    }

    @Override
    public List<String> resolveHost(String host) {
        List<String> result = new ArrayList<>();
        if (host == null || host.trim().isEmpty()) {
            return result;
        }
        try {
            for (InetAddress address : InetAddress.getAllByName(host.trim())) {
                result.add(address.getHostAddress());
            }
        } catch (UnknownHostException e) {
            return result;
        }
        return result;
    }

    @Override
    public boolean isWanRoutable(String address) {
        if (address == null || address.trim().isEmpty()) {
            return false;
        }
        String literal = address.trim();
        if (!literal.matches("[0-9a-fA-F:.]+")) {
            return false;
        }
        List<String> command = new ArrayList<>();
        command.add(IP_COMMAND);
        if (literal.indexOf(':') >= 0) {
            command.add("-6");
        }
        command.add("route");
        command.add("get");
        command.add(literal);
        try {
            Process process = new ProcessBuilder(command)
                    .redirectErrorStream(true)
                    .start();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (!process.waitFor(3, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return false;
            }
            if (process.exitValue() != 0) {
                return false;
            }
            return output.contains("dev " + standardInterface) && !output.contains("dev wg1");
        } catch (IOException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    @Override
    public boolean isKernelModuleAvailable() {
        return Files.isDirectory(WIREGUARD_MODULE_PATH);
    }

    @Override
    public boolean areToolsAvailable() {
        String command = wgCommand == null || wgCommand.trim().isEmpty() ? DEFAULT_WG_COMMAND : wgCommand.trim();
        return Files.isExecutable(Paths.get(command));
    }

    @Override
    public boolean isIpv6ForwardingEnabled() {
        return wireGuardSystemProbe != null && wireGuardSystemProbe.isIpv6ForwardingEnabled();
    }

    @Override
    public boolean isIp6TablesNatAvailable() {
        return wireGuardSystemProbe != null && wireGuardSystemProbe.isIp6TablesNatAvailable();
    }

    @Override
    public boolean isLocalDnsListenerReachable() {
        return wireGuardSystemProbe != null && wireGuardSystemProbe.isLocalDnsListenerReachable();
    }

    @Override
    public boolean hasGlobalIpv6Address() {
        return networkInterface != null && networkInterface.hasGlobalIp6Address();
    }
}

package org.eblocker.server.http.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import org.eblocker.server.common.data.wireguard.WireGuardProviderPeer;
import org.eblocker.server.common.data.wireguard.WireGuardProviderProfile;
import org.eblocker.server.common.data.wireguard.WireGuardProviderRuntimeStatus;
import org.eblocker.server.common.system.LoggingProcess;
import org.eblocker.server.common.system.ScriptRunner;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

/**
 * Java side of the root helper {@code wireguard-provider-control}. Profile
 * secrets are passed only through owner-{@code icapd} regular transfer files
 * under the configured tmp directory; they never appear in argv, environment
 * or log messages. Helper output is limited to public keys, counters,
 * handshake timestamps, interface state and generic errors.
 */
@Singleton
public class WireGuardProviderControlService {

    private static final String TRANSFER_CONF_PREFIX = "eblocker-wireguard-provider-";
    private static final String TRANSFER_CONF_SUFFIX = ".conf";
    private static final String TRANSFER_KEY_PREFIX = "eblocker-wireguard-provider-key-";
    private static final String TRANSFER_KEY_SUFFIX = ".key";

    private final ScriptRunner scriptRunner;
    private final ObjectMapper objectMapper;
    private final String command;
    private final Path transferDirectory;

    @Inject
    public WireGuardProviderControlService(ScriptRunner scriptRunner,
                                           ObjectMapper objectMapper,
                                           @Named("wireguard.provider.command") String command,
                                           @Named("tmpDir") String tmpDir) {
        this(scriptRunner, objectMapper, command, Paths.get(tmpDir));
    }

    public WireGuardProviderControlService(ScriptRunner scriptRunner,
                                           ObjectMapper objectMapper,
                                           String command) {
        this(scriptRunner, objectMapper, command, Paths.get("/opt/eblocker-icap/tmp"));
    }

    WireGuardProviderControlService(ScriptRunner scriptRunner,
                                    ObjectMapper objectMapper,
                                    String command,
                                    Path transferDirectory) {
        this.scriptRunner = scriptRunner;
        this.objectMapper = objectMapper;
        this.command = command;
        this.transferDirectory = transferDirectory.toAbsolutePath().normalize();
    }

    public static final class Keypair {
        private final String privateKey;
        private final String publicKey;

        public Keypair(String privateKey, String publicKey) {
            this.privateKey = privateKey;
            this.publicKey = publicKey;
        }

        public String getPrivateKey() {
            return privateKey;
        }

        public String getPublicKey() {
            return publicKey;
        }
    }

    public void up(WireGuardProviderProfile profile, int routeId, int mtu) {
        Path conf = writeTransferConf(profile);
        try {
            runCommand("up", String.valueOf(profile.getId()), String.valueOf(routeId), String.valueOf(mtu));
        } finally {
            deleteQuietly(conf);
        }
    }

    public void syncConf(WireGuardProviderProfile profile) {
        Path conf = writeTransferConf(profile);
        try {
            runCommand("syncconf", String.valueOf(profile.getId()));
        } finally {
            deleteQuietly(conf);
        }
    }

    public void down() {
        runCommand("down");
    }

    public void delete() {
        runCommand("delete");
    }

    public Keypair deriveOrGenerateKeypair(String privateKeyOrNull) {
        Path file = createKeyTransferFile();
        try {
            if (privateKeyOrNull != null) {
                Files.writeString(file, privateKeyOrNull + "\n", StandardCharsets.US_ASCII);
                setOwnerOnly(file);
            }
            runCommand("genkey", file.toAbsolutePath().toString());
            List<String> lines = new ArrayList<>();
            for (String raw : Files.readAllLines(file, StandardCharsets.US_ASCII)) {
                String line = raw.trim();
                if (!line.isEmpty()) {
                    lines.add(line);
                }
            }
            if (lines.size() != 2
                    || !WireGuardProviderValidator.isValidWireGuardKey(lines.get(0))
                    || !WireGuardProviderValidator.isValidWireGuardKey(lines.get(1))) {
                throw new IllegalStateException("WireGuard provider helper returned an invalid keypair.");
            }
            return new Keypair(lines.get(0), lines.get(1));
        } catch (IOException e) {
            throw new IllegalStateException("Could not read WireGuard provider keypair transfer.", e);
        } finally {
            deleteQuietly(file);
        }
    }

    public WireGuardProviderRuntimeStatus getStatus() {
        try {
            LoggingProcess process = scriptRunner.startScript(command, "status-json");
            int exitCode;
            List<String> lines = new ArrayList<>();
            try {
                exitCode = process.waitFor();
                String line;
                while ((line = process.pollStdout()) != null) {
                    lines.add(line);
                }
            } catch (InterruptedException e) {
                if (process.isAlive()) {
                    try {
                        scriptRunner.stopScript(process);
                    } catch (IOException | InterruptedException cleanupException) {
                        e.addSuppressed(cleanupException);
                    }
                }
                throw e;
            }
            if (exitCode != 0) {
                throw new IllegalStateException("WireGuard provider command status-json failed with exit code "
                        + exitCode + ".");
            }
            Exception lastParse = null;
            for (String line : lines) {
                String candidate = line.trim();
                if (!candidate.startsWith("{") || !candidate.endsWith("}")) {
                    continue;
                }
                try {
                    WireGuardProviderRuntimeStatus status =
                            objectMapper.readValue(candidate, WireGuardProviderRuntimeStatus.class);
                    if (status.getIface() == null) {
                        status.setIface("wg1");
                    }
                    return status;
                } catch (IOException e) {
                    lastParse = e;
                }
            }
            if (lastParse != null) {
                throw new IllegalStateException("WireGuard provider status returned invalid JSON.", lastParse);
            }
            throw new IllegalStateException("WireGuard provider status returned no JSON status.");
        } catch (IOException e) {
            throw new IllegalStateException("Could not run WireGuard provider command status-json.", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while running WireGuard provider command status-json.", e);
        }
    }

    String renderTransferConf(WireGuardProviderProfile profile) {
        StringBuilder conf = new StringBuilder();
        conf.append("[Interface]\n");
        conf.append("PrivateKey = ").append(profile.getPrivateKey()).append('\n');
        List<String> ipv4Addresses = new ArrayList<>();
        for (String address : profile.getAddresses()) {
            if (address != null && address.indexOf(':') < 0) {
                ipv4Addresses.add(address);
            }
        }
        conf.append("Address = ").append(String.join(", ", ipv4Addresses)).append('\n');
        List<String> allowedIps = WireGuardProviderValidator.effectiveIpv4AllowedIps(profile);
        for (WireGuardProviderPeer peer : profile.getPeers()) {
            conf.append('\n');
            conf.append("[Peer]\n");
            conf.append("PublicKey = ").append(peer.getPublicKey()).append('\n');
            if (peer.getPresharedKey() != null && !peer.getPresharedKey().isEmpty()) {
                conf.append("PresharedKey = ").append(peer.getPresharedKey()).append('\n');
            }
            conf.append("Endpoint = ").append(WireGuardProviderValidator.formatEndpoint(peer)).append('\n');
            conf.append("AllowedIPs = ").append(String.join(", ", allowedIps)).append('\n');
            conf.append("PersistentKeepalive = ").append(peer.getPersistentKeepalive()).append('\n');
        }
        return conf.toString();
    }

    /**
     * Creates the owner-only transfer file with 0600 permissions before any
     * secret content is written, so the private/preshared keys never exist in
     * a group/world-readable window. Package-private for unit tests.
     */
    Path writeTransferConf(WireGuardProviderProfile profile) {
        try {
            Files.createDirectories(transferDirectory);
            Path file = transferDirectory.resolve(
                    TRANSFER_CONF_PREFIX + profile.getId() + TRANSFER_CONF_SUFFIX);
            Files.deleteIfExists(file);
            try {
                Files.createFile(file, PosixFilePermissions.asFileAttribute(
                        EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE)));
            } catch (UnsupportedOperationException e) {
                Files.createFile(file);
                setOwnerOnly(file);
            }
            Files.writeString(file, renderTransferConf(profile), StandardCharsets.UTF_8,
                    StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING);
            return file;
        } catch (IOException e) {
            throw new IllegalStateException("Could not write WireGuard provider transfer configuration.", e);
        }
    }

    private Path createKeyTransferFile() {
        try {
            Files.createDirectories(transferDirectory);
            Path file = Files.createTempFile(transferDirectory, TRANSFER_KEY_PREFIX, TRANSFER_KEY_SUFFIX);
            setOwnerOnly(file);
            return file;
        } catch (IOException e) {
            throw new IllegalStateException("Could not create WireGuard provider key transfer file.", e);
        }
    }

    private static void setOwnerOnly(Path file) {
        try {
            Files.setPosixFilePermissions(file,
                    EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE));
        } catch (UnsupportedOperationException | IOException ignored) {
            // Production is POSIX/Linux; helper enforces owner and mode as well.
        }
    }

    private void runCommand(String action, String... arguments) {
        try {
            int exitCode = scriptRunner.runScript(command, prepend(action, arguments));
            if (exitCode != 0) {
                throw new IllegalStateException("WireGuard provider command " + action
                        + " failed with exit code " + exitCode + ".");
            }
        } catch (IOException e) {
            throw new IllegalStateException("Could not run WireGuard provider command " + action + ".", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while running WireGuard provider command "
                    + action + ".", e);
        }
    }

    private static String[] prepend(String action, String... arguments) {
        String[] all = new String[arguments.length + 1];
        all[0] = action;
        System.arraycopy(arguments, 0, all, 1, arguments.length);
        return all;
    }

    private static void deleteQuietly(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException ignored) {
            // Best effort; helper also removes its transfer files.
        }
    }
}

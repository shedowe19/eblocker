package org.eblocker.server.http.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import org.eblocker.server.common.data.wireguard.WireGuardIpv6Addressing;
import org.eblocker.server.common.system.LoggingProcess;
import org.eblocker.server.common.system.ScriptRunner;
import org.eblocker.server.http.model.WireGuardStatus;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.PosixFilePermission;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.regex.Pattern;

@Singleton
public class WireGuardServerControlService {

    private static final Pattern WIREGUARD_KEY = Pattern.compile("^[A-Za-z0-9+/]{43}=$");

    private final ScriptRunner scriptRunner;
    private final ObjectMapper objectMapper;
    private final String wireGuardServerCommand;
    private final Path keyTransferDirectory;

    @Inject
    public WireGuardServerControlService(ScriptRunner scriptRunner,
                                         ObjectMapper objectMapper,
                                         @Named("wireguard.server.command") String wireGuardServerCommand,
                                         @Named("tmpDir") String tmpDir) {
        this(scriptRunner, objectMapper, wireGuardServerCommand, Paths.get(tmpDir));
    }

    public WireGuardServerControlService(ScriptRunner scriptRunner,
                                         ObjectMapper objectMapper,
                                         String wireGuardServerCommand) {
        this(scriptRunner, objectMapper, wireGuardServerCommand, Paths.get("/opt/eblocker-icap/tmp"));
    }

    WireGuardServerControlService(ScriptRunner scriptRunner,
                                  ObjectMapper objectMapper,
                                  String wireGuardServerCommand,
                                  Path keyTransferDirectory) {
        this.scriptRunner = scriptRunner;
        this.objectMapper = objectMapper;
        this.wireGuardServerCommand = wireGuardServerCommand;
        this.keyTransferDirectory = keyTransferDirectory.toAbsolutePath().normalize();
    }

    public void init() {
        init(false);
    }

    public void init(boolean dualStack) {
        runControlCommand("init", interfaceMode(dualStack));
    }

    public void start() {
        start(false);
    }

    public void start(boolean dualStack) {
        runControlCommand("start", interfaceMode(dualStack));
    }

    public void stop() {
        runControlCommand("stop");
    }

    public void restart() {
        restart(false);
    }

    public void restart(boolean dualStack) {
        runControlCommand("restart", interfaceMode(dualStack));
    }

    private static String interfaceMode(boolean dualStack) {
        return dualStack ? "dual" : "ipv4";
    }

    /**
     * Ensures the persisted per-install ULA /64 prefix exists (generating it
     * once in the root helper when missing) and returns its canonical form.
     */
    public String ensureUla() {
        ScriptOutput output = runOutputCommand("ensure-ula");
        if (output.exitCode != 0) {
            throw new IllegalStateException("WireGuard command ensure-ula failed with exit code "
                    + output.exitCode + ".");
        }
        String candidate = firstNonEmptyLine(output);
        if (candidate == null) {
            throw new IllegalStateException("WireGuard ULA prefix command returned no prefix.");
        }
        try {
            return WireGuardIpv6Addressing.canonicalUlaPrefix(candidate);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("WireGuard ULA prefix has invalid format.", e);
        }
    }

    /**
     * Read-only lookup of the persisted ULA prefix; returns null when no
     * prefix exists yet.
     */
    public String getUlaPrefix() {
        ScriptOutput output = runOutputCommand("ula");
        if (output.exitCode == 4) {
            return null;
        }
        if (output.exitCode == 8) {
            throw new IllegalArgumentException("WireGuard ULA prefix is invalid.");
        }
        if (output.exitCode != 0) {
            throw new IllegalStateException("WireGuard ULA prefix lookup failed (exit code "
                    + output.exitCode + ").");
        }
        String candidate = firstNonEmptyLine(output);
        if (candidate == null) {
            return null;
        }
        try {
            return WireGuardIpv6Addressing.canonicalUlaPrefix(candidate);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("WireGuard ULA prefix has invalid format.", e);
        }
    }

    private String firstNonEmptyLine(ScriptOutput output) {
        for (String line : output.lines) {
            String candidate = line.trim();
            if (!candidate.isEmpty()) {
                return candidate;
            }
        }
        return null;
    }

    public void clearPrivateKey() {
        runControlCommand("clear-private-key");
    }

    public WireGuardStatus getStatus() {
        ScriptOutput output = runOutputCommand("status-json");
        if (output.exitCode != 0) {
            throw new IllegalStateException("WireGuard status command failed with exit code "
                    + output.exitCode + ".");
        }
        Exception lastParseException = null;
        for (String line : output.lines) {
            String candidate = line.trim();
            if (!candidate.startsWith("{") || !candidate.endsWith("}")) {
                continue;
            }
            try {
                return objectMapper.readValue(candidate, WireGuardStatus.class);
            } catch (IOException e) {
                lastParseException = e;
            }
        }
        if (lastParseException != null) {
            throw new IllegalStateException("WireGuard status command returned invalid JSON.",
                    lastParseException);
        }
        throw new IllegalStateException("WireGuard status command returned no JSON status.");
    }

    public String getPublicKey() {
        ScriptOutput output = runOutputCommand("public-key");
        if (output.exitCode != 0) {
            throw new IllegalStateException("WireGuard public-key command failed with exit code "
                    + output.exitCode + ".");
        }
        for (String line : output.lines) {
            String candidate = line.trim();
            if (WIREGUARD_KEY.matcher(candidate).matches()) {
                return candidate;
            }
        }
        throw new IllegalStateException("WireGuard server public key is not available.");
    }

    /**
     * Seam for the #94 backup contract. The helper copies the key through an
     * owner-only transfer file; the value is never logged.
     */
    public String exportPrivateKeyForBackup() {
        Path keyFile = createSecureKeyTransferFile();
        try {
            runControlCommand("export-private-key", keyFile.toAbsolutePath().toString());
            String value = Files.readString(keyFile, StandardCharsets.US_ASCII).trim();
            if (value.isEmpty()) {
                return null;
            }
            if (!WIREGUARD_KEY.matcher(value).matches()) {
                throw new IllegalStateException("WireGuard server private key has invalid format.");
            }
            return value;
        } catch (IOException e) {
            throw new IllegalStateException("Could not read WireGuard server key backup transfer.", e);
        } finally {
            deleteKeyTransferFile(keyFile);
        }
    }

    /**
     * Restores the per-install ULA /64 prefix into the root helper state
     * ({@code /etc/wireguard/wg0.ip6}) for the #94 backup contract.
     */
    public void restoreUlaPrefixForBackup(String prefix) {
        String canonical;
        try {
            canonical = WireGuardIpv6Addressing.canonicalUlaPrefix(prefix);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("WireGuard ULA prefix has invalid format.", e);
        }
        runControlCommand("import-ula", canonical);
    }

    public void restorePrivateKeyForBackup(String privateKey) {
        if (privateKey == null) {
            runControlCommand("clear-private-key");
            return;
        }
        String normalized = privateKey.trim();
        if (!WIREGUARD_KEY.matcher(normalized).matches()) {
            throw new IllegalArgumentException("WireGuard server private key has invalid format.");
        }
        Path keyFile = createSecureKeyTransferFile();
        try {
            Files.writeString(keyFile, normalized + "\n", StandardCharsets.US_ASCII);
            runControlCommand("import-private-key", keyFile.toAbsolutePath().toString());
        } catch (IOException e) {
            throw new IllegalStateException("Could not prepare WireGuard server key restore transfer.", e);
        } finally {
            deleteKeyTransferFile(keyFile);
        }
    }

    private Path createSecureKeyTransferFile() {
        try {
            Path path = Files.createTempFile(keyTransferDirectory, "eblocker-wireguard-server-key-", ".key");
            try {
                Files.setPosixFilePermissions(path,
                        EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE));
            } catch (UnsupportedOperationException ignored) {
                // Production is POSIX/Linux.
            }
            return path;
        } catch (IOException e) {
            throw new IllegalStateException("Could not create WireGuard server key transfer file.", e);
        }
    }

    private void deleteKeyTransferFile(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
            // Best effort; helper also removes import files.
        }
    }

    private void runControlCommand(String action) {
        runControlCommandInternal(action);
    }

    private void runControlCommand(String action, String argument) {
        runControlCommandInternal(action, argument);
    }

    private void runControlCommandInternal(String action, String... arguments) {
        try {
            int exitCode = scriptRunner.runScript(wireGuardServerCommand, prepend(action, arguments));
            if (exitCode != 0) {
                throw new IllegalStateException("WireGuard command " + action
                        + " failed with exit code " + exitCode + ".");
            }
        } catch (IOException e) {
            throw new IllegalStateException("Could not run WireGuard command " + action + ".", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while running WireGuard command "
                    + action + ".", e);
        }
    }

    private String[] prepend(String action, String... arguments) {
        String[] all = new String[arguments.length + 1];
        all[0] = action;
        System.arraycopy(arguments, 0, all, 1, arguments.length);
        return all;
    }

    private ScriptOutput runOutputCommand(String action) {
        try {
            LoggingProcess process = scriptRunner.startScript(wireGuardServerCommand, action);
            try {
                int exitCode = process.waitFor();
                List<String> lines = new ArrayList<>();
                String line;
                while ((line = process.pollStdout()) != null) {
                    lines.add(line);
                }
                return new ScriptOutput(exitCode, lines);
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
        } catch (IOException e) {
            throw new IllegalStateException("Could not run WireGuard command " + action + ".", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while running WireGuard command "
                    + action + ".", e);
        }
    }

    private static class ScriptOutput {
        private final int exitCode;
        private final List<String> lines;

        private ScriptOutput(int exitCode, List<String> lines) {
            this.exitCode = exitCode;
            this.lines = lines;
        }
    }
}

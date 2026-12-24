/*
 * Copyright 2026 eBlocker Open Source UG (haftungsbeschraenkt)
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
package org.eblocker.server.common.system;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class QuicProxyPackagingTest {

    private static Path projectRoot() {
        Path current = Paths.get("").toAbsolutePath();
        for (Path path = current; path != null; path = path.getParent()) {
            if (Files.isRegularFile(path.resolve("eblocker-icapserver/pom.xml"))
                    && Files.isDirectory(path.resolve(".github/workflows"))) {
                return path;
            }
        }
        throw new IllegalStateException("Cannot locate project root from " + current);
    }

    private static String readProjectFile(String relativePath) throws IOException {
        return Files.readString(projectRoot().resolve(relativePath), StandardCharsets.UTF_8);
    }

    @Test
    public void serviceUnitIsHardenedAndMatchesContract() throws IOException {
        String unit = readProjectFile("eblocker-icapserver/src/main/package/systemd/eblocker-quic-proxy.service");

        assertTrue(unit.contains("\nType=simple\n"));
        assertTrue(unit.contains("\nUser=icapd\n"), "service must run as icapd");
        assertTrue(unit.contains("\nGroup=icapd\n"), "service must run as group icapd");
        assertTrue(unit.contains("\nRestart=on-failure\n"));
        assertTrue(unit.contains("\nAfter=network-online.target\n"),
                "service must start after network-online.target");
        assertTrue(unit.contains("\nAfter=icapserver.service\n"),
                "service must start after icapserver.service");
        assertTrue(unit.contains("\nWants=network-online.target\n"));
        assertTrue(unit.contains("\nConditionPathExists=/opt/eblocker-icap/keys/ssl/eblocker.cert\n"),
                "service must be skipped until the eBlocker CA certificate exists");
        assertTrue(unit.contains("\nConditionPathExists=/opt/eblocker-icap/keys/ssl/eblocker.key\n"),
                "service must be skipped until the eBlocker CA key exists");
        assertTrue(unit.contains("\nExecStart=/opt/eblocker-icap/bin/eblocker-quic-proxy -listen :3140 -icap 127.0.0.1:1344 -ca-cert /opt/eblocker-icap/keys/ssl/eblocker.cert -ca-key /opt/eblocker-icap/keys/ssl/eblocker.key\n"),
                "service must use the exact QUIC proxy command line");
        assertTrue(unit.contains("\nEnvironment=GOMEMLIMIT=128MiB\n"));
        assertTrue(unit.contains("\nMemoryHigh=192M\n"));
        assertTrue(unit.contains("\nMemoryMax=256M\n"));
        assertTrue(unit.contains("\nLimitNOFILE=4096\n"));
        assertTrue(unit.contains("\nNoNewPrivileges=true\n"));
        assertTrue(unit.contains("\nProtectSystem=strict\n"));
        assertTrue(unit.contains("\nProtectHome=true\n"));
        assertTrue(unit.contains("\nPrivateTmp=true\n"));
        assertTrue(unit.contains("\nPrivateDevices=true\n"));
        assertTrue(unit.contains("\nProtectKernelTunables=true\n"));
        assertTrue(unit.contains("\nProtectKernelModules=true\n"));
        assertTrue(unit.contains("\nProtectControlGroups=true\n"));
        assertTrue(unit.contains("\nRestrictAddressFamilies=AF_INET AF_INET6 AF_UNIX\n"));
        assertTrue(unit.contains("\nCapabilityBoundingSet=\n"), "capability bounding set must be empty");
        assertTrue(unit.contains("\nAmbientCapabilities=\n"), "ambient capabilities must be empty");
        assertTrue(unit.contains("\nUMask=0077\n"));
        assertFalse(unit.contains("User=root"), "service must not run as root");
        assertFalse(unit.contains("CapabilityBoundingSet=CAP_"), "service must not retain capabilities");
        assertFalse(unit.contains("AmbientCapabilities=CAP_"), "service must not gain capabilities");
    }

    @Test
    public void pathUnitStartsProxyWhenCaFilesExist() throws IOException {
        String pathUnit = readProjectFile("eblocker-icapserver/src/main/package/systemd/eblocker-quic-proxy.path");

        assertTrue(pathUnit.contains("\n[Path]\n"), "path unit must have a [Path] section");
        assertTrue(pathUnit.contains("\nPathChanged=/opt/eblocker-icap/keys/ssl/eblocker.cert\n"),
                "path unit must watch the eBlocker CA certificate");
        assertTrue(pathUnit.contains("\nPathChanged=/opt/eblocker-icap/keys/ssl/eblocker.key\n"),
                "path unit must watch the eBlocker CA key");
        assertTrue(pathUnit.contains("\nUnit=eblocker-quic-proxy.service\n"),
                "path unit must activate eblocker-quic-proxy.service");
        assertTrue(pathUnit.contains("\n[Install]\nWantedBy=multi-user.target\n"),
                "path unit must be enabled at boot");
    }

    @Test
    public void dispatcherSelectsStaticBinaryForBothArchitectures() throws IOException {
        Path dispatcherPath = projectRoot().resolve("eblocker-icapserver/src/main/package/bin/eblocker-quic-proxy");
        assertTrue(Files.isRegularFile(dispatcherPath), "dispatcher must exist");
        assertTrue(Files.isExecutable(dispatcherPath), "dispatcher must be executable");

        String dispatcher = Files.readString(dispatcherPath, StandardCharsets.UTF_8);
        assertTrue(dispatcher.startsWith("#!/bin/sh\n"));
        assertTrue(dispatcher.contains("x86_64|amd64)"));
        assertTrue(dispatcher.contains("exec /opt/eblocker-icap/bin/eblocker-quic-proxy-amd64 \"$@\""));
        assertTrue(dispatcher.contains("aarch64|arm64)"));
        assertTrue(dispatcher.contains("exec /opt/eblocker-icap/bin/eblocker-quic-proxy-arm64 \"$@\""));
        assertTrue(dispatcher.contains("eblocker-quic-proxy: unsupported architecture:"));
    }

    @Test
    public void pomBuildsAndPackagesQuicProxy() throws IOException {
        String pom = readProjectFile("eblocker-icapserver/pom.xml");

        assertTrue(pom.contains("<id>build-quic-proxy</id>"));
        assertTrue(pom.contains("<workingDirectory>${project.basedir}/../eblocker-quic-proxy</workingDirectory>"));
        assertTrue(pom.contains("<argument>OUT_DIR=${project.build.directory}/quic-proxy</argument>"));
        assertTrue(pom.contains("<id>copy-resources-quic-proxy</id>"));
        assertTrue(pom.contains("<directory>${project.build.directory}/quic-proxy</directory>"));
        assertTrue(pom.contains("<prefix>/opt/eblocker-icap/bin</prefix>"));
        assertTrue(pom.contains("<prefix>/lib/systemd/system</prefix>"));
    }

    @Test
    public void packageScriptsManageServiceOnInstallUpgradeAndRemoval() throws IOException {
        String postinst = readProjectFile("eblocker-icapserver/src/deb/control/postinst");
        int configureBlock = postinst.indexOf("if [ \"$1\" = configure ]; then");
        assertTrue(configureBlock >= 0, "postinst must have a configure block for install and upgrade");
        assertTrue(postinst.contains("systemctl enable eblocker-quic-proxy\n"),
                "package configure must enable the service for installs and upgrades");
        assertTrue(postinst.contains("systemctl restart eblocker-quic-proxy || true\n"),
                "package configure must restart the service to pick up the new binary");
        assertTrue(postinst.contains("systemctl enable eblocker-quic-proxy.path\n"),
                "package configure must enable the CA path unit for installs and upgrades");
        assertTrue(postinst.contains("systemctl restart eblocker-quic-proxy.path || true\n"),
                "package configure must activate the CA path watcher");
        assertTrue(postinst.indexOf("systemctl enable eblocker-quic-proxy\n") > configureBlock,
                "service enable must run on the configure/upgrade path");
        assertTrue(postinst.indexOf("systemctl restart eblocker-quic-proxy || true\n") > configureBlock,
                "service restart must run on the configure/upgrade path");
        assertTrue(postinst.indexOf("systemctl enable eblocker-quic-proxy.path\n") > configureBlock,
                "path unit enable must run on the configure/upgrade path");
        assertTrue(postinst.indexOf("systemctl restart eblocker-quic-proxy.path || true\n") > configureBlock,
                "path unit restart must run on the configure/upgrade path");
        assertTrue(postinst.indexOf("systemctl enable icapserver\n")
                        < postinst.indexOf("systemctl enable eblocker-quic-proxy\n"),
                "icapserver must be enabled before the QUIC proxy");
        assertTrue(postinst.indexOf("systemctl restart eblocker-tls-forwarder || true\n")
                        < postinst.indexOf("systemctl enable eblocker-quic-proxy\n"),
                "TLS forwarder must be enabled/restarted before the QUIC proxy");

        String prerm = readProjectFile("eblocker-icapserver/src/deb/control/prerm");
        assertTrue(prerm.contains("systemctl stop eblocker-quic-proxy || true\n"),
                "package removal must stop the service");
        assertTrue(prerm.contains("systemctl stop eblocker-quic-proxy.path || true\n"),
                "package removal must stop the CA path watcher");
        assertTrue(prerm.indexOf("systemctl stop eblocker-quic-proxy.path || true\n")
                        < prerm.indexOf("systemctl stop eblocker-quic-proxy || true\n"),
                "path watcher must be stopped before the QUIC proxy service");
        assertTrue(prerm.indexOf("systemctl stop eblocker-quic-proxy || true\n")
                        < prerm.indexOf("systemctl stop icapserver || true\n"),
                "dependent QUIC proxy must be stopped before icapserver");

        String postrm = readProjectFile("eblocker-icapserver/src/deb/control/postrm");
        assertTrue(postrm.contains("systemctl disable eblocker-quic-proxy || true\n"),
                "package removal must disable the service");
        assertTrue(postrm.contains("systemctl disable eblocker-quic-proxy.path || true\n"),
                "package removal must disable the CA path watcher");
    }

    @Test
    public void buildScriptsAndWorkflowsCoverQuicProxy() throws IOException {
        String buildScript = readProjectFile("workflows/eblocker/build-eblocker-packages.sh");
        assertTrue(buildScript.contains("eblocker-quic-proxy/Makefile"));
        assertTrue(buildScript.contains("make -C \"$EBLOCKER_DIR/eblocker-quic-proxy\" test"));
        assertTrue(buildScript.contains("eblocker-quic-proxy"), "Go prerequisite text must mention QUIC proxy");

        String verify = readProjectFile(".github/workflows/verify.yml");
        assertTrue(verify.contains("eblocker-quic-proxy/go.sum"));
        assertTrue(verify.contains("eblocker-quic-proxy/go.mod"));
        assertTrue(verify.contains("working-directory: eblocker-quic-proxy"));
        assertTrue(verify.contains("go-eblocker-quic-proxy.log"));
        assertTrue(verify.contains("go-eblocker-quic-proxy.exit"));

        String release = readProjectFile(".github/workflows/release.yml");
        assertTrue(release.contains("eblocker-quic-proxy/go.sum"));
        assertTrue(release.contains("eblocker-quic-proxy/go.mod"));

        List<String> packagedPaths = List.of(
                "opt/eblocker-icap/bin/eblocker-quic-proxy",
                "opt/eblocker-icap/bin/eblocker-quic-proxy-amd64",
                "opt/eblocker-icap/bin/eblocker-quic-proxy-arm64",
                "lib/systemd/system/eblocker-quic-proxy.service",
                "lib/systemd/system/eblocker-quic-proxy.path");
        for (String packagedPath : packagedPaths) {
            assertTrue(verify.contains(packagedPath), "verify workflow must check " + packagedPath);
            assertTrue(release.contains(packagedPath), "release workflow must check " + packagedPath);
        }

        String summary = readProjectFile("workflows/ci/summarize-test-reports.py");
        assertTrue(summary.contains("\"go-eblocker-quic-proxy\": \"Go eblocker-quic-proxy\""));
    }

    @Test
    public void configurationDefinesQuicProxyPort() throws IOException {
        String properties = readProjectFile("eblocker-icapserver/src/main/resources/configuration.properties");
        assertTrue(properties.contains("\nquic.proxy.port = 3140\n"));
    }
}

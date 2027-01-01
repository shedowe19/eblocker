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
package org.eblocker.server.common.squid;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.common.base.Splitter;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import org.eblocker.crypto.CryptoException;
import org.eblocker.crypto.pki.PKI;
import org.eblocker.server.common.Environment;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.HttpsShieldDownloadProtectionMode;
import org.eblocker.server.common.data.openvpn.OpenVpnClientState;
import org.eblocker.server.common.data.systemstatus.SubSystem;
import org.eblocker.server.common.data.wireguard.WireGuardProviderRuntimeState;
import org.eblocker.server.common.developer.DeveloperDebugSettings;
import org.eblocker.server.common.network.Ip6PrefixMonitor;
import org.eblocker.server.common.network.NetworkInterfaceWrapper;
import org.eblocker.server.common.network.NetworkServices;
import org.eblocker.server.common.service.FeatureService;
import org.eblocker.server.common.service.FeatureServiceSubscriber;
import org.eblocker.server.common.squid.acl.ConfigurableDeviceFilterAcl;
import org.eblocker.server.common.squid.acl.ConfigurableDeviceFilterAclFactory;
import org.eblocker.server.common.squid.acl.SquidAcl;
import org.eblocker.server.common.ssl.EblockerCa;
import org.eblocker.server.common.ssl.SslService;
import org.eblocker.server.common.startup.SubSystemInit;
import org.eblocker.server.common.startup.SubSystemService;
import org.eblocker.server.common.system.ScriptRunner;
import org.eblocker.server.http.security.JsonWebTokenHandler;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.service.DeviceService.DeviceChangeListener;
import org.eblocker.server.http.service.OpenVpnServerService;
import org.eblocker.server.icap.resources.EblockerResource;
import org.eblocker.server.icap.resources.ResourceHandler;
import org.eblocker.server.icap.resources.SimpleResource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.annotation.Nonnull;
import java.io.BufferedWriter;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * This class is able to rewrite ACL files which are used in the squid config file; In addition it is able to tell squid, that the configuration changed and
 * a reload is neccessary.
 */
@Singleton
@SubSystemService(value = SubSystem.HTTPS_SERVER, initPriority = 150)
public class SquidConfigController {
    private static final Logger log = LoggerFactory.getLogger(SquidConfigController.class);

    private final String squidConfigFilePath; //local squid config output file -> copy this in squid_reconfigure to real squid config path
    private final String squidClearCertCacheScript;

    private final ScriptRunner scriptRunner;
    private final SquidReloadingService reloadingService;
    private final DataSource dataSource;
    private final NetworkInterfaceWrapper networkInterface;
    private final SslService sslService;
    private final JsonWebTokenHandler tokenHandler;
    private final ConfigurableDeviceFilterAclFactory squidAclFactory;
    private final Ip6PrefixMonitor prefixMonitor;
    private final FeatureService featureService;

    private final SimpleResource mimeTypesAcl;//list of MIME types to send to this Icapserver (Squid has to forward/hand files of these MIMEtypes to the ICAP server...)
    private final SimpleResource squidConfigTemplateFile; //template part of squid config
    private final SimpleResource squidConfigStaticFile; //static part of squid config
    private final SimpleResource squidConfigSslExclusiveFile; // options only set in case ssl is enabled
    private final SimpleResource squidConfigNoSslExclusiveFile; // options only set in case ssl is disabled

    private final SquidAcl disabledClientsAcl;
    private final ConfigurableDeviceFilterAcl filteredClientsAcl; // devices with domain filtering enabled
    private final SquidAcl mobileClientsAcl;
    private final SquidAcl mobileClientsPrivateNetworkAccessAcl;
    private final SquidAcl sslClientsAcl;
    private final SquidAcl torClientsAcl;
    private final Map<Integer, ConfigurableDeviceFilterAcl> vpnAcls = new HashMap<>();
    private final Map<Integer, ConfigurableDeviceFilterAcl> providerAcls = new HashMap<>();
    private final String vpnAclDirectoryPath;
    private String installedProviderAclDirectoryPath = "/etc/squid";
    private final String sslKeyFilePath;
    private final String sslCertFilePath;
    private final String squidWorkers;
    private final OpenVpnServerService openVpnServerService;
    private final String controlBarHostName;
    private final String controlBarHostFallbackIp;
    private final String cacheLog;
    private final Environment environment;
    private final DeveloperDebugSettings developerDebugSettings;

    private final List<String> defaultMimeTypes = List.of("text/html", "text/xhtml");
    private final List<String> javascriptMimeTypes = List.of("text/javascript", "application/javascript", "application/x-javascript", "text/ecmascript", "application/ecmascript");
    // Download and document-container types the HTTPS Shield download protection must see. Keep in
    // sync with HttpsShieldDownloadProtectionResponseProcessor (archive/document/dangerous types).
    private final List<String> downloadProtectionMimeTypes = List.of(
            "text/plain",
            "application/octet-stream",
            "binary/octet-stream",
            "application/x-download",
            "application/force-download",
            "application/download",
            "application/pdf",
            "application/zip", "application/x-zip-compressed", "application/zip-compressed",
            "application/x-rar-compressed", "application/x-rar", "application/vnd.rar",
            "application/x-7z-compressed",
            "application/gzip", "application/x-gzip", "application/x-tar",
            "application/x-bzip2", "application/x-bzip", "application/x-xz",
            "application/epub+zip",
            "application/msword", "application/vnd.ms-excel", "application/vnd.ms-powerpoint",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.template",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.template",
            "application/vnd.openxmlformats-officedocument.presentationml.presentation",
            "application/vnd.openxmlformats-officedocument.presentationml.template",
            "application/vnd.ms-word.document.macroEnabled.12",
            "application/vnd.ms-excel.sheet.macroEnabled.12",
            "application/vnd.ms-powerpoint.presentation.macroEnabled.12",
            "application/vnd.oasis.opendocument.text",
            "application/vnd.oasis.opendocument.spreadsheet",
            "application/vnd.oasis.opendocument.presentation",
            "application/vnd.oasis.opendocument.graphics",
            "application/vnd.oasis.opendocument.formula",
            "application/vnd.oasis.opendocument.database",
            "application/x-msdownload", "application/x-msdos-program", "application/x-dosexec",
            "application/x-executable", "application/x-msi", "application/x-msi-package",
            "application/x-ms-installer", "application/x-installer",
            "application/java-archive", "application/vnd.android.package-archive",
            "application/x-sh", "application/x-shellscript", "application/x-powershell",
            "application/hta", "application/x-hta", "application/x-vbs",
            "application/x-ms-shortcut", "application/vnd.microsoft.portable-executable");
    private boolean enableJavascriptFiltering = false;
    private boolean enableDownloadProtectionMimeTypes = false;
    private volatile boolean squidConfigReady = false;


    @Inject
    public SquidConfigController(@Named("squid.acl.ssl.clients") SquidAcl sslClientsAcl,
                                 @Named("squid.acl.tor.clients") SquidAcl torClientsAcl,
                                 @Named("squid.acl.disabled.clients") SquidAcl disabledClientsAcl,
                                 @Named("squid.acl.filtered.clients") ConfigurableDeviceFilterAcl filteredClientsAcl,
                                 @Named("squid.acl.mobile.clients") SquidAcl mobileClientsAcl,
                                 @Named("squid.acl.mobile.clients.private.network.access") SquidAcl mobileClientsPrivateNetworkAccessAcl,
                                 @Named("squid.vpn.acl.directory.path") String vpnAclDirectoryPath,
                                 @Named("squid.mime.types.acl.file.path") String mimeAclFilePath,
                                 @Named("squid.xForward.domains.acl.file.path") String xForwardDomainsAclFilePath,
                                 @Named("squid.xForward.ips.acl.file.path") String xForwardIpsAclFilePath,
                                 @Named("squid.xForward.ips") String xForwardIps,
                                 @Named("squid.clear.cert.cache.command") String squidClearCertCacheScript,
                                 @Named("squid.config.template.file.path") String confTemplateFilePath,
                                 @Named("squid.config.static.file.path") String confStaticFilePath,
                                 @Named("squid.config.ssl.exclusive.file.path") String squidConfigSslExclusiveFile,
                                 @Named("squid.config.noSsl.exclusive.file.path") String squidConfigNoSslExclusiveFile,
                                 @Named("squid.config.file.path") String confFilePath,
                                 @Named("squid.cache.log") String cacheLog,
                                 @Named("squid.ssl.ca.key") String sslKeyFilePath,
                                 @Named("squid.ssl.ca.cert") String sslCertFilePath,
                                 @Named("squid.workers") String squidWorkers,
                                 @Named("network.control.bar.host.name") String controlBarHostName,
                                 @Named("network.control.bar.host.fallback.ip") String controlBarHostFallbackIp,
                                 @Named("dns.server.default.local.names") String dnsLocalNames,
                                 ScriptRunner scriptRunner,
                                 SquidReloadingService reloadingService,
                                 DataSource dataSource,
                                 SslService sslService,
                                 NetworkInterfaceWrapper networkInterface,
                                 JsonWebTokenHandler tokenHandler,
                                 NetworkServices networkServices,
                                 DeviceService deviceService,
                                 ConfigurableDeviceFilterAclFactory squidAclFactory,
                                 OpenVpnServerService openVpnServerService,
                                 Environment environment,
                                 Ip6PrefixMonitor prefixMonitor,
                                 FeatureServiceSubscriber featureServiceSubscriber,
                                 DeveloperDebugSettings developerDebugSettings) {

        this.squidClearCertCacheScript = squidClearCertCacheScript;
        this.squidConfigFilePath = confFilePath;
        this.cacheLog = cacheLog;

        this.scriptRunner = scriptRunner;
        this.reloadingService = reloadingService;
        this.dataSource = dataSource;
        this.networkInterface = networkInterface;
        this.sslService = sslService;
        this.tokenHandler = tokenHandler;
        this.squidAclFactory = squidAclFactory;

        this.squidConfigStaticFile = new SimpleResource(confStaticFilePath);
        this.squidConfigTemplateFile = new SimpleResource(confTemplateFilePath);
        this.squidConfigSslExclusiveFile = new SimpleResource(squidConfigSslExclusiveFile);
        this.squidConfigNoSslExclusiveFile = new SimpleResource(squidConfigNoSslExclusiveFile);
        this.mimeTypesAcl = new SimpleResource(mimeAclFilePath);

        this.vpnAclDirectoryPath = vpnAclDirectoryPath;

        this.sslKeyFilePath = sslKeyFilePath;
        this.sslCertFilePath = sslCertFilePath;
        this.squidWorkers = squidWorkers;
        this.openVpnServerService = openVpnServerService;
        this.controlBarHostName = controlBarHostName;
        this.controlBarHostFallbackIp = controlBarHostFallbackIp;

        this.disabledClientsAcl = disabledClientsAcl;
        this.filteredClientsAcl = filteredClientsAcl;
        this.mobileClientsAcl = mobileClientsAcl;
        this.mobileClientsPrivateNetworkAccessAcl = mobileClientsPrivateNetworkAccessAcl;
        this.sslClientsAcl = sslClientsAcl;
        this.torClientsAcl = torClientsAcl;

        this.environment = environment;

        this.prefixMonitor = prefixMonitor;
        this.featureService = featureServiceSubscriber;
        this.developerDebugSettings = developerDebugSettings;

        if (!ResourceHandler.exists(squidConfigStaticFile)) {
            log.error("Squid static config filepart does not exist at {}", confStaticFilePath);
        }

        if (!ResourceHandler.exists(squidConfigTemplateFile)) {
            log.error("Squid template config filepart does not exist at {}", confTemplateFilePath);
        }

        if (!squidMimeACLFileExists()) {
            log.info("Squid mime types acl file does not exist at {}. Creating it.", mimeAclFilePath);
            ResourceHandler.create(this.mimeTypesAcl);
        }

        initMimeTypesACL();
        featureServiceSubscriber.addListener(this::updateMimeTypes);

        initXForwardDomainsAcl(dnsLocalNames, xForwardDomainsAclFilePath);
        initXForwardIpsAcl(xForwardIps, xForwardIpsAclFilePath);

        // register callback to trigger reload on name server changes. Do not reload
        // before the first squid config has been written (for example during the
        // first boot after a factory reset, network events may arrive before the
        // HTTPS/SSL subsystem initialized and wrote squid-eblocker.conf).
        networkServices.addListener(l -> {
            if (squidConfigReady) {
                reloadingService.tellSquidToReloadConfig();
            }
        });

        // register callback to trigger on device changes
        deviceService.addListener(new DeviceChangeListener() {
            @Override
            public void onChange(Device device) {
                updateAcls();
            }

            @Override
            public void onDelete(Device device) {
                // Nothing to do here
            }

            @Override
            public void onReset(Device device) {
                // Nothing to do here
            }
        });

        // initial config will be written after ssl has been initialized
        // register callback for ssl ca changes
        sslService.addListener(new SslService.BaseStateListener() {
            @Override
            public void onInit(boolean sslEnabled) {
                writeKeys();
                clearCertificateCache();
                updateSquidConfig();
                updateAcls();
            }

            @Override
            public void onCaChange() {
                writeKeys();
                clearCertificateCache();
                reloadingService.tellSquidToReloadConfig();
            }

            @Override
            public void onEnable() {
                updateSquidConfig();
            }

            @Override
            public void onDisable() {
                updateSquidConfig();
            }
        });
    }

    @SubSystemInit
    public void init() {
        // this requires the SslService to have been initialized:
        if (!squidConfigReady) {
            updateSquidConfig();
        }
        prefixMonitor.addPrefixChangeListener(this::updateSquidConfig);
    }

    /**
     * Check if the mime type acl file for the squid config exists
     *
     * @return
     */
    private boolean squidMimeACLFileExists() {
        return ResourceHandler.exists(mimeTypesAcl);
    }

    /**
     * Rewrite the list of MAC addresses for filtered devices. These devices
     * will be included in domain filtering.
     */
    public void updateDomainFilteredDevices(Set<Device> domainFilteredDevices) {
        updateAcl(filteredClientsAcl, domainFilteredDevices);
    }

    public void updateVpnDevicesAcl(int id, Set<Device> devices) {
        synchronized (vpnAcls) {
            ConfigurableDeviceFilterAcl acl = vpnAcls.get(id);
            if (acl == null) {
                acl = squidAclFactory.create(vpnAclDirectoryPath + "/vpn-" + id + ".acl");
                vpnAcls.put(id, acl);
            }
            updateAcl(acl, devices);
        }
    }

    /**
     * Writes/updates the Squid ACL file for devices assigned to a WireGuard
     * provider profile (used together with {@code tcp_outgoing_mark} so
     * HTTP(S) traffic of selected devices egresses via wg1).
     */
    public void updateWireGuardProviderDevicesAcl(int profileId, Set<Device> devices) {
        synchronized (providerAcls) {
            ConfigurableDeviceFilterAcl acl = providerAcls.get(profileId);
            if (acl == null) {
                acl = squidAclFactory.create(providerAclPath(profileId));
                providerAcls.put(profileId, acl);
            }
            updateAcl(acl, devices);
        }
    }

    public void clearWireGuardProviderDevicesAcl(int profileId) {
        synchronized (providerAcls) {
            providerAcls.remove(profileId);
        }
        try {
            Files.deleteIfExists(Paths.get(providerAclPath(profileId)));
        } catch (IOException e) {
            log.warn("Could not remove WireGuard provider ACL file for profile {}: {}",
                    profileId, e.getClass().getSimpleName());
        }
        try {
            Files.deleteIfExists(installedProviderAclPath(profileId));
        } catch (AccessDeniedException e) {
            // Installed copies are created by the root squid_reconfigure
            // helper; it prunes stale provider ACLs on the next reload.
            log.debug("Installed WireGuard provider ACL file for profile {} is root-owned; "
                    + "squid_reconfigure will prune it", profileId);
        } catch (IOException e) {
            log.warn("Could not remove installed WireGuard provider ACL file for profile {}: {}",
                    profileId, e.getClass().getSimpleName());
        }
    }

    // Package-private test seam; production uses the /etc/squid directory
    // referenced by the generated squid.conf ACL line.
    void setInstalledProviderAclDirectoryPath(String path) {
        this.installedProviderAclDirectoryPath = path;
    }

    /**
     * Removes provider ACL files whose profile no longer exists and returns
     * whether anything was removed (caller regenerates/reloads Squid config).
     */
    public boolean removeOrphanWireGuardProviderAcls(Set<Integer> validProfileIds) {
        boolean removed = false;
        synchronized (providerAcls) {
            providerAcls.keySet().removeIf(id -> !validProfileIds.contains(id));
        }
        removed |= removeOrphanProviderAclFiles(Paths.get(vpnAclDirectoryPath), validProfileIds);
        removed |= removeOrphanProviderAclFiles(Paths.get(installedProviderAclDirectoryPath), validProfileIds);
        return removed;
    }

    private boolean removeOrphanProviderAclFiles(Path directory, Set<Integer> validProfileIds) {
        if (!Files.isDirectory(directory)) {
            return false;
        }
        boolean removed = false;
        try (var stream = Files.list(directory)) {
            List<Path> files = stream.collect(Collectors.toList());
            for (Path file : files) {
                String name = file.getFileName().toString();
                if (!name.startsWith("wireguard-provider-") || !name.endsWith(".acl")) {
                    continue;
                }
                String middle = name.substring("wireguard-provider-".length(), name.length() - ".acl".length());
                try {
                    int id = Integer.parseInt(middle);
                    if (!validProfileIds.contains(id)) {
                        try {
                            Files.deleteIfExists(file);
                        } catch (AccessDeniedException e) {
                            // Root-owned /etc/squid copy; reload prunes it.
                            log.debug("Could not delete root-owned provider ACL {}; "
                                    + "squid_reconfigure will prune it", name);
                        }
                        removed = true;
                    }
                } catch (NumberFormatException ignored) {
                    // Not a provider ACL file we manage.
                } catch (IOException e) {
                    log.warn("Could not remove orphan WireGuard provider ACL {}: {}",
                            name, e.getClass().getSimpleName());
                }
            }
        } catch (IOException e) {
            log.warn("Could not scan WireGuard provider ACL directory: {}", e.getClass().getSimpleName());
        }
        return removed;
    }

    private String providerAclPath(int profileId) {
        return vpnAclDirectoryPath + "/wireguard-provider-" + profileId + ".acl";
    }

    private Path installedProviderAclPath(int profileId) {
        return Paths.get(installedProviderAclDirectoryPath, "wireguard-provider-" + profileId + ".acl");
    }

    private synchronized void updateAcl(ConfigurableDeviceFilterAcl acl, Set<Device> devices) {
        acl.setDevices(devices);
        if (acl.update()) {
            reloadingService.tellSquidToReloadConfig();
        }
    }

    /**
     * Prepare the MimeTypes that Squid should send to the Icapserver
     */
    private void initMimeTypesACL() {
        enableJavascriptFiltering = featureService.getWebRTCBlockingState();
        enableDownloadProtectionMimeTypes = isDownloadProtectionEnabled();
        writeMimeTypesAcl();
    }

    private boolean isDownloadProtectionEnabled() {
        HttpsShieldDownloadProtectionMode mode = featureService.getHttpsShieldDownloadProtectionMode();
        return mode != null && mode != HttpsShieldDownloadProtectionMode.OFF;
    }

    @Nonnull
    private List<String> getFilteredMimeTypes() {
        List<String> filteredMimeTypes = new ArrayList<>(8);

        // always add the default Mime types to send to the ICAP server (text/html and text/xhtml)
        filteredMimeTypes.addAll(defaultMimeTypes);

        // if WebRTC is enabled we have to also send JavaScripts to the ICAP server
        if (enableJavascriptFiltering) {
            filteredMimeTypes.addAll(javascriptMimeTypes);
        }

        // when HTTPS Shield download protection is active, downloads and document containers
        // must reach the ICAP server as well (not only HTML responses)
        if (enableDownloadProtectionMimeTypes) {
            filteredMimeTypes.addAll(downloadProtectionMimeTypes);
        }
        return filteredMimeTypes;
    }

    /**
     * Write a set of Mime type strings to the squid acl file
     */
    private synchronized void writeMimeTypesAcl() {
        ResourceHandler.replaceContent(mimeTypesAcl, getFilteredMimeTypes());
    }

    /**
     * Enable/disable providing of JavaScript files to the ICAP server through Squid
     */
    public void updateMimeTypes() {
        boolean javascriptEnabled = featureService.getWebRTCBlockingState();
        boolean downloadProtectionEnabled = isDownloadProtectionEnabled();
        if (enableJavascriptFiltering != javascriptEnabled
                || enableDownloadProtectionMimeTypes != downloadProtectionEnabled) {
            enableJavascriptFiltering = javascriptEnabled;
            enableDownloadProtectionMimeTypes = downloadProtectionEnabled;
            writeMimeTypesAcl();
            updateSquidConfig();
        }
    }

    // X-Forward Acls ------------------------------------------------------
    private void initXForwardDomainsAcl(String dnsLocalNames, String domainsAclFilePath) {
        List<String> localNames = Splitter.on(',').trimResults().omitEmptyStrings().splitToList(dnsLocalNames);

        List<String> domains = new ArrayList<>();
        domains.add(controlBarHostName);
        domains.addAll(localNames);

        EblockerResource domainsAcl = new SimpleResource(domainsAclFilePath);
        ResourceHandler.replaceContent(domainsAcl, domains);
    }

    private void initXForwardIpsAcl(String xForwardIps, String ipsAclFilePath) {
        List<String> configuredIps = Splitter.on(',').trimResults().omitEmptyStrings().splitToList(xForwardIps);

        List<String> ips = new ArrayList<>();
        ips.add(controlBarHostFallbackIp);
        ips.addAll(configuredIps);

        EblockerResource domainsAcl = new SimpleResource(ipsAclFilePath);
        ResourceHandler.replaceContent(domainsAcl, ips);
    }

    /**
     * This function will reconstruct the squid.conf and reload the squid.
     */
    public void updateSquidConfig() {
        boolean sslEnabled;
        try {
            sslEnabled = sslService.isSslEnabled();
        } catch (IllegalStateException e) {
            // Developer Mode teardown can run before the SSL subsystem is initialized.
            sslEnabled = dataSource.getSSLEnabledState();
        }
        String squidConfigContent = constructSquidConfigString(sslEnabled, dataSource.getAll(OpenVpnClientState.class));
        if (writeSquidConfig(squidConfigContent)) {
            reloadingService.tellSquidToReloadConfig();
        }
    }

    /**
     * Pure writing of content string to local squid config file in /opt/eblocker....
     * Note: New config will only be applied when tellSquidToReconfigure() is called after this method.
     *
     * @param content the content for the squid.conf file
     */
    private synchronized boolean writeSquidConfig(String content) {
        if (content == null)
            return false;

        //overwrite local squid config file with finished merged file
        try (BufferedWriter writer = new BufferedWriter(new FileWriter(squidConfigFilePath))) {
            writer.write(content);
        } catch (IOException e) {
            log.error("Overriding the Squid config file {} did not work", squidConfigFilePath, e);
            return false;
        }

        squidConfigReady = true;
        return true;
    }

    /**
     * Construct the squid main config content string by concatenating the static config part, the dynamic part and the ssl config part
     * Take the template part of the squid config and expand it depending on whether SSL support is enabled or not,
     * and concat it to the static part of the config and then write it.
     * It will be copied when running the squid reconfigure script
     *
     * @param sslReady whether squid should do SSL bumping or not (should only be true, if the root CA and private key exist already !!! -> otherwise Squid will fail and terminate!!!)
     * @return
     */
    private String constructSquidConfigString(boolean sslReady, Collection<OpenVpnClientState> vpnClients) {
        //template exists?
        if (!ResourceHandler.exists(squidConfigTemplateFile)) {
            log.error("Squid config template file can not be found here {}", squidConfigTemplateFile.getPath());
            return null;
        }
        if (!ResourceHandler.exists(squidConfigStaticFile)) {
            log.error("Squid config static file part can not be found here {}", squidConfigStaticFile.getPath());
            return null;
        }

        log.info("Building squid config content...");

        StringBuilder configContent = new StringBuilder();

        String sslConfPart = ResourceHandler.load(squidConfigTemplateFile);
        String sslExclusivePart = ResourceHandler.load(squidConfigSslExclusiveFile);
        String nonSslExclusivePart = ResourceHandler.load(squidConfigNoSslExclusiveFile);
        String confStatic = ResourceHandler.load(squidConfigStaticFile);
        String confDynamic = createDynamicOptions(vpnClients);

        configContent.append(confStatic);
        configContent.append(confDynamic);

        if (sslReady) { //just if SSL is enabled and the certificates are created already
            log.info("Adding SSL Support in squid config...");
            configContent.append(sslConfPart);
            if (!environment.isServer()) {
                configContent.append(sslExclusivePart);
            }
        } else {
            configContent.append(nonSslExclusivePart);
        }

        return configContent.toString();
    }

    private String createDynamicOptions(Collection<OpenVpnClientState> vpnClients) {
        StringBuilder sb = new StringBuilder();

        sb.append(createLogOptions());
        sb.append(createErrHtmlOption());
        sb.append(createWorkersOption());
        sb.append(createIp6Options());
        sb.append(createVpnOptions(vpnClients));
        sb.append(createWireGuardProviderOptions());
        sb.append(createDownloadProtectionOptions());

        return sb.toString();
    }

    private String createDownloadProtectionOptions() {
        if (!enableDownloadProtectionMimeTypes) {
            return "";
        }
        // Only active while download protection is enabled. The ACL itself is
        // defined in squid.static, so OFF mode keeps the historical RESPMOD gate.
        return "adaptation_access eblocker_respmod allow download_response\n";
    }

    private String createLogOptions() {
        boolean sslRecordErrors = dataSource.getSslRecordErrors();
        boolean developerDebug = developerDebugSettings != null
                && developerDebugSettings.isEnabled(DeveloperDebugSettings.SQUID);
        String options = "ALL,0";
        String file = "/dev/null";

        if (developerDebug) {
            file = cacheLog;
            // Keep the SSL record error section when both switches are active.
            options = sslRecordErrors ? "ALL,1 22,3 83,1" : "ALL,1 22,3";
        } else if (sslRecordErrors) {
            options = "83,1";
            file = cacheLog;
        }

        StringBuilder sb = new StringBuilder();
        sb.append(String.format("cache_log %s\n", file));
        sb.append(String.format("debug_options %s\n", options));
        return sb.toString();
    }

    private String createVpnOptions(Collection<OpenVpnClientState> vpnClients) {
        if (vpnClients != null && !vpnClients.isEmpty()) {

            StringBuilder squidConfigContent = new StringBuilder();
            //now start adding VPN link local address substitution part
            squidConfigContent.append("\n");
            squidConfigContent.append("#------------------------------------------------------------------------------\n");
            squidConfigContent.append("# VPN clients support\n");
            squidConfigContent.append("#------------------------------------------------------------------------------\n");

            for (OpenVpnClientState client : vpnClients) {
                if (client.getState() == OpenVpnClientState.State.ACTIVE) {
                    String line1 = String.format("acl outbound_vpn_%d src \"/etc/squid/vpn-%d.acl\"", client.getId(), client.getId());
                    String line2 = String.format("tcp_outgoing_mark 0x%x outbound_vpn_%d !disabledClients", client.getRoute(), client.getId());

                    squidConfigContent.append("# VPN client " + client.getId() + "\n");
                    squidConfigContent.append(line1);
                    squidConfigContent.append("\n");
                    squidConfigContent.append(line2);
                    squidConfigContent.append("\n");
                }
            }
            squidConfigContent.append("\n");
            return squidConfigContent.toString();
        }

        return "";
    }

    private String createWireGuardProviderOptions() {
        WireGuardProviderRuntimeState runtime = dataSource == null
                ? null : dataSource.get(WireGuardProviderRuntimeState.class);
        if (runtime == null || !runtime.isMarksActive() || runtime.getActiveProfileId() == null
                || runtime.getRoute() == null || runtime.getRoute() < 1 || runtime.getRoute() > 254) {
            return "";
        }
        int id = runtime.getActiveProfileId();
        StringBuilder sb = new StringBuilder();
        sb.append("\n");
        sb.append("#------------------------------------------------------------------------------\n");
        sb.append("# WireGuard provider support\n");
        sb.append("#------------------------------------------------------------------------------\n");
        sb.append("# WireGuard provider ").append(id).append("\n");
        sb.append(String.format("acl outbound_wgprovider_%d src \"%s/wireguard-provider-%d.acl\"",
                id, installedProviderAclDirectoryPath, id)).append("\n");
        sb.append(String.format("tcp_outgoing_mark 0x%x outbound_wgprovider_%d !disabledClients",
                runtime.getRoute(), id)).append("\n");
        sb.append("\n");
        return sb.toString();
    }

    // This puts the current IP address into the configuration directive "err_html_text".
    // In Squid's error templates, we can then use the placeholder %L to get the IP address.
    private String createErrHtmlOption() {
        try {
            Map<String, Object> dynamicConfig = new LinkedHashMap<>(); // must ensure order to get exact match in unit test :(
            if (openVpnServerService.isOpenVpnServerEnabled()) {
                dynamicConfig.put("ip", controlBarHostName);
            } else if (networkInterface.getFirstIPv4Address() != null) {
                dynamicConfig.put("ip", networkInterface.getFirstIPv4Address().toString());
            }
            dynamicConfig.put("token", tokenHandler.generateSquidToken().getToken());
            return "err_html_text " + new ObjectMapper().writeValueAsString(dynamicConfig) + "\n";
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("failed to serialize dynamic config", e);
        }
    }

    /**
     * Set number of squid worker processes according to the configuration parameter "squid.workers".
     *
     * If it is set to "auto":
     * Use a second worker if the JVM can use more than 500 MB.
     *
     * @return configuration snippet for Squid
     */
    private String createWorkersOption() {
        StringBuilder cfg = new StringBuilder("workers ");
        if (squidWorkers.equalsIgnoreCase("auto")) {
            if (Runtime.getRuntime().maxMemory() > 500L*1024L*1024L) {
                cfg.append(2);
            } else {
                cfg.append(1);
            }
        } else {
            cfg.append(squidWorkers);
        }
        cfg.append("\n");
        return cfg.toString();
    }

    /**
     * Allow access from and to IPv6 networks
     *
     * @return Squid configuration snippet
     */
    private String createIp6Options() {
        return prefixMonitor.getCurrentPrefixes().stream()
                .sorted()
                .flatMap(ip -> Stream.of(
                        "acl localnet src " + ip + "\n",
                        "acl localnetDst dst " + ip + "\n"))
                .collect(Collectors.joining());
    }

    /**
     * Synchronously writes the Tor client ACL file when changed and completes
     * the Squid reload before returning. Used by strict Tor mode so a device
     * is never reported enforced before Squid has the updated ACL.
     */
    public synchronized boolean ensureTorClientAclUpToDate() {
        boolean changed = torClientsAcl.update();
        if (!changed && !reloadingService.hasPendingReload()
                && reloadingService.getLastReloadOutcome() == SquidReloadingService.ReloadOutcome.SUCCESS) {
            return true;
        }
        return reloadingService.reloadNow();
    }

    /* updates all acls and reload squid in case of changes */
    private void updateAcls() {
        boolean update = torClientsAcl.update();
        update |= sslClientsAcl.update();
        update |= filteredClientsAcl.update();
        update |= disabledClientsAcl.update();
        update |= mobileClientsAcl.update();
        update |= mobileClientsPrivateNetworkAccessAcl.update();
        for (SquidAcl acl : vpnAcls.values()) {
            update |= acl.update();
        }
        for (SquidAcl acl : providerAcls.values()) {
            update |= acl.update();
        }

        if (update) {
            reloadingService.tellSquidToReloadConfig();
        }
    }

    private void writeKeys() {
        EblockerCa ca = sslService.getCa();
        if (ca != null) {
            try (FileOutputStream keyOutputStream = new FileOutputStream(sslKeyFilePath)) {
                try (FileOutputStream certOutputStream = new FileOutputStream(sslCertFilePath)) {
                    PKI.storePrivateKey(ca.getKey(), keyOutputStream);
                    PKI.storeCertificate(ca.getCertificate(), certOutputStream);
                }
            } catch (CryptoException | IOException e) {
                log.error("writing ssl key / certificate for squid failed!", e);
            }
        }
    }

    private void clearCertificateCache() {
        try {
            scriptRunner.runScript(squidClearCertCacheScript);
        } catch (Exception e) {
            log.error("Could not clear squid certificate cache", e);
        }
    }
}

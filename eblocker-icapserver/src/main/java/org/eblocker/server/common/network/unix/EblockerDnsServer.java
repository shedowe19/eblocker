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
package org.eblocker.server.common.network.unix;

import com.google.common.base.Splitter;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.Ip4Address;
import org.eblocker.server.common.data.Ip6Address;
import org.eblocker.server.common.data.IpAddress;
import org.eblocker.server.common.data.NetworkConfiguration;
import org.eblocker.server.common.data.NetworkStateId;
import org.eblocker.server.common.data.dns.DnsResolvers;
import org.eblocker.server.common.data.dns.DnsServerConfig;
import org.eblocker.server.common.data.dns.EblockerDnsServerState;
import org.eblocker.server.common.data.dns.LocalDnsRecord;
import org.eblocker.server.common.data.dns.LocalDnsZone;
import org.eblocker.server.common.data.dns.LocalDnsZoneValidator;
import org.eblocker.server.common.data.dns.NameServer;
import org.eblocker.server.common.data.dns.ResolverConfig;
import org.eblocker.server.common.data.dns.SecureDnsConfig;
import org.eblocker.server.common.data.systemstatus.SubSystem;
import org.eblocker.server.common.data.wireguard.Ipv6Cidr;
import org.eblocker.server.common.data.wireguard.WireGuardIpv6Addressing;
import org.eblocker.server.common.data.wireguard.WireGuardPeer;
import org.eblocker.server.common.exceptions.EblockerException;
import org.eblocker.server.common.network.DhcpBindListener;
import org.eblocker.server.common.network.DhcpUtils;
import org.eblocker.server.common.network.NetworkInterfaceWrapper;
import org.eblocker.server.common.network.RouterAdvertisementCache;
import org.eblocker.server.common.network.icmpv6.RecursiveDnsServerOption;
import org.eblocker.server.common.pubsub.Channels;
import org.eblocker.server.common.pubsub.PubSubService;
import org.eblocker.server.common.startup.SubSystemInit;
import org.eblocker.server.common.startup.SubSystemService;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.service.DeviceService.DeviceChangeListener;
import org.eblocker.server.http.service.WireGuardAuthorizedRuntimePeerSelector;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Singleton
@SubSystemService(value = SubSystem.EVENT_LISTENER, allowUninitializedCalls = false)
public class EblockerDnsServer {

    private static final Logger log = LoggerFactory.getLogger(EblockerDnsServer.class);

    static final String RESOLVER_DHCP = "dhcp";
    static final String RESOLVER_CUSTOM = "custom";
    static final String RESOLVER_SECURE = "secure";
    static final String RESOLVER_DOT = "dot";
    static final String RESOLVER_DOH = "doh";
    static final String RESOLVER_TOR = "tor";
    private static final String RESOLVER_VPN_PREFIX = "vpn-";
    static final String RESOLVER_WG_PROVIDER_PREFIX = "wgprovider-";
    private static final String RESOLVER_WG_PROVIDER_V6_SUFFIX = "-v6";

    private static final String RESOLVER_MODE_DEFAULT = "default";
    private static final String RESOLVER_MODE_ROUND_ROBIN = "round_robin";
    private static final String RESOLVER_MODE_RANDOM = "random";

    private static final String SECURE_TRANSPORT_PLAIN = "plain";
    private static final String SECURE_TRANSPORT_DOT = "dot";
    private static final String SECURE_TRANSPORT_DOH = "doh";
    private static final String SECURE_PROVIDER_CLOUDFLARE = "cloudflare";
    private static final String SECURE_PROVIDER_QUAD9 = "quad9";
    private static final Set<String> SECURE_TRANSPORTS = Set.of(SECURE_TRANSPORT_PLAIN, SECURE_TRANSPORT_DOT, SECURE_TRANSPORT_DOH);
    private static final Set<String> SECURE_PROVIDERS = Set.of(SECURE_PROVIDER_CLOUDFLARE, SECURE_PROVIDER_QUAD9);
    private static final Set<String> RESOLVER_MODES = Set.of(RESOLVER_MODE_DEFAULT, RESOLVER_MODE_ROUND_ROBIN, RESOLVER_MODE_RANDOM);
    private static final int MAX_ENCRYPTED_SERVERS = 15;
    private static final int MAX_TLS_NAME_LENGTH = 253;
    private static final Pattern TLS_NAME_PATTERN = Pattern.compile(
            "(?i)[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)*");

    private final String updateCommand;
    private final String flushCommand;
    private final String defaultCustomNameServers;
    private final String defaultTorNameServers;
    private final String defaultLocalNames;
    private final String enabledFlagFile;
    private final String controlBarHostname;
    private final Ip4Address controlBarIpAddress;
    private final String vpnSubnetNetmask;
    private final String vpnSubnetIp;
    private final Clock clock;
    private final DataSource dataSource;
    private final DeviceService deviceService;
    private final DhcpBindListener dhcpBindListener;
    private final DhcpClientLeaseReader dhcpClientLeaseReader;
    private final NetworkInterfaceWrapper networkInterface;
    private final PubSubService pubSubService;
    private final RouterAdvertisementCache routerAdvertisementCache;

    private final List<Listener> listeners = new ArrayList<>();
    private List<String> dhcpLeaseNameServers = Collections.emptyList();
    private List<String> routerAdvertisedNameServers = Collections.emptyList();
    private EblockerDnsServerState state;
    private Set<IpAddress> baseFilteredPeers;
    private Set<IpAddress> baseFilteredDefaultAllow;
    private WireGuardAuthorizedRuntimePeerSelector wireGuardPeerSelector;

    @Inject
    public EblockerDnsServer(@Named("dns.server.channel.command.flush") String flushCommand,
                             @Named("dns.server.channel.command.update") String updateCommand,
                             @Named("dns.server.default.custom.name.servers") String defaultCustomNameServers,
                             @Named("dns.server.default.local.names") String defaultLocalNames,
                             @Named("dns.server.default.tor.name.servers") String defaultTorNameServers,
                             @Named("dns.server.enabled.file") String enabledFlagFile,
                             @Named("network.control.bar.host.name") String controlBarHostname,
                             @Named("network.control.bar.host.fallback.ip") Ip4Address controlBarIpAddress,
                             @Named("network.vpn.subnet.ip") String vpnSubnetIp,
                             @Named("network.vpn.subnet.netmask") String vpnSubnetNetmask,
                             Clock clock,
                             DataSource dataSource,
                             DeviceService deviceService,
                             DhcpBindListener dhcpBindListener,
                             DhcpClientLeaseReader dhcpClientLeaseReader,
                             NetworkInterfaceWrapper networkInterface,
                             PubSubService pubSubService,
                             RouterAdvertisementCache routerAdvertisementCache) {
        this.flushCommand = flushCommand;
        this.updateCommand = updateCommand;
        this.defaultCustomNameServers = defaultCustomNameServers;
        this.defaultLocalNames = defaultLocalNames;
        this.defaultTorNameServers = defaultTorNameServers;
        this.enabledFlagFile = enabledFlagFile;
        this.controlBarHostname = controlBarHostname;
        this.controlBarIpAddress = controlBarIpAddress;
        this.vpnSubnetNetmask = vpnSubnetNetmask;
        this.vpnSubnetIp = vpnSubnetIp;
        this.clock = clock;
        this.dataSource = dataSource;
        this.deviceService = deviceService;
        this.dhcpBindListener = dhcpBindListener;
        this.dhcpClientLeaseReader = dhcpClientLeaseReader;
        this.networkInterface = networkInterface;
        this.pubSubService = pubSubService;
        this.routerAdvertisementCache = routerAdvertisementCache;
    }

    @Inject(optional = true)
    public void setWireGuardPeerSelector(WireGuardAuthorizedRuntimePeerSelector wireGuardPeerSelector) {
        this.wireGuardPeerSelector = wireGuardPeerSelector;
    }

    @SubSystemInit
    public void init() {
        loadState();

        // update built-in local entries
        DnsServerConfig config = dataSource.get(DnsServerConfig.class);
        if (config != null) {
            setLocalDnsRecords(config.getLocalDnsRecords() != null ? config.getLocalDnsRecords() : Collections.emptyList());
        }

        if (state.isEnabled()) {
            if (dataSource.get(DnsServerConfig.class) == null) {
                log.error("missing dns server configuration despite being enabled, disabling dns service");
                disable();
            } else {
                if (dataSource.getCurrentNetworkState() == NetworkStateId.PLUG_AND_PLAY) {
                    log.debug("updating dhcp nameservers");
                    dhcpLeaseNameServers = readDhcpLeaseNameServers();
                    routerAdvertisedNameServers = extractNameServers(routerAdvertisementCache.getEntries());
                    updateDhcpNameServers();
                }
                createEnabledFlagFile();
                updateResolverByIpMapping();
            }
        } else {
            deleteEnabledFlagFile();
        }

        // register callback to trigger on device changes
        deviceService.addListener(new DeviceChangeListener() {
            @Override
            public void onDelete(Device device) {
                // Nothing to do here
            }

            @Override
            public void onChange(Device device) {
                updateResolverByIpMapping();
            }

            @Override
            public void onReset(Device device) {
                // Nothing to do here
            }
        });

        dhcpBindListener.addListener(nameServers -> {
            dhcpLeaseNameServers = nameServers;
            updateDhcpNameServers();
        });

        routerAdvertisementCache.addListener(advertisements -> {
            routerAdvertisedNameServers = extractNameServers(advertisements);
            updateDhcpNameServers();
        });
    }

    public boolean isEnabled() {
        return state.isEnabled();
    }

    public synchronized void enable(NetworkConfiguration networkConfiguration) {
        if (state.isEnabled()) {
            return;
        }
        state.setEnabled(true);
        dataSource.save(state);

        createEnabledFlagFile();

        DnsServerConfig config;
        if (!networkConfiguration.isAutomatic()) {
            // in manual mode carry over configured nameservers
            config = getOrCreateDefaultConfig(RESOLVER_CUSTOM);
            List<String> nameServers = new ArrayList<>();
            addNonLocalNameServer(nameServers, networkConfiguration.getNameServerPrimary());
            addNonLocalNameServer(nameServers, networkConfiguration.getNameServerSecondary());
            ResolverConfig manualConfig = createResolverConfig(nameServers);
            config.getResolverConfigs().put(RESOLVER_CUSTOM, manualConfig);
        } else {
            // in automatic mode update dhcp config with current lease
            config = getOrCreateDefaultConfig(RESOLVER_DHCP);
            List<String> nameServers = readDhcpLeaseNameServers();
            config.getResolverConfigs().put(RESOLVER_DHCP, createResolverConfig(nameServers));
        }

        saveConfig(config);
        listeners.forEach(listener -> listener.onEnable(true));
    }

    public synchronized void disable() {
        if (!state.isEnabled()) {
            return;
        }
        state.setEnabled(false);
        dataSource.save(state);
        deleteEnabledFlagFile();
        listeners.forEach(listener -> listener.onEnable(false));
    }

    public List<String> getCustomNameServers() {
        return getNameServers(RESOLVER_CUSTOM);
    }

    public List<String> getDhcpNameServers() {
        return getNameServers(RESOLVER_DHCP);
    }

    public void addListener(Listener listener) {
        this.listeners.add(listener);
    }

    private List<String> extractNameServers(List<RouterAdvertisementCache.Entry> advertisements) {
        long now = clock.millis();
        return advertisements.stream()
                .map(e -> new Tuple<>(e.getLastUpdate(), e.getAdvertisement().getOptions().stream()
                        .filter(o -> RecursiveDnsServerOption.TYPE == o.getType())
                        .map(o -> (RecursiveDnsServerOption) o)
                        .findFirst().orElse(null)))
                .filter(t -> t.v() != null)
                .filter(t -> now < t.u + t.v.getLifetime() * 1000)
                .map(Tuple::v)
                .flatMap(o -> o.getDnsServers().stream())
                .map(IpAddress::toString)
                .collect(Collectors.toList());
    }

    /*
     * 127.0.0.1 isn't a valid DNS server for eblocker-dns, because if applied eblocker-dns will recursively query itself
     */
    private void addNonLocalNameServer(List<String> nameServerList, String nameServer) {
        if ("127.0.0.1".equals(nameServer)) {
            log.error("Using 127.0.0.1 as nameserver is not allowed, resolvconf seems to be in an invalid state");
        } else {
            addNonNull(nameServerList, nameServer);
        }
    }

    private List<String> getNameServers(String configName) {
        DnsServerConfig serverConfig = dataSource.get(DnsServerConfig.class);
        if (serverConfig == null) {
            return Collections.emptyList();
        }

        ResolverConfig resolverConfig = serverConfig.getResolverConfigs().get(configName);
        return mapNameServers(resolverConfig);
    }

    public DnsResolvers getDnsResolvers() {
        DnsServerConfig config = dataSource.get(DnsServerConfig.class);
        DnsResolvers dnsResolvers = new DnsResolvers();
        if (config != null) {
            dnsResolvers.setCustomNameServers(mapNameServers(config.getResolverConfigs().get(RESOLVER_CUSTOM)));
            dnsResolvers.setDhcpNameServers(mapNameServers(config.getResolverConfigs().get(RESOLVER_DHCP)));
            dnsResolvers.setDefaultResolver(config.getDefaultResolver());
            dnsResolvers.setCustomResolverMode(mapOrderOption(config.getResolverConfigs().get(RESOLVER_CUSTOM)));
            dnsResolvers.setSecureDns(config.getSecureDns());
        }
        return dnsResolvers;
    }

    public synchronized DnsResolvers setDnsResolvers(DnsResolvers dnsResolvers) {
        validateSecureDns(dnsResolvers);
        ResolverConfig customResolverConfig = new ResolverConfig();
        List<NameServer> customNameServers = dnsResolvers.getCustomNameServers().stream()
                .map(NameServer::parse)
                .collect(Collectors.toList());
        customResolverConfig.setNameServers(customNameServers);

        if (RESOLVER_MODE_RANDOM.equals(dnsResolvers.getCustomResolverMode())
                || RESOLVER_MODE_ROUND_ROBIN.equals(dnsResolvers.getCustomResolverMode())) {
            customResolverConfig.getOptions().put(ResolverConfig.OPTION_KEY_ORDER, dnsResolvers.getCustomResolverMode());
        }

        DnsServerConfig config = getConfig();
        config.getResolverConfigs().put(RESOLVER_CUSTOM, customResolverConfig);
        config.setSecureDns(dnsResolvers.getSecureDns());
        config.setDefaultResolver(dnsResolvers.getDefaultResolver());

        if (RESOLVER_CUSTOM.equals(config.getDefaultResolver())) {
            log.info("updating dns config: {} - {}", config.getDefaultResolver(), customResolverConfig.getOptions().get(ResolverConfig.OPTION_KEY_ORDER));
        } else {
            log.info("updating dns config: {}", config.getDefaultResolver());
        }

        saveConfig(config);

        return getDnsResolvers();
    }

    private void validateSecureDns(DnsResolvers dnsResolvers) {
        SecureDnsConfig secureDns = dnsResolvers.getSecureDns();
        String defaultResolver = dnsResolvers.getDefaultResolver();
        if (RESOLVER_SECURE.equals(defaultResolver) && secureDns == null) {
            throw new IllegalArgumentException("Secure DNS configuration is missing");
        }
        if ((RESOLVER_DOT.equals(defaultResolver) || RESOLVER_DOH.equals(defaultResolver)) && secureDns == null) {
            throw new IllegalArgumentException("Encrypted DNS configuration is missing");
        }
        if (secureDns == null) {
            return;
        }
        // The legacy single-provider mode remains readable for existing installations.
        if (RESOLVER_SECURE.equals(defaultResolver) &&
                (!isLegacyTransport(secureDns.getTransport()) || !isLegacyProvider(secureDns.getProvider()))) {
            throw new IllegalArgumentException("Unsupported legacy secure DNS transport or provider");
        }
        validatePlainServers(secureDns.getPlainServers());
        validateEncryptedServers(secureDns.getDotServers(), SECURE_TRANSPORT_DOT);
        validateEncryptedServers(secureDns.getDohServers(), SECURE_TRANSPORT_DOH);
        if (!isAllowedMode(secureDns.getPlainMode()) ||
                !isAllowedMode(secureDns.getDotMode()) ||
                !isAllowedMode(secureDns.getDohMode())) {
            throw new IllegalArgumentException("Unsupported encrypted DNS list strategy");
        }
        if (RESOLVER_DOT.equals(defaultResolver) && secureDns.getDotServers().isEmpty() ||
                RESOLVER_DOH.equals(defaultResolver) && secureDns.getDohServers().isEmpty()) {
            throw new IllegalArgumentException("Selected encrypted DNS list is empty");
        }
    }

    private boolean isLegacyTransport(String transport) {
        return transport != null && SECURE_TRANSPORTS.contains(transport);
    }

    private boolean isLegacyProvider(String provider) {
        return provider != null && SECURE_PROVIDERS.contains(provider);
    }

    private boolean isAllowedMode(String mode) {
        return mode != null && RESOLVER_MODES.contains(mode);
    }

    private void validatePlainServers(List<String> servers) {
        if (servers == null || servers.size() > MAX_ENCRYPTED_SERVERS) {
            throw new IllegalArgumentException("Invalid DNSSEC server list");
        }
        Set<IpAddress> seen = new HashSet<>();
        for (String server : servers) {
            if (!validIp(server)) {
                throw new IllegalArgumentException("Invalid DNSSEC server IP");
            }
            if (!seen.add(IpAddress.parse(server))) {
                throw new IllegalArgumentException("Invalid DNSSEC server list");
            }
        }
    }

    /**
     * Validates encrypted DNS endpoints.
     * <p>
     * Persisted entries keep the user-supplied string:
     * <ul>
     *     <li>DoT: {@code IP|TLS-NAME}, {@code HOSTNAME|TLS-NAME} or {@code HOSTNAME}.
     *     Without {@code |TLS-NAME} the hostname itself is used as TLS certificate name.
     *     An IP address without a TLS name is rejected.</li>
     *     <li>DoH: {@code https://IP/dns-query|TLS-NAME}, {@code https://HOSTNAME/dns-query|TLS-NAME}
     *     or {@code https://HOSTNAME/dns-query}. Without {@code |TLS-NAME} the URL hostname is
     *     used as TLS certificate name. The path must be exactly {@code /dns-query}; an IP
     *     address without a TLS name is rejected.</li>
     * </ul>
     */
    private void validateEncryptedServers(List<String> servers, String transport) {
        if (servers == null || servers.size() > MAX_ENCRYPTED_SERVERS) {
            throw new IllegalArgumentException("Invalid encrypted DNS server list");
        }
        if (servers.stream().anyMatch(Objects::isNull) || servers.size() != servers.stream().distinct().count()) {
            throw new IllegalArgumentException("Invalid encrypted DNS server list");
        }
        for (String server : servers) {
            if (server.chars().anyMatch(c -> c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == ',' || c == '{' || c == '}')) {
                throw new IllegalArgumentException("Invalid encrypted DNS server");
            }
            String[] parts = server.split("\\|", -1);
            if (parts.length < 1 || parts.length > 2 || parts[0].isEmpty()) {
                throw new IllegalArgumentException("Invalid encrypted DNS server");
            }
            boolean hasTlsName = parts.length == 2;
            if (hasTlsName && !validTlsName(parts[1])) {
                throw new IllegalArgumentException("Invalid TLS server name");
            }
            try {
                if (SECURE_TRANSPORT_DOT.equals(transport)) {
                    if (validIp(parts[0])) {
                        if (!hasTlsName) {
                            throw new IllegalArgumentException("Invalid DoT server IP");
                        }
                    } else if (!validHostname(parts[0])) {
                        throw new IllegalArgumentException("Invalid DoT server");
                    }
                } else {
                    URI uri = new URI(parts[0]);
                    if (!"https".equals(uri.getScheme()) || uri.getHost() == null ||
                            uri.getRawUserInfo() != null || uri.getRawQuery() != null ||
                            uri.getRawFragment() != null || uri.getPort() != -1 ||
                            !"/dns-query".equals(uri.getPath()) || !"/dns-query".equals(uri.getRawPath())) {
                        throw new IllegalArgumentException("Invalid DoH URL");
                    }
                    if (validUriIp(uri.getHost())) {
                        if (!hasTlsName) {
                            throw new IllegalArgumentException("Invalid DoH URL");
                        }
                    } else if (!validHostname(uri.getHost())) {
                        throw new IllegalArgumentException("Invalid DoH URL");
                    }
                }
            } catch (URISyntaxException e) {
                throw new IllegalArgumentException("Invalid encrypted DNS server", e);
            }
        }
    }

    private boolean validTlsName(String name) {
        return name != null && name.length() <= MAX_TLS_NAME_LENGTH && TLS_NAME_PATTERN.matcher(name).matches();
    }

    private boolean validHostname(String name) {
        if (!validTlsName(name)) {
            return false;
        }
        for (int i = 0; i < name.length(); ++i) {
            char c = name.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')) {
                return true;
            }
        }
        return false;
    }

    private boolean validIp(String value) {
        if (value == null || value.isEmpty()) {
            return false;
        }
        return validIpv4(value) || validIpv6(value);
    }

    private boolean validIpv4(String value) {
        String[] parts = value.split("\\.", -1);
        if (parts.length != 4) {
            return false;
        }
        for (String part : parts) {
            if (part.isEmpty() || part.length() > 3) {
                return false;
            }
            for (int i = 0; i < part.length(); ++i) {
                char c = part.charAt(i);
                if (c < '0' || c > '9') {
                    return false;
                }
            }
            if (part.length() > 1 && part.charAt(0) == '0') {
                return false;
            }
            if (Integer.parseInt(part) > 255) {
                return false;
            }
        }
        return true;
    }

    private boolean validIpv6(String value) {
        if (!value.contains(":") || !value.matches("[0-9a-fA-F:]+")) {
            return false;
        }
        String[] halves = value.split("::", -1);
        if (halves.length > 2) {
            return false;
        }
        List<String> left = splitIpv6Groups(halves[0]);
        List<String> right = halves.length == 2 ? splitIpv6Groups(halves[1]) : Collections.emptyList();
        if (left == null || right == null) {
            return false;
        }
        int groups = left.size() + right.size();
        if (halves.length == 2) {
            // "::" must replace at least one 16-bit group.
            return groups < 8;
        }
        return groups == 8;
    }

    private List<String> splitIpv6Groups(String part) {
        if (part.isEmpty()) {
            return Collections.emptyList();
        }
        String[] groups = part.split(":", -1);
        List<String> result = new ArrayList<>(Arrays.asList(groups));
        for (String group : result) {
            if (group.isEmpty() || group.length() > 4) {
                return null;
            }
        }
        return result;
    }

    private boolean validUriIp(String host) {
        if (host == null) {
            return false;
        }
        if (host.startsWith("[") && host.endsWith("]")) {
            return validIp(host.substring(1, host.length() - 1));
        }
        return validIp(host);
    }

    public List<LocalDnsRecord> getLocalDnsRecords() {
        return getConfig().getLocalDnsRecords();
    }

    public List<LocalDnsRecord> setLocalDnsRecords(List<LocalDnsRecord> localDnsRecords) {
        // create new list of records based on supplied and builtin records
        Map<String, LocalDnsRecord> newRecordsByName = localDnsRecords.stream()
                .filter(r -> !r.isBuiltin())
                .map(r -> new LocalDnsRecord(r.getName(), false, false, r.getIpAddress(), r.getIp6Address(), r.getVpnIpAddress(), r.getVpnIp6Address()))
                .collect(Collectors.toMap(LocalDnsRecord::getName, Function.identity()));
        Map<String, LocalDnsRecord> builtinRecordsByName = getBuiltinLocalDnsRecords().stream()
                .collect(Collectors.toMap(LocalDnsRecord::getName, Function.identity()));
        newRecordsByName.putAll(builtinRecordsByName);

        DnsServerConfig config = getConfig();
        config.setLocalDnsRecords(new ArrayList<>(newRecordsByName.values()));
        config.setVpnSubnetIp(vpnSubnetIp);
        config.setVpnSubnetNetmask(vpnSubnetNetmask);

        saveConfig(config);

        return config.getLocalDnsRecords();
    }

    public void refreshLocalDnsRecords() {
        setLocalDnsRecords(getConfig().getLocalDnsRecords());
    }

    public List<LocalDnsZone> getLocalDnsZones() {
        DnsServerConfig config = getConfig();
        List<LocalDnsZone> zones = config.getLocalDnsZones();
        if (zones == null) {
            return Collections.emptyList();
        }
        return new ArrayList<>(zones);
    }

    public synchronized List<LocalDnsZone> setLocalDnsZones(List<LocalDnsZone> localDnsZones) {
        DnsServerConfig config = getConfig();
        List<LocalDnsZone> normalized = LocalDnsZoneValidator.validateAndNormalize(localDnsZones, getOwnIpAddresses());
        config.setLocalDnsZones(new ArrayList<>(normalized));
        saveConfig(config);
        return normalized;
    }

    public String getDhcpRouterAddress() {
        return dataSource != null ? dataSource.getGateway() : null;
    }

    public Set<String> getOwnIpAddresses() {
        Set<String> addresses = new HashSet<>();
        if (networkInterface != null) {
            if (networkInterface.getAddresses() != null) {
                networkInterface.getAddresses().forEach(ip -> {
                    if (ip != null) {
                        addresses.add(ip.toString());
                    }
                });
            }
            addIp(addresses, networkInterface.getFirstIPv4Address());
            addIp(addresses, networkInterface.getIp6LinkLocalAddress());
            addIp(addresses, networkInterface.getVpnIpv4Address());
        }
        return addresses;
    }

    private void addIp(Set<String> addresses, IpAddress address) {
        if (address != null) {
            addresses.add(address.toString());
        }
    }

    public synchronized void setFilteredPeers(Set<IpAddress> peerIps, Set<IpAddress> peerDefaultAllowIps) {
        Set<IpAddress> safePeerIps = peerIps == null ? Collections.emptySet() : new HashSet<>(peerIps);
        Set<IpAddress> safeDefaultAllow = peerDefaultAllowIps == null
                ? Collections.emptySet() : new HashSet<>(peerDefaultAllowIps);
        baseFilteredPeers = safePeerIps;
        baseFilteredDefaultAllow = safeDefaultAllow;
        applyFilteredPeersWithWireGuard(safePeerIps, safeDefaultAllow);
    }

    /**
     * Recomputes the WireGuard peer IP mapping for per-device resolvers and
     * filtered peers. Called whenever persisted peers or the runtime mode
     * change.
     */
    public synchronized void refreshWireGuardDnsState() {
        updateResolverByIpMapping();
        if (baseFilteredPeers != null && baseFilteredDefaultAllow != null) {
            applyFilteredPeersWithWireGuard(baseFilteredPeers, baseFilteredDefaultAllow);
        }
    }

    private void applyFilteredPeersWithWireGuard(Set<IpAddress> parentalDeviceIps,
                                                 Set<IpAddress> defaultAllowDeviceIps) {
        Set<String> peers = mapIpAddressesToStrings(parentalDeviceIps);
        Set<String> peersDefaultAllow = mapIpAddressesToStrings(defaultAllowDeviceIps);
        augmentFilteredPeersWithWireGuard(peers, peersDefaultAllow);

        DnsServerConfig config = getConfig();
        if (!peers.equals(config.getFilteredPeers()) || !(peersDefaultAllow.equals(config.getFilteredPeersDefaultAllow()))) {
            config.setFilteredPeers(peers);
            config.setFilteredPeerDefaultAllow(peersDefaultAllow);
            saveConfig(config);
        }
    }

    private void augmentFilteredPeersWithWireGuard(Set<String> filteredPeers,
                                                   Set<String> filteredPeersDefaultAllow) {
        // Peer addresses are only mapped while the WireGuard server runtime is
        // active. When AUS/stopped/teardown the persisted DNS config must not
        // keep stale tunnel-IP mappings.
        if (dataSource == null || !dataSource.getWireGuardServerState()) {
            return;
        }
        for (WireGuardPeer peer : authorizedWireGuardPeers()) {
            List<String> addresses = wireGuardPeerAddresses(peer);
            if (addresses.isEmpty()) {
                continue;
            }
            String deviceId = WireGuardAuthorizedRuntimePeerSelector.normalizeDeviceId(peer.getDeviceId());
            if (deviceId == null) {
                // Unbound legacy/admin peers use the default filtered peer set
                // so tunnel DNS stays subject to default domain filtering.
                filteredPeersDefaultAllow.addAll(addresses);
                continue;
            }
            Device device = deviceService.getDeviceById(deviceId);
            if (device == null) {
                // Missing bound device fails closed: never fall back to the
                // unbound default peer set for a dangling binding.
                continue;
            }
            Set<String> deviceIps = device.getIpAddresses().stream()
                    .map(IpAddress::toString)
                    .collect(Collectors.toSet());
            if (deviceIps.stream().anyMatch(filteredPeers::contains)) {
                filteredPeers.addAll(addresses);
            } else if (deviceIps.stream().anyMatch(filteredPeersDefaultAllow::contains)) {
                filteredPeersDefaultAllow.addAll(addresses);
            } else {
                // Bound device with no explicit filter mapping yet: default
                // fallback keeps tunnel DNS filtered rather than unmapped.
                filteredPeersDefaultAllow.addAll(addresses);
            }
        }
    }

    private List<WireGuardPeer> authorizedWireGuardPeers() {
        List<WireGuardPeer> peers = dataSource.getAll(WireGuardPeer.class);
        if (peers == null || peers.isEmpty()) {
            return Collections.emptyList();
        }
        if (wireGuardPeerSelector == null) {
            return peers;
        }
        return wireGuardPeerSelector.select(peers);
    }

    private List<String> wireGuardPeerAddresses(WireGuardPeer peer) {
        List<String> addresses = new ArrayList<>();
        if (peer == null) {
            return addresses;
        }
        String allowedIp = peer.getAllowedIp() == null ? null : peer.getAllowedIp().trim();
        int host = WireGuardIpv6Addressing.ipv4PeerHost(allowedIp);
        if (host < 0) {
            return addresses;
        }
        addresses.add(allowedIp.substring(0, allowedIp.length() - "/32".length()));
        String allowedIp6 = peer.getAllowedIp6() == null ? null : peer.getAllowedIp6().trim();
        if (allowedIp6 != null && dataSource != null && dataSource.getWireGuardIpv6State()) {
            try {
                String serverUla = dataSource.getWireGuardIpv6Prefix();
                if (serverUla == null || serverUla.trim().isEmpty()) {
                    return addresses;
                }
                String ula = WireGuardIpv6Addressing.canonicalUlaPrefix(serverUla.trim());
                if (WireGuardIpv6Addressing.isPeerIpv6ForIpv4(allowedIp6, ula, allowedIp)) {
                    Ipv6Cidr cidr = Ipv6Cidr.parse(allowedIp6);
                    if (cidr.getPrefixLength() == 128) {
                        addresses.add(cidr.getNetworkAddress());
                    }
                }
            } catch (IllegalArgumentException ignored) {
                // Invalid stored peer/ULA addresses are not registered for DNS mapping.
            }
        }
        return addresses;
    }

    public void flushCache() {
        pubSubService.publish(Channels.DNS_CONFIG, flushCommand);
    }

    public synchronized void addVpnResolver(int id, List<String> nameServers, String bindHost) {
        ResolverConfig resolverConfig = createResolverConfig(nameServers);
        resolverConfig.getOptions().put(ResolverConfig.OPTION_KEY_BIND_HOST, bindHost);
        DnsServerConfig serverConfig = getConfig();
        serverConfig.getResolverConfigs().put(RESOLVER_VPN_PREFIX + id, resolverConfig);
        saveConfig(serverConfig);
    }

    public synchronized void removeVpnResolver(int id) {
        String key = RESOLVER_VPN_PREFIX + id;
        DnsServerConfig config = getConfig();
        config.getResolverConfigs().remove(key);
        config.setResolverConfigNameByIp(config.getResolverConfigNameByIp().entrySet().stream()
                .filter(e -> !e.getValue().equals(key))
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue)));
        saveConfig(config);
    }

    public synchronized void useVpnResolver(Device device, int id) {
        setClientResolverConfig(device, RESOLVER_VPN_PREFIX + id);
    }

    /**
     * Registers the outgoing WireGuard provider resolvers
     * {@code wgprovider-<id>} (IPv4 DNS servers, or IPv6 when only IPv6
     * servers exist) and {@code wgprovider-<id>-v6} (IPv6 DNS servers when
     * mixed dual-stack lists are configured). CoreDNS does not evaluate
     * ResolverConfig bind_host, so provider tunnel routing is enforced by the
     * destination policy rules installed via RoutingController/
     * wireguard_provider_routes dns-set; the bind-host parameters are used
     * only to require a matching tunnel address family when registering.
     */
    public synchronized boolean addWireGuardProviderResolver(int id, List<String> nameServers,
                                                             String ipv4BindHost, String ipv6BindHost) {
        if (nameServers == null) {
            return false;
        }
        List<String> ipv4Servers = new ArrayList<>();
        List<String> ipv6Servers = new ArrayList<>();
        for (String server : nameServers) {
            if (server == null || server.trim().isEmpty()) {
                continue;
            }
            String trimmed = server.trim();
            if (trimmed.indexOf(':') >= 0) {
                ipv6Servers.add(trimmed);
            } else {
                ipv4Servers.add(trimmed);
            }
        }
        String v4Host = ipv4BindHost == null || ipv4BindHost.trim().isEmpty() ? null : ipv4BindHost.trim();
        String v6Host = ipv6BindHost == null || ipv6BindHost.trim().isEmpty() ? null : ipv6BindHost.trim();
        String primaryKey = RESOLVER_WG_PROVIDER_PREFIX + id;
        String v6Key = primaryKey + RESOLVER_WG_PROVIDER_V6_SUFFIX;
        DnsServerConfig serverConfig = getConfig();
        if (serverConfig.getResolverConfigs() == null) {
            serverConfig.setResolverConfigs(new HashMap<>());
        }
        Map<String, ResolverConfig> configs = serverConfig.getResolverConfigs();
        configs.remove(primaryKey);
        configs.remove(v6Key);
        boolean primaryRegistered = false;
        // CoreDNS does not evaluate ResolverConfig bind_host/options for
        // upstream source binding, so provider tunnel routing is enforced by
        // destination policy rules (RoutingController ->
        // wireguard_provider_routes dns-set) instead. The bind-host arguments
        // are kept only for API compatibility and to require a matching tunnel
        // address family at attachment time; no misleading bind_host option is
        // stored for provider resolvers.
        if (!ipv4Servers.isEmpty() && v4Host != null) {
            ResolverConfig resolverConfig = createResolverConfig(ipv4Servers);
            configs.put(primaryKey, resolverConfig);
            primaryRegistered = true;
            if (!ipv6Servers.isEmpty() && v6Host != null) {
                ResolverConfig v6Config = createResolverConfig(ipv6Servers);
                configs.put(v6Key, v6Config);
            }
        } else if (ipv4Servers.isEmpty() && !ipv6Servers.isEmpty() && v6Host != null) {
            ResolverConfig resolverConfig = createResolverConfig(ipv6Servers);
            configs.put(primaryKey, resolverConfig);
            primaryRegistered = true;
        }
        saveConfig(serverConfig);
        return primaryRegistered;
    }

    public synchronized void removeWireGuardProviderResolver(int id) {
        removeWireGuardProviderResolverKeys(Set.of(RESOLVER_WG_PROVIDER_PREFIX + id,
                RESOLVER_WG_PROVIDER_PREFIX + id + RESOLVER_WG_PROVIDER_V6_SUFFIX));
    }

    /**
     * Removes provider resolver configs/mappings whose profile no longer
     * exists (wipe/teardown/init cleanup). Returns true when anything changed.
     */
    public synchronized boolean removeOrphanWireGuardProviderResolvers(Set<Integer> validProfileIds) {
        DnsServerConfig config = getConfig();
        if (config.getResolverConfigs() == null) {
            return false;
        }
        Set<String> orphanKeys = new HashSet<>();
        for (String key : new ArrayList<>(config.getResolverConfigs().keySet())) {
            if (key == null || !key.startsWith(RESOLVER_WG_PROVIDER_PREFIX)) {
                continue;
            }
            String rest = key.substring(RESOLVER_WG_PROVIDER_PREFIX.length());
            if (rest.endsWith(RESOLVER_WG_PROVIDER_V6_SUFFIX)) {
                rest = rest.substring(0, rest.length() - RESOLVER_WG_PROVIDER_V6_SUFFIX.length());
            }
            Integer id = null;
            try {
                id = Integer.valueOf(rest);
            } catch (NumberFormatException ignored) {
                // Malformed provider resolver key is an orphan as well.
            }
            if (id == null || validProfileIds == null || !validProfileIds.contains(id)) {
                orphanKeys.add(key);
            }
        }
        if (orphanKeys.isEmpty()) {
            return false;
        }
        return removeWireGuardProviderResolverKeys(orphanKeys);
    }

    private boolean removeWireGuardProviderResolverKeys(Set<String> keys) {
        DnsServerConfig config = getConfig();
        boolean changed = false;
        if (config.getResolverConfigs() != null) {
            for (String key : keys) {
                if (config.getResolverConfigs().remove(key) != null) {
                    changed = true;
                }
            }
        }
        if (config.getResolverConfigNameByIp() != null) {
            Map<String, String> mapping = config.getResolverConfigNameByIp();
            int before = mapping.size();
            mapping.entrySet().removeIf(e -> keys.contains(e.getValue()));
            if (mapping.size() != before) {
                changed = true;
            }
        }
        if (state != null && state.getResolverByDeviceId() != null) {
            Map<String, String> resolverByDeviceId = state.getResolverByDeviceId();
            int before = resolverByDeviceId.size();
            resolverByDeviceId.entrySet().removeIf(e -> keys.contains(e.getValue()));
            if (resolverByDeviceId.size() != before) {
                dataSource.save(state);
                changed = true;
            }
        }
        if (changed) {
            saveConfig(config);
        }
        return changed;
    }

    public synchronized void useWireGuardProviderResolver(Device device, int id) {
        setClientResolverConfig(device, RESOLVER_WG_PROVIDER_PREFIX + id);
    }

    public synchronized void useTorResolver(Device device) {
        setClientResolverConfig(device, RESOLVER_TOR);
    }

    public synchronized void useDefaultResolver(Device device) {
        setClientResolverConfig(device, null);
    }

    /**
     * Client IPs for which CoreDNS must answer external names with REFUSED
     * without forwarding (strict Tor mode fail-closed DNS). Local names and
     * local zones still answer. Pass an empty collection to clear.
     */
    public synchronized void setStrictTorBlockedIps(Collection<String> ips) {
        DnsServerConfig config = getConfig();
        List<String> normalized = new ArrayList<>();
        if (ips != null) {
            for (String ip : ips) {
                if (ip != null && !ip.trim().isEmpty() && !normalized.contains(ip.trim())) {
                    normalized.add(ip.trim());
                }
            }
        }
        java.util.Collections.sort(normalized);
        List<String> current = config.getStrictTorBlockedIps();
        if (current == null) {
            current = java.util.Collections.emptyList();
        }
        if (current.equals(normalized)) {
            return;
        }
        config.setStrictTorBlockedIps(normalized);
        saveConfig(config);
    }

    public synchronized List<String> getStrictTorBlockedIps() {
        DnsServerConfig config = getConfig();
        List<String> ips = config.getStrictTorBlockedIps();
        return ips != null ? new ArrayList<>(ips) : java.util.Collections.emptyList();
    }

    /**
     * Read-only view of the per-device resolver mapping for the Tor read model.
     * Returns the explicit device override, or null when the default resolver
     * applies.
     */
    public synchronized String getAssignedResolver(String deviceId) {
        if (deviceId == null || state == null || state.getResolverByDeviceId() == null) {
            return null;
        }
        return state.getResolverByDeviceId().get(deviceId);
    }

    public synchronized String getDefaultResolver() {
        DnsServerConfig config = getConfig();
        return config != null ? config.getDefaultResolver() : null;
    }


    private synchronized void updateDhcpNameServers() {
        List<String> nameServers = new ArrayList<>(dhcpLeaseNameServers);
        nameServers.addAll(routerAdvertisedNameServers);
        log.info("updating dhcp name servers: {}", nameServers);
        DnsServerConfig config = getConfig();
        config.getResolverConfigs().put(RESOLVER_DHCP, createResolverConfig(nameServers));
        saveConfig(config);
    }

    private Set<String> mapIpAddressesToStrings(Set<IpAddress> ipAddresses) {
        return ipAddresses.stream().map(IpAddress::toString).collect(Collectors.toSet());
    }

    private void setClientResolverConfig(Device device, String resolver) {
        DnsServerConfig config = getConfig();
        if (resolver == null || resolver.equals(config.getDefaultResolver())) {
            state.getResolverByDeviceId().remove(device.getId());
        } else {
            state.getResolverByDeviceId().put(device.getId(), resolver);
        }
        dataSource.save(state);
        updateResolverByIpMapping();
    }

    private void updateResolverByIpMapping() {
        cleanUpResolverByDeviceId();

        DnsServerConfig config = getConfig();
        Map<String, String> nameById = createResolverConfigNameByIpMapping();
        if (!nameById.equals(config.getResolverConfigNameByIp())) {
            config.setResolverConfigNameByIp(nameById);
            saveConfig(config);
        }
    }

    private void cleanUpResolverByDeviceId() {
        state.setResolverByDeviceId(state.getResolverByDeviceId().entrySet().stream()
                .filter(e -> deviceService.getDeviceById(e.getKey()) != null)
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue)));
        dataSource.save(state);
    }

    private Map<String, String> createResolverConfigNameByIpMapping() {
        Map<String, String> nameByIp = new HashMap<>();
        DnsServerConfig dnsConfig = getConfig();
        Map<String, List<String>> peerAddressesByDeviceId = new HashMap<>();
        if (dataSource != null && dataSource.getWireGuardServerState()) {
            for (WireGuardPeer peer : authorizedWireGuardPeers()) {
                String deviceId = WireGuardAuthorizedRuntimePeerSelector.normalizeDeviceId(peer.getDeviceId());
                if (deviceId == null || deviceService.getDeviceById(deviceId) == null) {
                    continue;
                }
                List<String> addresses = wireGuardPeerAddresses(peer);
                if (!addresses.isEmpty()) {
                    peerAddressesByDeviceId
                            .computeIfAbsent(deviceId, key -> new ArrayList<>())
                            .addAll(addresses);
                }
            }
        }
        for (Map.Entry<String, String> e : state.getResolverByDeviceId().entrySet()) {
            Device device = deviceService.getDeviceById(e.getKey());
            if (device != null) {
                device.getIpAddresses().forEach(ip -> {
                    String address = ip.toString();
                    nameByIp.put(address, providerResolverForIp(e.getValue(), address, dnsConfig));
                });
            }
            List<String> peerAddresses = peerAddressesByDeviceId.get(e.getKey());
            if (peerAddresses != null) {
                peerAddresses.forEach(address -> nameByIp.put(address,
                        providerResolverForIp(e.getValue(), address, dnsConfig)));
            }
        }
        return nameByIp;
    }

    /**
     * Selected devices mapped to a provider resolver with mixed dual-stack DNS
     * servers use the IPv6 companion resolver ({@code wgprovider-<id>-v6}) for
     * their IPv6 client addresses so CoreDNS renders a v6 client view that
     * actually references the v6 resolver block.
     */
    private String providerResolverForIp(String resolverName, String address,
                                         DnsServerConfig config) {
        if (resolverName == null || address == null || address.indexOf(':') < 0) {
            return resolverName;
        }
        if (!resolverName.startsWith(RESOLVER_WG_PROVIDER_PREFIX)
                || resolverName.endsWith(RESOLVER_WG_PROVIDER_V6_SUFFIX)) {
            return resolverName;
        }
        if (config == null || config.getResolverConfigs() == null) {
            return resolverName;
        }
        String v6Resolver = resolverName + RESOLVER_WG_PROVIDER_V6_SUFFIX;
        return config.getResolverConfigs().containsKey(v6Resolver) ? v6Resolver : resolverName;
    }

    private void loadState() {
        state = dataSource.get(EblockerDnsServerState.class);
        if (state == null) {
            state = new EblockerDnsServerState();
            state.setResolverByDeviceId(new HashMap<>());
            dataSource.save(state);
        }
    }

    private List<String> readDhcpLeaseNameServers() {
        try {
            DhcpClientLease lease = dhcpClientLeaseReader.readLease();
            if (lease == null) {
                log.error("No client leases found, can not initialize name servers.");
            } else if (lease.getOptions() == null || lease.getOptions().get("domain-name-servers") == null) {
                log.warn("Client lease contains no nameservers.");
            } else {
                String nameServerOption = lease.getOptions().get("domain-name-servers");
                return DhcpUtils.parseDnsServersOption(nameServerOption);
            }
        } catch (EblockerException e) {
            log.error("failed to read dhclient leases", e);
        }
        return Collections.emptyList();
    }

    /**
     * Loads stored dns configuration or create default if none exists
     */
    DnsServerConfig getConfig() {
        DnsServerConfig config = dataSource.get(DnsServerConfig.class);
        if (config == null) {
            config = createDefaultConfig(RESOLVER_CUSTOM);
        }
        return config;
    }

    private DnsServerConfig getOrCreateDefaultConfig(String defaultResolver) {
        DnsServerConfig config = dataSource.get(DnsServerConfig.class);
        if (config == null) {
            config = createDefaultConfig(defaultResolver);
        }
        return config;
    }

    private DnsServerConfig createDefaultConfig(String defaultResolver) {
        DnsServerConfig config = new DnsServerConfig();
        config.setResolverConfigs(new HashMap<>());
        config.setResolverConfigNameByIp(new HashMap<>());
        config.setDefaultResolver(defaultResolver);

        Splitter splitter = Splitter.on(',').trimResults().omitEmptyStrings();
        config.getResolverConfigs().put(RESOLVER_CUSTOM,
                createResolverConfig(splitter.splitToList(defaultCustomNameServers)));
        config.getResolverConfigs().put(RESOLVER_TOR,
                createResolverConfig(splitter.splitToList(defaultTorNameServers)));

        config.setLocalDnsRecords(getBuiltinLocalDnsRecords());
        config.setLocalDnsZones(new ArrayList<>());
        config.setFilteredPeers(Collections.emptySet());
        config.setStrictTorBlockedIps(Collections.emptyList());
        config.setVpnSubnetIp(vpnSubnetIp);
        config.setVpnSubnetNetmask(vpnSubnetNetmask);

        return config;
    }

    private ResolverConfig createResolverConfig(List<String> nameservers) {
        ResolverConfig config = new ResolverConfig();
        config.setNameServers(nameservers.stream()
                .map(NameServer::parse).collect(Collectors.toList()));
        return config;
    }

    private List<String> mapNameServers(ResolverConfig config) {
        if (config == null) {
            return Collections.emptyList();
        }
        return config.getNameServers().stream().map(NameServer::toString).collect(Collectors.toList());
    }

    private String mapOrderOption(ResolverConfig config) {
        if (config == null || config.getOptions() == null) {
            return RESOLVER_MODE_DEFAULT;
        }
        String value = config.getOptions().get(ResolverConfig.OPTION_KEY_ORDER);
        if (RESOLVER_MODE_RANDOM.equals(value) || RESOLVER_MODE_ROUND_ROBIN.equals(value)) {
            return value;
        }
        return RESOLVER_MODE_DEFAULT;
    }

    private <T> void addNonNull(Collection<T> collection, T item) {
        if (item != null) {
            collection.add(item);
        }
    }

    private void saveConfig(DnsServerConfig config) {
        dataSource.save(config);
        pubSubService.publish(Channels.DNS_CONFIG, updateCommand);
    }

    private void createEnabledFlagFile() {
        Path path = Paths.get(enabledFlagFile);
        if (!path.toFile().exists()) {
            try {
                Files.createFile(path);
            } catch (IOException e) {
                throw new UncheckedIOException("Failed to create flag file", e);
            }
        }
    }

    private void deleteEnabledFlagFile() {
        try {
            Files.deleteIfExists(Paths.get(enabledFlagFile));
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to delete flag file", e);
        }
    }

    private List<LocalDnsRecord> getBuiltinLocalDnsRecords() {
        List<LocalDnsRecord> records = new ArrayList<>();

        Ip4Address localIp = networkInterface.getFirstIPv4Address();
        Ip6Address localIp6 = networkInterface.getIp6LinkLocalAddress();
        Ip4Address vpnIp = networkInterface.getVpnIpv4Address();
        Splitter splitter = Splitter.on(',').trimResults().omitEmptyStrings();
        splitter.splitToList(defaultLocalNames).stream()
                .map(n -> new LocalDnsRecord(n, true, false, localIp, localIp6, vpnIp, null))
                .forEach(records::add);

        records.add(new LocalDnsRecord(controlBarHostname, true, true, controlBarIpAddress, null, controlBarIpAddress, null));
        return records;
    }

    public void setDnsCustomResolver() {
        DnsServerConfig config = getConfig();

        if (!RESOLVER_CUSTOM.equals(config.getDefaultResolver())) {
            config.setDefaultResolver(RESOLVER_CUSTOM);
            log.info("updating dns config: {}", RESOLVER_CUSTOM);

            saveConfig(config);
        }
    }

    public interface Listener {
        void onEnable(boolean enabled);
    }

    private static class Tuple<U, V> {
        private final U u;
        private final V v;

        public Tuple(U u, V v) {
            this.u = u;
            this.v = v;
        }

        U u() {
            return u;
        }

        V v() {
            return v;
        }
    }

}

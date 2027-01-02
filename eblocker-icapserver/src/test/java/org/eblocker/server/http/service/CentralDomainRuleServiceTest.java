package org.eblocker.server.http.service;

import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.FilterMode;
import org.eblocker.server.common.data.UserModule;
import org.eblocker.server.http.model.CentralDomainRule;
import org.eblocker.server.http.model.CentralDomainRulePreview;
import org.eblocker.server.http.model.CentralDomainRuleRequest;
import org.eblocker.server.http.model.CentralDomainRuleUndoResponse;
import org.eblocker.server.http.model.CentralDomainRuleView;
import org.eblocker.server.http.model.CentralDomainRulesConfig;
import org.eblocker.server.http.model.CustomDomainFilterConfig;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.eblocker.server.http.web.exception.ConflictException;
import org.eblocker.server.http.web.exception.NotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

public class CentralDomainRuleServiceTest {

    private DataSource dataSource;
    private DeviceService deviceService;
    private UserService userService;
    private CustomDomainFilterConfigService customDomainFilterConfigService;
    private CentralDomainRuleService service;

    private Map<Class<?>, Object> store;
    private Device laptop;
    private Device phone;
    private Device tablet;
    private int saveCount;

    @BeforeEach
    void setUp() {
        store = new HashMap<>();
        saveCount = 0;
        dataSource = Mockito.mock(DataSource.class);
        when(dataSource.get(CentralDomainRulesConfig.class)).thenAnswer(inv -> store.get(CentralDomainRulesConfig.class));
        when(dataSource.save(any(CentralDomainRulesConfig.class))).thenAnswer(inv -> {
            CentralDomainRulesConfig saved = inv.getArgument(0);
            store.put(CentralDomainRulesConfig.class, saved);
            saveCount++;
            return saved;
        });

        laptop = createDevice("device:1", "Laptop", 1, 2, true, false, true);
        phone = createDevice("device:2", "Phone", 1, 1, true, false, true);
        tablet = createDevice("device:3", "Tablet", 2, 2, false, true, false);

        deviceService = Mockito.mock(DeviceService.class);
        when(deviceService.getDevices(false)).thenReturn(Arrays.asList(laptop, phone, tablet));
        when(deviceService.getDeviceById("device:1")).thenReturn(laptop);
        when(deviceService.getDeviceById("device:2")).thenReturn(phone);
        when(deviceService.getDeviceById("device:3")).thenReturn(tablet);

        userService = Mockito.mock(UserService.class);
        when(userService.getUserById(1)).thenReturn(createUser(1, "Alice"));
        when(userService.getUserById(2)).thenReturn(createUser(2, "Bob"));

        customDomainFilterConfigService = Mockito.mock(CustomDomainFilterConfigService.class);
        when(customDomainFilterConfigService.getCustomDomainFilterConfig(Mockito.anyInt()))
                .thenReturn(new CustomDomainFilterConfig(Collections.emptySet(), Collections.emptySet()));

        service = new CentralDomainRuleService(dataSource, deviceService, userService, customDomainFilterConfigService);
    }

    private Device createDevice(String id, String name, int operatingUser, int assignedUser, boolean enabled, boolean paused, boolean sslEnabled) {
        Device device = new Device();
        device.setId(id);
        device.setName(name);
        device.setOperatingUser(operatingUser);
        device.setAssignedUser(assignedUser);
        device.setEnabled(enabled);
        device.setPaused(paused);
        device.setSslEnabled(sslEnabled);
        device.setFilterMode(FilterMode.PLUG_AND_PLAY);
        return device;
    }

    private UserModule createUser(int id, String name) {
        return new UserModule(id, null, name, null, null, null, false, null, null, null, null, null);
    }

    private CentralDomainRuleRequest request(String domain, CentralDomainRule.Action action, boolean subdomains,
                                             CentralDomainRule.Scope scope, String deviceId, Integer userId,
                                             boolean confirm) {
        CentralDomainRuleRequest request = new CentralDomainRuleRequest();
        request.setDomain(domain);
        request.setAction(action);
        request.setIncludeSubdomains(subdomains);
        request.setScope(scope);
        request.setDeviceId(deviceId);
        request.setUserId(userId);
        request.setConfirmConflict(confirm);
        return request;
    }

    @Test
    void normalizesDomainsAndRejectsInvalidInput() {
        assertEquals("example.com", CentralDomainRuleService.normalizeDomain("  Example.COM. "));
        assertEquals("www.xn--bcher-kva.example", CentralDomainRuleService.normalizeDomain("https://www.Bücher.example/path?q=1"));
        assertEquals("xn--bcher-kva.example", CentralDomainRuleService.normalizeDomain("Bücher.example"));
        for (String invalid : Arrays.asList(null, "", "   ", "*.example.com", ".example.com", "example..com",
                "example.com/path", "example.com:8080", "1.2.3.4", "-bad.example", "bad-.example", "bad_.example",
                "exa mple.com", "münchen".repeat(20) + ".example")) {
            assertThrows(BadRequestException.class, () -> CentralDomainRuleService.normalizeDomain(invalid), String.valueOf(invalid));
        }
    }

    @Test
    void previewDeviceScopeShowsSingleDeviceAndProtectionRequirements() {
        CentralDomainRuleRequest req = request("Example.com", CentralDomainRule.Action.BLOCK, false,
                CentralDomainRule.Scope.DEVICE, "device:1", null, false);
        CentralDomainRulePreview preview = service.preview(req);

        assertEquals("example.com", preview.getDomain());
        assertEquals(1, preview.getAffectedDevices().size());
        assertEquals("device:1", preview.getAffectedDevices().get(0).getId());
        assertEquals(List.of("DEVICE"), preview.getAffectedDevices().get(0).getMatchedBy());
        Set<String> codes = preview.getProtectionRequirements().stream()
                .map(CentralDomainRulePreview.ProtectionRequirement::getCode)
                .collect(Collectors.toSet());
        assertTrue(codes.contains("CENTRAL_OVERRIDES_LOCAL"));
        assertTrue(codes.contains("MALWARE_PARENTAL_UNCHANGED"));
        assertFalse(codes.contains("HTTPS_NOT_ENABLED"));
        assertTrue(preview.getConflicts().isEmpty());
        assertFalse(preview.isRequiresConfirmation());
    }

    @Test
    void previewUserListScopeFansOutToAllAssignedOrOperatedDevicesAndWarns() {
        CentralDomainRuleRequest req = request("example.com", CentralDomainRule.Action.BLOCK, true,
                CentralDomainRule.Scope.USER, "device:1", 1, false);
        CentralDomainRulePreview preview = service.preview(req);

        List<String> ids = preview.getAffectedDevices().stream()
                .map(CentralDomainRulePreview.AffectedDevice::getId)
                .sorted()
                .collect(Collectors.toList());
        assertEquals(List.of("device:1", "device:2"), ids);
        CentralDomainRulePreview.AffectedDevice phonePreview = preview.getAffectedDevices().stream()
                .filter(d -> d.getId().equals("device:2"))
                .findFirst()
                .orElseThrow();
        assertEquals(List.of("OPERATING_USER", "ASSIGNED_USER"), phonePreview.getMatchedBy());
        CentralDomainRulePreview.AffectedDevice laptopPreview = preview.getAffectedDevices().stream()
                .filter(d -> d.getId().equals("device:1"))
                .findFirst()
                .orElseThrow();
        assertEquals(List.of("OPERATING_USER"), laptopPreview.getMatchedBy());

        // userId omitted -> inferred from selected device's operating user
        CentralDomainRuleRequest inferred = request("example.com", CentralDomainRule.Action.BLOCK, true,
                CentralDomainRule.Scope.USER, "device:1", null, false);
        assertEquals(2, service.preview(inferred).getAffectedDevices().size());

        // Device 3 is disabled, user 2 has no other devices: protection warnings are returned
        CentralDomainRulePreview user2 = service.preview(request("example.com", CentralDomainRule.Action.BLOCK, true,
                CentralDomainRule.Scope.USER, null, 2, false));
        Set<String> codes = user2.getProtectionRequirements().stream()
                .filter(p -> "device:3".equals(p.getDeviceId()))
                .map(CentralDomainRulePreview.ProtectionRequirement::getCode)
                .collect(Collectors.toSet());
        assertTrue(codes.contains("DEVICE_DISABLED"));
        assertTrue(codes.contains("DEVICE_PAUSED"));
        assertTrue(codes.contains("HTTPS_NOT_ENABLED"));
    }

    @Test
    void applyRejectsDuplicateAndRequiresConfirmationForOppositeRuleWithAtomicReplacementAndUndo() {
        CentralDomainRuleView first = service.apply(request("example.com", CentralDomainRule.Action.ALLOW, false,
                CentralDomainRule.Scope.DEVICE, "device:1", null, false));
        assertEquals(1, first.getRule().getId());
        assertFalse(first.isCanUndo());
        assertEquals(1, saveCount);
        assertEquals(CentralDomainRule.Action.ALLOW, service.evaluateForDevice(laptop, "example.com"));
        // exact rule does not cover subdomains; resolves null when no other rule matches
        assertNull(service.evaluateForDevice(laptop, "www.example.com"));
        assertNull(service.evaluateForDevice(laptop, "sub.other.example"));

        CentralDomainRulePreview opposite = service.preview(request("example.com", CentralDomainRule.Action.BLOCK, true,
                CentralDomainRule.Scope.DEVICE, "device:1", null, false));
        assertEquals(1, opposite.getConflicts().size());
        assertEquals(CentralDomainRulePreview.Conflict.Type.OPPOSITE_CENTRAL, opposite.getConflicts().get(0).getType());
        assertTrue(opposite.isRequiresConfirmation());
        assertFalse(opposite.isBlocked());

        assertThrows(ConflictException.class, () -> service.apply(request("example.com", CentralDomainRule.Action.BLOCK, true,
                CentralDomainRule.Scope.DEVICE, "device:1", null, false)));
        assertEquals(1, saveCount);

        CentralDomainRuleView replaced = service.apply(request("example.com", CentralDomainRule.Action.BLOCK, true,
                CentralDomainRule.Scope.DEVICE, "device:1", null, true));
        assertEquals(2, replaced.getRule().getId());
        assertTrue(replaced.isCanUndo());
        assertEquals(1, replaced.getRule().getReplacedRules().size());
        assertEquals(1, replaced.getRule().getReplacedRules().get(0).getId());
        assertEquals(2, saveCount);
        assertTrue(service.evaluateForDevice(laptop, "sub.example.com") == CentralDomainRule.Action.BLOCK);

        // duplicate of the active rule is blocking
        CentralDomainRulePreview duplicate = service.preview(request("example.com", CentralDomainRule.Action.BLOCK, true,
                CentralDomainRule.Scope.DEVICE, "device:1", null, true));
        assertTrue(duplicate.isBlocked());
        assertEquals(CentralDomainRulePreview.Conflict.Type.DUPLICATE, duplicate.getConflicts().get(0).getType());
        assertThrows(ConflictException.class, () -> service.apply(request("example.com", CentralDomainRule.Action.BLOCK, true,
                CentralDomainRule.Scope.DEVICE, "device:1", null, true)));

        CentralDomainRuleUndoResponse undo = service.undo(2);
        assertEquals(2, undo.getRemovedRuleId());
        assertEquals(1, undo.getRestoredRules().size());
        assertEquals(1, undo.getRestoredRules().get(0).getRule().getId());
        List<CentralDomainRuleView> rules = service.listRules();
        assertEquals(1, rules.size());
        assertEquals(CentralDomainRule.Action.ALLOW, rules.get(0).getRule().getAction());
        assertEquals(CentralDomainRule.Action.ALLOW, service.evaluateForDevice(laptop, "example.com"));
        assertNotNull(service.listRules().get(0).getRule().getCreatedAt());
    }

    @Test
    void conflictDetectionCoversOverlappingUserScopesAndLocalCounterRules() {
        when(customDomainFilterConfigService.getCustomDomainFilterConfig(1))
                .thenReturn(new CustomDomainFilterConfig(Collections.singleton("blocked-by-local.example"),
                        new HashSet<>(Arrays.asList("allowed-by-local.example", "sub.blocked-by-local.example"))));

        // Central ALLOW on user list conflicts with local blacklist for user 1 (devices 1 and 2)
        CentralDomainRulePreview localConflict = service.preview(request("blocked-by-local.example",
                CentralDomainRule.Action.ALLOW, false, CentralDomainRule.Scope.USER, "device:1", 1, false));
        assertEquals(1, localConflict.getConflicts().size());
        CentralDomainRulePreview.Conflict conflict = localConflict.getConflicts().get(0);
        assertEquals(CentralDomainRulePreview.Conflict.Type.LOCAL_BLOCK, conflict.getType());
        assertEquals(1, conflict.getLocalUserId());
        assertEquals("Alice", conflict.getLocalUserName());
        assertEquals(2, conflict.getDeviceIds().size());
        assertTrue(conflict.isRequiresConfirmation());
        assertTrue(localConflict.isRequiresConfirmation());

        assertThrows(ConflictException.class, () -> service.apply(request("blocked-by-local.example",
                CentralDomainRule.Action.ALLOW, false, CentralDomainRule.Scope.USER, "device:1", 1, false)));

        CentralDomainRuleView applied = service.apply(request("blocked-by-local.example",
                CentralDomainRule.Action.ALLOW, true, CentralDomainRule.Scope.USER, "device:1", 1, true));
        assertEquals(CentralDomainRule.Action.ALLOW, applied.getRule().getAction());
        assertEquals(2, applied.getAffectedDevices().size());
        assertEquals(CentralDomainRule.Action.ALLOW, service.evaluateForDevice(laptop, "blocked-by-local.example"));
        assertEquals(CentralDomainRule.Action.ALLOW, service.evaluateForDevice(phone, "blocked-by-local.example"));
        assertNull(service.evaluateForDevice(tablet, "blocked-by-local.example"));

        // Opposite central rule on a subdomain (user 1 device scope overlap) conflicts and replaces
        CentralDomainRuleView subRule = service.apply(request("sub.blocked-by-local.example",
                CentralDomainRule.Action.BLOCK, false, CentralDomainRule.Scope.DEVICE, "device:1", null, true));
        assertEquals(2, subRule.getRule().getId());
        List<CentralDomainRuleView> rules = service.listRules();
        assertEquals(1, rules.size());
        assertEquals("sub.blocked-by-local.example", rules.get(0).getRule().getDomain());
        assertEquals(1, rules.get(0).getRule().getReplacedRules().size());

        // Device 2 (operating user 1) has a local whitelist counter-rule for BLOCK
        CentralDomainRulePreview localAllow = service.preview(request("sub.blocked-by-local.example",
                CentralDomainRule.Action.BLOCK, false, CentralDomainRule.Scope.DEVICE, "device:2", null, false));
        assertEquals(1, localAllow.getConflicts().size());
        assertEquals(CentralDomainRulePreview.Conflict.Type.LOCAL_ALLOW, localAllow.getConflicts().get(0).getType());
    }

    @Test
    void sameActionOverlapRequiresConfirmationAndDeleteRemovesRule() {
        service.apply(request("example.com", CentralDomainRule.Action.BLOCK, true,
                CentralDomainRule.Scope.DEVICE, "device:1", null, false));
        CentralDomainRulePreview overlap = service.preview(request("sub.example.com", CentralDomainRule.Action.BLOCK, false,
                CentralDomainRule.Scope.DEVICE, "device:1", null, false));
        assertEquals(1, overlap.getConflicts().size());
        assertEquals(CentralDomainRulePreview.Conflict.Type.SAME_ACTION_OVERLAP, overlap.getConflicts().get(0).getType());
        assertTrue(overlap.isRequiresConfirmation());
        assertFalse(overlap.isBlocked());
        assertThrows(ConflictException.class, () -> service.apply(request("sub.example.com", CentralDomainRule.Action.BLOCK, false,
                CentralDomainRule.Scope.DEVICE, "device:1", null, false)));
        CentralDomainRuleView second = service.apply(request("sub.example.com", CentralDomainRule.Action.BLOCK, false,
                CentralDomainRule.Scope.DEVICE, "device:1", null, true));
        assertEquals(2, service.listRules().size());

        CentralDomainRuleView removed = service.delete(second.getRule().getId());
        assertEquals(second.getRule().getId(), removed.getRule().getId());
        assertEquals(1, service.listRules().size());
        assertThrows(NotFoundException.class, () -> service.delete(999));
        assertThrows(NotFoundException.class, () -> service.undo(999));
    }

    @Test
    void precedenceUsesMostSpecificMatchingRuleAndRenormalizesHostnames() {
        List<CentralDomainRuleService.ResolvedRule> rules = new ArrayList<>(List.of(
                new CentralDomainRuleService.ResolvedRule("example.com", CentralDomainRule.Action.BLOCK, true),
                new CentralDomainRuleService.ResolvedRule("sub.example.com", CentralDomainRule.Action.ALLOW, true),
                new CentralDomainRuleService.ResolvedRule("deep.sub.example.com", CentralDomainRule.Action.BLOCK, false)));
        assertEquals(CentralDomainRule.Action.BLOCK, CentralDomainRuleService.evaluate(rules, "other.example.com."));
        assertEquals(CentralDomainRule.Action.ALLOW, CentralDomainRuleService.evaluate(rules, "SUB.Example.com"));
        assertEquals(CentralDomainRule.Action.ALLOW, CentralDomainRuleService.evaluate(rules, "x.sub.example.com"));
        assertEquals(CentralDomainRule.Action.BLOCK, CentralDomainRuleService.evaluate(rules, "deep.sub.example.com"));
        assertNull(CentralDomainRuleService.evaluate(rules, "example.org"));
        assertNull(CentralDomainRuleService.evaluate(Collections.emptyList(), "example.com"));
    }

    @Test
    void deviceAndUserRuleResolutionMatchesDeviceAssignments() {
        service.apply(request("laptop.example", CentralDomainRule.Action.BLOCK, false,
                CentralDomainRule.Scope.DEVICE, "device:1", null, false));
        service.apply(request("alice.example", CentralDomainRule.Action.ALLOW, true,
                CentralDomainRule.Scope.USER, "device:1", 1, false));
        service.apply(request("bob.example", CentralDomainRule.Action.BLOCK, false,
                CentralDomainRule.Scope.USER, "device:3", 2, false));

        assertEquals(CentralDomainRule.Action.BLOCK, service.evaluateForDevice(laptop, "laptop.example"));
        assertNull(service.evaluateForDevice(phone, "laptop.example"));
        assertEquals(CentralDomainRule.Action.ALLOW, service.evaluateForDevice(laptop, "www.alice.example"));
        assertEquals(CentralDomainRule.Action.ALLOW, service.evaluateForDevice(phone, "alice.example"));
        assertNull(service.evaluateForDevice(tablet, "alice.example"));
        assertEquals(CentralDomainRule.Action.BLOCK, service.evaluateForDevice(tablet, "bob.example"));
        assertEquals(CentralDomainRule.Action.ALLOW, service.evaluateForUser(1, "alice.example"));
        assertNull(service.evaluateForUser(1, "laptop.example"));
        assertEquals(CentralDomainRule.Action.ALLOW, service.evaluateForSession("device:2", 1, "alice.example"));
        assertEquals(CentralDomainRule.Action.BLOCK, service.evaluateForSession("unknown", 2, "bob.example"));
        CentralDomainRuleService.ResolvedRule match = service.matchForSession("device:2", 1, "alice.example");
        assertNotNull(match);
        assertEquals("alice.example", match.domain());
        assertEquals(CentralDomainRule.Action.ALLOW, match.action());
        assertEquals(CentralDomainRule.Scope.USER, match.scope());
        assertNotNull(match.id());
        assertNull(service.matchForSession("device:2", 1, "unmatched.example"));
    }

    @Test
    void persistsRulesAcrossServiceRestartAndNotifiesListeners() {
        int[] notified = {0};
        service.addListener(() -> notified[0]++);
        service.apply(request("persisted.example", CentralDomainRule.Action.BLOCK, false,
                CentralDomainRule.Scope.DEVICE, "device:1", null, false));
        assertEquals(1, notified[0]);

        CentralDomainRuleService restarted = new CentralDomainRuleService(dataSource, deviceService, userService, customDomainFilterConfigService);
        assertEquals(1, restarted.listRules().size());
        assertEquals("persisted.example", restarted.listRules().get(0).getRule().getDomain());
        assertEquals(CentralDomainRule.Action.BLOCK, restarted.evaluateForDevice(laptop, "persisted.example"));
    }
}

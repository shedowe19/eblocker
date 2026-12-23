/*
 * Copyright 2026 eBlocker Open Source GmbH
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
package org.eblocker.server.http.backup;

import org.eblocker.crypto.CryptoService;
import org.eblocker.server.common.blocker.Blocker;
import org.eblocker.server.common.blocker.BlockerIdTypeIdCache;
import org.eblocker.server.common.blocker.BlockerService;
import org.eblocker.server.common.blocker.BlockerType;
import org.eblocker.server.common.blocker.BlockerUtils;
import org.eblocker.server.common.blocker.Category;
import org.eblocker.server.common.blocker.TypeId;
import org.eblocker.server.common.data.HttpsShieldDownloadProtectionMode;
import org.eblocker.server.common.data.HttpsShieldMode;
import org.eblocker.server.common.data.backup.BackupWarning;
import org.eblocker.server.common.service.FeatureServicePublisher;
import org.eblocker.server.icap.filter.content.ContentFilterManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.jar.JarInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class BlockersBackupProviderTest extends BackupProviderTestBase {
    private static final String VIRUSTOTAL_KEY = "synthetic-backup-vt-key-123456";

    private BlockersBackupProvider exportProvider, importProvider, exportProviderNoPassword, importProviderNoPassword;
    private BlockerService exportBlockerService, importBlockerService;
    private FeatureServicePublisher exportFeatureService, importFeatureService;
    private ContentFilterManager exportContentFilterManager, importContentFilterManager;
    private Blocker builtinBlocker, userDefinedBlocker, otherBlocker;
    private CryptoService cryptoService;

    @BeforeEach
    void setUp() throws IOException {
        exportBlockerService = Mockito.mock(BlockerService.class);
        importBlockerService = Mockito.mock(BlockerService.class);
        exportFeatureService = Mockito.mock(FeatureServicePublisher.class);
        importFeatureService = Mockito.mock(FeatureServicePublisher.class);
        exportContentFilterManager = Mockito.mock(ContentFilterManager.class);
        importContentFilterManager = Mockito.mock(ContentFilterManager.class);
        BlockerIdTypeIdCache exportIdCache = new BlockerIdTypeIdCache();
        BlockerIdTypeIdCache importIdCache = new BlockerIdTypeIdCache();
        cryptoService = createCryptoService("top secret!!!");
        exportProvider = new BlockersBackupProvider(exportBlockerService, exportIdCache, exportFeatureService, exportContentFilterManager, cryptoService);
        importProvider = new BlockersBackupProvider(importBlockerService, importIdCache, importFeatureService, importContentFilterManager, cryptoService);
        exportProviderNoPassword = new BlockersBackupProvider(
                exportBlockerService, exportIdCache, exportFeatureService, exportContentFilterManager, null);
        importProviderNoPassword = new BlockersBackupProvider(
                importBlockerService, importIdCache, importFeatureService, importContentFilterManager, null);

        builtinBlocker = new Blocker(0, Map.of("en", "Builtin blocker"), null, BlockerType.DOMAIN, Category.ADS, null, true, null, null, null, null, null, null, true, null);
        userDefinedBlocker = new Blocker(1000, Map.of("en", "User-defined blocker"), null, BlockerType.DOMAIN, Category.ADS, null, false, null, "ads.com", null, null, null, null, true, null);
        otherBlocker = new Blocker(1007, Map.of("en", "Other blocker, to be deleted"), null, BlockerType.DOMAIN, Category.ADS, null, false, null, "more-ads.com", null, null, null, null, true, null);
        List<Blocker> exportBlockers = List.of(builtinBlocker, userDefinedBlocker);
        List<Blocker> importBlockers = List.of(builtinBlocker, otherBlocker);

        fillCache(exportIdCache, exportBlockers);
        fillCache(importIdCache, importBlockers);

        Mockito.when(exportBlockerService.getBlockers()).thenReturn(exportBlockers);
        Mockito.when(importBlockerService.getBlockers()).thenReturn(importBlockers);

        Mockito.when(exportFeatureService.getDntHeaderState()).thenReturn(true);
        Mockito.when(exportFeatureService.getHttpsShieldMode()).thenReturn(HttpsShieldMode.STRICT);
        Mockito.when(exportFeatureService.getHttpsShieldMediaAdblockEnabled()).thenReturn(true);
        Mockito.when(exportFeatureService.getHttpsShieldDownloadProtectionMode())
                .thenReturn(HttpsShieldDownloadProtectionMode.STRICT);
        Mockito.when(exportContentFilterManager.getCustomRules()).thenReturn(List.of("example.org##.advertisement"));
        Mockito.when(exportContentFilterManager.isCustomElementHidingEnabled()).thenReturn(true);
    }

    // In production code, BlockerService.getBlockers() fills the cache. Here we must do it "manually":
    private void fillCache(BlockerIdTypeIdCache idCache, List<Blocker> blockers) {
        blockers.forEach(blocker -> idCache.getId(new TypeId(BlockerUtils.mapBlockerType(blocker.getType()), blocker.getId())));
    }

    @Test
    public void testRoundtrip() throws IOException {
        byte[] backup = exportBackup(exportProvider);
        verifyBackup(backup, importProvider);
        importBackup(backup, importProvider);

        Mockito.verify(importBlockerService).createBlockerSynchronously(blockerWithNameOf(userDefinedBlocker));
        Mockito.verify(importBlockerService).updateBlocker(blockerWithNameOf(builtinBlocker));
        Mockito.verify(importBlockerService).deleteBlocker(1007);
        Mockito.verify(importFeatureService).setDntHeaderState(true);
        Mockito.verify(importFeatureService).setHttpsShieldMode(HttpsShieldMode.STRICT);
        Mockito.verify(importFeatureService).setHttpsShieldMediaAdblockEnabled(true);
        Mockito.verify(importFeatureService).setHttpsShieldDownloadProtectionMode(HttpsShieldDownloadProtectionMode.STRICT);
        Mockito.verify(importFeatureService, Mockito.never()).setHttpsShieldVirusTotalApiKey(Mockito.any());
        Mockito.verify(importContentFilterManager, Mockito.times(2)).validateCustomRules(List.of("example.org##.advertisement"));
        Mockito.verify(importContentFilterManager).setCustomRules(List.of("example.org##.advertisement"));
        Mockito.verify(importContentFilterManager).setCustomElementHidingEnabled(true);
    }

    @Test
    public void virusTotalApiKeyIsEncryptedInBackupAndRestoredWithPassword() throws IOException {
        Mockito.when(exportFeatureService.getHttpsShieldVirusTotalApiKey()).thenReturn(VIRUSTOTAL_KEY);

        byte[] backup = exportBackup(exportProvider);
        String entryJson = readEntry(backup, BlockersBackupProvider.BLOCKERS_ENTRY);
        assertFalse(entryJson.contains(VIRUSTOTAL_KEY), "backup must not contain plaintext API key");
        assertTrue(entryJson.contains("\"httpsShieldVirusTotalApiKey\""), "backup must include encrypted key field");

        importBackup(backup, importProvider);

        Mockito.verify(importFeatureService).setHttpsShieldVirusTotalApiKey(VIRUSTOTAL_KEY);
        assertEquals(0, importProvider.getWarnings().size());
    }

    @Test
    public void virusTotalApiKeyIsNotRestoredWithoutPasswordAndProducesWarning() throws IOException {
        Mockito.when(exportFeatureService.getHttpsShieldVirusTotalApiKey()).thenReturn(VIRUSTOTAL_KEY);
        byte[] backup = exportBackup(exportProvider);

        verifyBackup(backup, importProviderNoPassword);
        assertEquals(List.of(new BackupWarning(BackupWarning.Id.NO_PASSWORD_VIRUSTOTAL_API_KEY_NOT_IMPORTED)),
                importProviderNoPassword.getWarnings());
        Mockito.verify(importFeatureService, Mockito.never()).setHttpsShieldVirusTotalApiKey(Mockito.any());

        BlockersBackupProvider freshImportProviderNoPassword = new BlockersBackupProvider(
                importBlockerService, new BlockerIdTypeIdCache(), importFeatureService, importContentFilterManager, null);
        importBackup(backup, freshImportProviderNoPassword);
        assertEquals(List.of(new BackupWarning(BackupWarning.Id.NO_PASSWORD_VIRUSTOTAL_API_KEY_NOT_IMPORTED)),
                freshImportProviderNoPassword.getWarnings());
        Mockito.verify(importFeatureService, Mockito.never()).setHttpsShieldVirusTotalApiKey(Mockito.any());
        Mockito.verify(importFeatureService).setHttpsShieldMode(HttpsShieldMode.STRICT);
    }

    @Test
    public void backupWithoutVirusTotalKeyDoesNotWritePlaintextOrOverwriteTargetKey() throws IOException {
        Mockito.when(exportFeatureService.getHttpsShieldVirusTotalApiKey()).thenReturn(VIRUSTOTAL_KEY);
        byte[] backupWithoutCrypto = exportBackup(exportProviderNoPassword);
        String entryJson = readEntry(backupWithoutCrypto, BlockersBackupProvider.BLOCKERS_ENTRY);
        assertFalse(entryJson.contains(VIRUSTOTAL_KEY));
        assertTrue(entryJson.contains("\"httpsShieldVirusTotalApiKey\":null"));

        importBackup(backupWithoutCrypto, importProvider);
        Mockito.verify(importFeatureService, Mockito.never()).setHttpsShieldVirusTotalApiKey(Mockito.any());
        assertEquals(0, importProvider.getWarnings().size());
    }

    private String readEntry(byte[] backup, String name) throws IOException {
        try (JarInputStream jarStream = new JarInputStream(new ByteArrayInputStream(backup))) {
            assertEquals(name, jarStream.getNextJarEntry().getName());
            return new String(jarStream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private Blocker blockerWithNameOf(Blocker blocker) {
        return Mockito.argThat(b -> blocker.getName().equals(b.getName()));
    }
}

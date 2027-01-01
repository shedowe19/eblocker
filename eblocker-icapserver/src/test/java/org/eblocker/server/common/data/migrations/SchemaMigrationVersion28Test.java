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
package org.eblocker.server.common.data.migrations;

import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.UserProfileModule;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.time.DayOfWeek;
import java.util.Collections;

public class SchemaMigrationVersion28Test {

    private DataSource dataSource;
    private SchemaMigrationVersion28 migration;

    @BeforeEach
    public void setUp() {
        dataSource = Mockito.mock(DataSource.class);
        migration = new SchemaMigrationVersion28(dataSource);
    }

    @Test
    public void getSourceVersion() {
        Assertions.assertEquals("27", migration.getSourceVersion());
    }

    @Test
    public void getTargetVersion() {
        Assertions.assertEquals("28", migration.getTargetVersion());
    }

    @Test
    public void idsRemainStableForExistingDevices() {
        // Existing devices reference both IDs; relabelling must not renumber them.
        Assertions.assertEquals(7, DefaultEntities.PARENTAL_CONTROL_FRAG_FINN_PROFILE_ID);
        Assertions.assertEquals(10, DefaultEntities.PARENTAL_CONTROL_FILTER_LIST_FRAG_FINN);
    }

    @Test
    public void migrate() {
        migration.migrate();

        ArgumentCaptor<UserProfileModule> profileCaptor = ArgumentCaptor.forClass(UserProfileModule.class);
        Mockito.verify(dataSource).save(profileCaptor.capture(), Mockito.eq(DefaultEntities.PARENTAL_CONTROL_FRAG_FINN_PROFILE_ID));
        Assertions.assertEquals(Integer.valueOf(DefaultEntities.PARENTAL_CONTROL_FRAG_FINN_PROFILE_ID), profileCaptor.getValue().getId());
        Assertions.assertNull(profileCaptor.getValue().getName());
        Assertions.assertNull(profileCaptor.getValue().getDescription());
        Assertions.assertEquals(DefaultEntities.PARENTAL_CONTROL_FRAG_FINN_PROFILE_NAME_KEY, profileCaptor.getValue().getNameKey());
        Assertions.assertEquals(DefaultEntities.PARENTAL_CONTROL_FRAG_FINN_PROFILE_DESCRIPTION_KEY, profileCaptor.getValue().getDescriptionKey());
        Assertions.assertEquals(UserProfileModule.InternetAccessRestrictionMode.WHITELIST, profileCaptor.getValue().getInternetAccessRestrictionMode());
        Assertions.assertEquals(Collections.singleton(DefaultEntities.PARENTAL_CONTROL_FILTER_LIST_FRAG_FINN), profileCaptor.getValue().getAccessibleSitesPackages());
        Assertions.assertEquals(Collections.emptySet(), profileCaptor.getValue().getInaccessibleSitesPackages());
        Assertions.assertEquals(Collections.emptySet(), profileCaptor.getValue().getInternetAccessContingents());
        Assertions.assertEquals(Integer.valueOf(120), profileCaptor.getValue().getMaxUsageTimeByDay().get(DayOfWeek.MONDAY));
        Assertions.assertEquals(Integer.valueOf(120), profileCaptor.getValue().getMaxUsageTimeByDay().get(DayOfWeek.TUESDAY));
        Assertions.assertEquals(Integer.valueOf(120), profileCaptor.getValue().getMaxUsageTimeByDay().get(DayOfWeek.WEDNESDAY));
        Assertions.assertEquals(Integer.valueOf(120), profileCaptor.getValue().getMaxUsageTimeByDay().get(DayOfWeek.THURSDAY));
        Assertions.assertEquals(Integer.valueOf(120), profileCaptor.getValue().getMaxUsageTimeByDay().get(DayOfWeek.FRIDAY));
        Assertions.assertEquals(Integer.valueOf(120), profileCaptor.getValue().getMaxUsageTimeByDay().get(DayOfWeek.SATURDAY));
        Assertions.assertEquals(Integer.valueOf(120), profileCaptor.getValue().getMaxUsageTimeByDay().get(DayOfWeek.SUNDAY));
        Assertions.assertFalse(profileCaptor.getValue().isStandard());
        Assertions.assertTrue(profileCaptor.getValue().isBuiltin());
        Assertions.assertTrue(profileCaptor.getValue().isControlmodeMaxUsage());
        Assertions.assertFalse(profileCaptor.getValue().isControlmodeTime());
        Assertions.assertTrue(profileCaptor.getValue().isControlmodeUrls());

        Mockito.verify(dataSource).setVersion("28");
    }
}

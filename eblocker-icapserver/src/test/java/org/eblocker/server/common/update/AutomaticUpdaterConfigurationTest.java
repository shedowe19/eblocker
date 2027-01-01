package org.eblocker.server.common.update;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.strategicgains.syntaxe.ValidationEngine;
import org.eblocker.server.http.web.serialization.JsonHttpSerializer;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class AutomaticUpdaterConfigurationTest {

    @Test
    public void defaultsApplyWhenQuietSettingsAreOmitted() throws IOException {
        String json = "{\"beginHour\":2,\"beginMin\":30,\"endHour\":4,\"endMin\":30}";
        AutomaticUpdaterConfiguration config = new JsonHttpSerializer().deserialize(json, AutomaticUpdaterConfiguration.class);

        assertEquals(2, config.getBeginHour());
        assertEquals(30, config.getBeginMin());
        assertEquals(4, config.getEndHour());
        assertEquals(30, config.getEndMin());
        assertEquals(true, config.isQuietUpdateEnabled());
        assertEquals(900, config.getQuietUpdateMaxWait());
        assertEquals(30, config.getQuietUpdateWindow());
        assertEquals(5, config.getQuietUpdateInterval());
        assertEquals(8, config.getQuietUpdateThresholdKib());
        assertFalse(config.hasExplicitQuietSettings());
        assertTrue(config.toJSONString().equals("{\"beginHour\":2,\"beginMin\":30,\"endHour\":4,\"endMin\":30}"));
        assertTrue(ValidationEngine.validate(config).isEmpty());
    }

    @Test
    public void parsesAndRoundTripsExplicitQuietSettings() throws IOException {
        String json = "{\"beginHour\":1,\"beginMin\":0,\"endHour\":2,\"endMin\":0,"
                + "\"quietUpdateEnabled\":false,\"quietUpdateMaxWait\":600,"
                + "\"quietUpdateWindow\":45,\"quietUpdateInterval\":6,\"quietUpdateThresholdKib\":12}";
        AutomaticUpdaterConfiguration config = new JsonHttpSerializer().deserialize(json, AutomaticUpdaterConfiguration.class);

        assertTrue(config.hasExplicitQuietSettings());
        assertFalse(config.isQuietUpdateEnabled());
        assertEquals(600, config.getQuietUpdateMaxWait());
        assertEquals(45, config.getQuietUpdateWindow());
        assertEquals(6, config.getQuietUpdateInterval());
        assertEquals(12, config.getQuietUpdateThresholdKib());
        assertTrue(ValidationEngine.validate(config).isEmpty());

        String stored = config.toJSONString();
        assertTrue(stored.contains("\"quietUpdateEnabled\":false"));
        assertTrue(stored.contains("\"quietUpdateMaxWait\":600"));
        AutomaticUpdaterConfiguration reloaded = new ObjectMapper().readValue(stored, AutomaticUpdaterConfiguration.class);
        assertTrue(reloaded.hasExplicitQuietSettings());
        assertFalse(reloaded.isQuietUpdateEnabled());
        assertEquals(600, reloaded.getQuietUpdateMaxWait());
        assertEquals(45, reloaded.getQuietUpdateWindow());
        assertEquals(6, reloaded.getQuietUpdateInterval());
        assertEquals(12, reloaded.getQuietUpdateThresholdKib());
        assertEquals(1, reloaded.getBeginHour());
    }

    @Test
    public void rejectsOutOfRangeQuietSettings() {
        assertInvalid(config -> config.setQuietUpdateMaxWait(0));
        assertInvalid(config -> config.setQuietUpdateMaxWait(86401));
        assertInvalid(config -> config.setQuietUpdateWindow(0));
        assertInvalid(config -> config.setQuietUpdateWindow(86401));
        assertInvalid(config -> config.setQuietUpdateInterval(0));
        assertInvalid(config -> config.setQuietUpdateInterval(86401));
        assertInvalid(config -> config.setQuietUpdateThresholdKib(0));
        assertInvalid(config -> config.setQuietUpdateThresholdKib(86401));
    }

    @Test
    public void copyMissingQuietSettingsPreservesOmittedValues() {
        AutomaticUpdaterConfiguration existing = new AutomaticUpdaterConfiguration();
        existing.setBeginHour(2);
        existing.setBeginMin(30);
        existing.setEndHour(4);
        existing.setEndMin(30);
        existing.setQuietUpdateEnabled(false);
        existing.setQuietUpdateMaxWait(600);

        AutomaticUpdaterConfiguration partial = new AutomaticUpdaterConfiguration();
        partial.setBeginHour(3);
        partial.setBeginMin(0);
        partial.setEndHour(5);
        partial.setEndMin(0);
        partial.copyMissingQuietSettingsFrom(existing);

        assertTrue(partial.hasExplicitQuietSettings());
        assertFalse(partial.isQuietUpdateEnabled());
        assertEquals(600, partial.getQuietUpdateMaxWait());
        assertEquals(30, partial.getQuietUpdateWindow());
        assertEquals(5, partial.getQuietUpdateInterval());
        assertEquals(8, partial.getQuietUpdateThresholdKib());
        assertEquals(3, partial.getBeginHour());

        AutomaticUpdaterConfiguration emptyExisting = new AutomaticUpdaterConfiguration();
        AutomaticUpdaterConfiguration fresh = new AutomaticUpdaterConfiguration();
        fresh.copyMissingQuietSettingsFrom(emptyExisting);
        assertFalse(fresh.hasExplicitQuietSettings());
        fresh.copyMissingQuietSettingsFrom(null);
        assertFalse(fresh.hasExplicitQuietSettings());
    }

    private void assertInvalid(java.util.function.Consumer<AutomaticUpdaterConfiguration> mutator) {
        AutomaticUpdaterConfiguration config = new AutomaticUpdaterConfiguration();
        config.setBeginHour(2);
        config.setBeginMin(30);
        config.setEndHour(4);
        config.setEndMin(30);
        mutator.accept(config);
        assertFalse(ValidationEngine.validate(config).isEmpty());
    }
}

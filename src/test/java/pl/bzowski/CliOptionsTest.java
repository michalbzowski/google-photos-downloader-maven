package pl.bzowski;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CliOptionsTest {

    @Test
    void parsesPositionalDownloadDir() {
        CliOptions o = CliOptions.parse(new String[]{"downloads"});
        assertEquals("downloads".replace("/", "/"), "downloads", o.downloadDir().getFileName().toString());
        assertFalse(o.archive());
        assertNull(o.headlessOverride());
    }

    @Test
    void parsesArchiveFlag() {
        CliOptions o = CliOptions.parse(new String[]{"--archive"});
        assertTrue(o.archive());
        assertNull(o.downloadDir());
    }

    @Test
    void parsesArchivePlusDirAndConfig() {
        CliOptions o = CliOptions.parse(new String[]{"zrobki", "--archive", "--config", "k.json", "--headless"});
        assertEquals("zrobki", o.downloadDir().getFileName().toString());
        assertTrue(o.archive());
        assertEquals("k.json", o.configPath().getFileName().toString());
        assertTrue(Boolean.TRUE.equals(o.headlessOverride()));
    }

    @Test
    void parsesInlineConfigValue() {
        CliOptions o = CliOptions.parse(new String[]{"--config=abc/def.json"});
        assertEquals("def.json", o.configPath().getFileName().toString());
    }

    @Test
    void helpFlagIsSet() {
        assertTrue(CliOptions.parse(new String[]{"-h"}).help());
    }

    @Test
    void headlessFalseIsAccepted() {
        CliOptions o = CliOptions.parse(new String[]{"--headless=false"});
        assertEquals(Boolean.FALSE, o.headlessOverride());
    }

    @Test
    void bareHeadlessMeansTrue() {
        assertTrue(Boolean.TRUE.equals(CliOptions.parse(new String[]{"--headless"}).headlessOverride()));
    }

    @Test
    void headlessGarbageRejected() {
        assertThrows(ConfigException.class, () -> CliOptions.parse(new String[]{"--headless=możeby"}));
    }

    @Test
    void unknownOptionThrowsConfigException() {
        ConfigException ex = assertThrows(ConfigException.class, () -> CliOptions.parse(new String[]{"--fancy"}));
        assertTrue(ex.getMessage().contains("--fancy"));
    }

    @Test
    void twoPositionalsRejected() {
        assertThrows(ConfigException.class, () -> CliOptions.parse(new String[]{"a", "b"}));
    }

    @Test
    void configWithoutValueRejected() {
        assertThrows(ConfigException.class, () -> CliOptions.parse(new String[]{"--config"}));
    }
}

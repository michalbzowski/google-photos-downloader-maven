package pl.bzowski;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class ConfigTest {

    @TempDir
    Path tmp;

    private Path write(String name, String json) throws Exception {
        Path p = tmp.resolve(name);
        Files.writeString(p, json);
        return p;
    }

    @Test
    void loadsFullConfigAndAppliesDefaults() throws Exception {
        Path p = write("app.json", """
                {
                  "browser": {"headless": true, "userDataDir": "/tmp/cp"},
                  "downloads": {"path": "D"},
                  "google": {"email": "a@b.c", "appPassword": "abcdefghijklmnop"},
                  "photoprism": {"baseUrl": "https://pp.example", "username": "u", "password": "s"},
                  "n8n": {"webhookUrl": ""},
                  "timeouts": {"downloadMaxSeconds": 123},
                  "limits": {"maxPhotosPerRun": 7}
                }
                """);
        Config c = Config.load(p);
        assertTrue(c.headless());
        assertEquals("/tmp/cp", c.userDataDir());
        assertEquals("a@b.c", c.googleEmail());
        assertEquals("abcdefghijklmnop", c.googleAppPassword());
        assertTrue(c.hasPhotoPrism());
        assertEquals("pp.example", c.photoprismBaseUrl().replaceFirst("https://", ""));
        assertNull(c.n8nWebhookUrl()); // pusty = wyłączony
        assertEquals(123L, c.downloadMaxSeconds());
        assertEquals(60L, c.downloadStartSeconds());   // domyślne
        assertEquals(20L, c.actionWaitSeconds());      // domyślne
        assertEquals(7L, c.maxPhotosPerRun());
    }

    @Test
    void missingFileGivesActionableError() {
        ConfigException ex = assertThrows(ConfigException.class, () -> Config.load(tmp.resolve("brak.json")));
        assertTrue(ex.getMessage().contains("application.example.json"));
    }

    @Test
    void invalidJsonThrowsConfigException() throws Exception {
        Path p = write("bad.json", "{ this is not json ");
        assertThrows(ConfigException.class, () -> Config.load(p));
    }

    @Test
    void negativeTimeoutFallsBackToDefault() throws Exception {
        Path p = write("neg.json", """
                {"timeouts": {"downloadStartSeconds": -5}, "limits": {"maxPhotosPerRun": 0}}
                """);
        Config c = Config.load(p);
        assertEquals(60L, c.downloadStartSeconds());
        assertEquals(10000L, c.maxPhotosPerRun());
    }

    @Test
    void archiveModeRequiresFullPhotoPrism() throws Exception {
        Path p = write("pp.json", """
                {"photoprism": {"baseUrl": "https://pp.example"}}
                """);
        Config c = Config.load(p);
        assertThrows(ConfigException.class, () -> c.validate(true, null));
    }

    @Test
    void archiveModeOkWithFullCredentials() throws Exception {
        Path p = write("pp2.json", """
                {"photoprism": {"baseUrl": "https://pp.example", "username": "u", "password": "s"}}
                """);
        Config c = Config.load(p);
        assertDoesNotThrow(() -> c.validate(true, null));
    }

    @Test
    void photoprismUrlMustBeHttp() throws Exception {
        Path p = write("pp3.json", """
                {"photoprism": {"baseUrl": "pp.example", "username": "u", "password": "s"}}
                """);
        Config c = Config.load(p);
        assertFalse(c.hasPhotoPrism());
    }

    @Test
    void downloadModeRequiresDirectory() throws Exception {
        Path p = write("dl.json", "{}");
        assertThrows(ConfigException.class, () -> Config.load(p).validate(false, null));
    }

    @Test
    void positionalArgOverridesConfigPath() throws Exception {
        Path p = write("dl2.json", """
                {"downloads": {"path": "configdir"}}
                """);
        Config c = Config.load(p);
        assertTrue(c.resolveDownloadDir("pozycyjny").toString().endsWith("pozycyjny"));
        assertTrue(c.resolveDownloadDir(null).toString().endsWith("configdir"));
    }
}

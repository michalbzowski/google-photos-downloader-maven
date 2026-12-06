package pl.bzowski;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Ręczny smoke-test: realny boot headless Chromia z naszymi opcjami sesji.
 * Odsłonięty flagą GP_BROWSER_SMOKE=1 (nie rusz w CI bez przeglądarki).
 */
@Tag("browser")
class BrowserSessionSmokeTest {

    /** Enable: env GP_BROWSER_SMOKE=1|true OR system property GP_BROWSER_SMOKE=true. */
    public static boolean isAvailable() {
        String e = System.getenv("GP_BROWSER_SMOKE");
        if (e != null && ("1".equals(e) || "true".equalsIgnoreCase(e))) {
            return true;
        }
        return Boolean.parseBoolean(System.getProperty("GP_BROWSER_SMOKE", ""));
    }

    @TempDir
    Path tmp;

    @Test
    void bootsChromiumHeadlessAndLoadsPage() throws Exception {
        // znajdź binarkę Chromium w środowisku testowym
        String binary = Optional.ofNullable(System.getenv("GP_CHROME_BINARY"))
                .orElse("/usr/bin/chromium-browser");
        if (!new java.io.File(binary).exists()) {
            return; // brak browera — przeskocz, nie rób błędu
        }

        Assumptions.assumeTrue(isAvailable(), "GP_BROWSER_SMOKE nie ustawione — pomijam boot browera");

        Path cfgFile = tmp.resolve("config.json");
        Files.writeString(cfgFile, """
                {
                  "browser": {"headless": true, "binaryPath": "%s", "userDataDir": "%s"},
                  "downloads": {"path": "%s"}
                }
                """.formatted(binary.replace("\\", "/"), tmp.toString().replace("\\", "/"), tmp.resolve("dl")));

        Config cfg = Config.load(cfgFile);
        try (BrowserSession session = BrowserSession.open(cfg, null, tmp.resolve("dl"))) {
            var driver = session.driver();
            driver.get("data:text/html,<title>smoke</title><h1>ok-smoke</h1>");
            assertEquals("ok-smoke", driver.findElement(org.openqa.selenium.By.tagName("h1")).getText());
        }
    }
}

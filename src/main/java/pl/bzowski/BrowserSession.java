package pl.bzowski;

import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.chrome.ChromeDriver;
import org.openqa.selenium.chrome.ChromeOptions;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

/**
 * Sesja przeglądarki: buduje Chrome z lokalnych ustawień i dba o czyste zamknięcie.
 * Używa AUTOREZERYWOWANEGO profilu (browser.userDataDir), więc sesja logowania Google
 * przetrwa między uruchomieniami — kluczowe dla długich przebiegów.
 */
public final class BrowserSession implements AutoCloseable {

    private final WebDriver driver;

    private BrowserSession(WebDriver driver) {
        this.driver = driver;
    }

    public static BrowserSession open(Config cfg, Boolean headlessOverride, Path downloadDir) {
        boolean headless = headlessOverride != null ? headlessOverride : cfg.headless();

        ChromeOptions options = new ChromeOptions();
        options.addArguments("--no-sandbox");
        options.addArguments("--disable-dev-shm-usage");
        options.addArguments("--disable-blink-features=AutomationControlled");
        if (headless) {
            options.addArguments("--headless=new");
            options.addArguments("--window-size=1600,1000");
            options.addArguments("--hide-scrollbars");
        } else {
            options.addArguments("--window-size=1600,1000");
        }

        String binary = cfg.binaryPath();
        if (binary != null) {
            // Jawna ścieżka do Chromium/Chrome — ważne gdy autodetekcja nie znajdzie binarki.
            options.setBinary(new java.io.File(binary));
        }
        options.addArguments("--user-agent=" + cfg.userAgent());

        Path profileDir = Path.of(cfg.userDataDir()).toAbsolutePath().normalize();
        ensureDirectory(profileDir, "katalog profilu");
        options.addArguments("--user-data-dir=" + profileDir.toString());

        // Katalog pobierania — w trybie --archive może być pusty (Chrome dostanie tymczasowy).
        Map<String, Object> prefs = new HashMap<>();
        Path dlDir = downloadDir;
        if (dlDir == null) {
            try {
                dlDir = Files.createTempDirectory("google-photos-downloader");
            } catch (Exception e) {
                throw new ConfigException("Nie da się utworzyć katalogu tymczasowego dla pobierania", e);
            }
        } else {
            ensureDirectory(Path.of(dlDir.toAbsolutePath().normalize().toString()), "katalog pobierania");
        }
        prefs.put("download.default_directory", dlDir.toString());
        options.setExperimentalOption("prefs", prefs);

        WebDriver created;
        try {
            created = new ChromeDriver(options);
        } catch (Exception e) {
            throw new ConfigException(
                    "Nie udało się uruchomić przeglądarki. Sprawdź browser.binaryPath oraz czy chromedriver pasuje do wersji Chromium.\nDział: " + e.getMessage(), e);
        }

        // Usuń odcisk "webdriver" — Google aktywnie go zwalcza.
        ((JavascriptExecutor) created).executeScript("Object.defineProperty(navigator, 'webdriver', {get: () => undefined});");

        created.manage().timeouts()
                .implicitlyWait(Duration.ZERO)       // tylko jawne czekania — przewidywalność
                .pageLoadTimeout(Duration.ofSeconds(60))
                .scriptTimeout(Duration.ofSeconds(30));
        return new BrowserSession(created);
    }

    public WebDriver driver() {
        return driver;
    }

    @Override
    public void close() {
        try {
            driver.quit();
        } catch (Exception e) {
            Log.warn("Błąd przy zamykaniu przeglądarki: " + e.getMessage());
        }
    }
    /** Katalog musi istnieć jako KATALOG: nie ma → tworzymy; jest katalog → pomijamy;
     *  jest plik → czytelny błąd z rozmiarem, bo dalej nie pójdziemy (mkdir pada ENOTUP/EEXIST). */
    static void ensureDirectory(Path dir, String what) {
        try {
            if (Files.exists(dir)) {
                if (!Files.isDirectory(dir)) {
                    long size;
                    try { size = Files.size(dir); } catch (Exception ex) { size = -1; }
                    throw new ConfigException(what + " '" + dir
                            + "' jest PLIKIEM, nie katalogiem"
                            + (size >= 0 ? " (rozmiar: " + (size / 1_000_000) + " MB)" : "")
                            + " — usuń ten plik albo zmień ścieżkę w configu");
                }
                return;
            }
            Files.createDirectories(dir);
        } catch (ConfigException e) {
            throw e;
        } catch (Exception e) {
            throw new ConfigException(what + " '" + dir + "': " + e.getMessage(), e);
        }
    }
}

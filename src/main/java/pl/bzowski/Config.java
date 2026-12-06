package pl.bzowski;

import com.google.gson.Gson;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Lokalna, gitignorowana konfiguracja aplikacji.
 * Schema: config/application.example.json (klucz = nazwa pola).
 */
public final class Config {

    public static final String DEFAULT_PATH = Path.of("config", "application.json").toString();

    /** Domyślny user agent — pełny łańcuch desktopowego Chrome (chroni headless przed oznakami botów). */
    private static final String DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36";

    // ---- grupy zmapowane 1:1 na plik JSON ----

    public static final class Google {
        public String email;
        public String appPassword;
    }

    public static final class PhotoPrismCfg {
        public String baseUrl;
        public String username;
        public String password;
    }

    public static final class N8n {
        public String webhookUrl;
    }

    public static final class Browser {
        public boolean headless = false;
        public String binaryPath;
        public String userDataDir = "./chrome-profile";
        public String userAgent;
    }

    public static final class Downloads {
        public String path;
    }

    public static final class Login {
        public Integer twoFactorTimeoutSeconds;
    }

    public static final class Timeouts {
        public Integer actionWaitSeconds;
        public Integer downloadStartSeconds;
        public Integer downloadMaxSeconds;
    }

    public static final class Limits {
        public Long maxPhotosPerRun;
    }

    // ---- pola (Gson deserializuje je prosto) ----

    private Google google;
    private PhotoPrismCfg photoprism;
    private N8n n8n;
    private Browser browser;
    private Downloads downloads;
    private Timeouts timeouts;
    private Limits limits;
    private Login login;

    private Config() {
    }

    /** Ładuje konfigurację z pliku; brak pliku lub błędny JSON dają czytelny ConfigException. */
    public static Config load(Path file) {
        Path f = (file == null) ? Path.of(DEFAULT_PATH).toAbsolutePath() : file.toAbsolutePath();
        if (!Files.isRegularFile(f)) {
            throw new ConfigException("Brak pliku konfiguracji: " + f
                    + "\nSkopiuj config/application.example.json do tego miejsca i uzupełnij wartości.");
        }
        String json;
        try {
            json = Files.readString(f);
        } catch (IOException e) {
            throw new ConfigException("Nie można odczytać konfiguracji: " + f, e);
        }
        Gson gson = new Gson();
        Config cfg;
        try {
            cfg = gson.fromJson(json, Config.class);
        } catch (Exception e) {
            throw new ConfigException("Błędny JSON w konfiguracji (" + f + "): " + e.getMessage(), e);
        }
        if (cfg == null) {
            throw new ConfigException("Pusta konfiguracja: " + f);
        }
        if (cfg.browser == null) cfg.browser = new Browser();
        if (cfg.downloads == null) cfg.downloads = new Downloads();
        return cfg;
    }

    // ---- dostępy z domyślnymi wartości ----

    public String googleEmail() {
        return blankToNull(google == null ? null : google.email);
    }

    public String googleAppPassword() {
        return blankToNull(google == null ? null : google.appPassword);
    }

    public boolean hasPhotoPrism() {
        return photoprism != null
                && isHttpUrl(photoprism.baseUrl)
                && !blank(photoprism.username)
                && !blank(photoprism.password);
    }

    public String photoprismBaseUrl() {
        return blankToNull(photoprism == null ? null : photoprism.baseUrl);
    }

    public String photoprismUsername() {
        return blankToNull(photoprism == null ? null : photoprism.username);
    }

    public String photoprismPassword() {
        return blankToNull(photoprism == null ? null : photoprism.password);
    }

    public String n8nWebhookUrl() {
        return blankToNull(n8n == null ? null : n8n.webhookUrl);
    }

    public boolean headless() {
        return browser.headless;
    }

    public String binaryPath() {
        return blankToNull(browser.binaryPath);
    }

    public String userDataDir() {
        String d = blankToNull(browser.userDataDir);
        return d != null ? d : "./chrome-profile";
    }

    public String userAgent() {
        String ua = blankToNull(browser.userAgent);
        return ua != null ? ua : DEFAULT_USER_AGENT;
    }

    public String downloadsPath() {
        return blankToNull(downloads.path);
    }

    /** Katalog pobierania: argument pozycyjny ma pierwszeństwo nad settings. */
    public Path resolveDownloadDir(String positionalArg) {
        if (!blank(positionalArg)) {
            return Path.of(positionalArg).toAbsolutePath().normalize();
        }
        String p = downloadsPath();
        if (p != null) {
            return Path.of(p).toAbsolutePath().normalize();
        }
        return null;
    }

    public long actionWaitSeconds() {
        return pick(timeoutOf(timeouts == null ? null : timeouts.actionWaitSeconds), 20L, 600L);
    }

    public long downloadStartSeconds() {
        return pick(timeoutOf(timeouts == null ? null : timeouts.downloadStartSeconds), 60L, 3600L);
    }

    public long downloadMaxSeconds() {
        return pick(timeoutOf(timeouts == null ? null : timeouts.downloadMaxSeconds), 1800L, 86400L);
    }

    /** Czekanie na drugi czynnik logowania (2FA): domyślnie 240 s, maks 3600 s. */
    public long twoFactorTimeoutSeconds() {
        return pick(timeoutOf(login == null ? null : login.twoFactorTimeoutSeconds), 240L, 3600L);
    }

    public long maxPhotosPerRun() {
        Long v = limits == null ? null : limits.maxPhotosPerRun;
        return (v == null || v <= 0) ? 10000L : Math.min(v, 5_000_000L);
    }

    // ---- walidacja pod tryb pracy ----

    /** Rzuca ConfigException z konkretną poradą, jeśli brakuje czegoś do danego trybu. */
    public void validate(boolean archiveMode, String positionalDownloadDir) {
        if (archiveMode) {
            if (!hasPhotoPrism()) {
                throw new ConfigException(
                        "tryb --archive wymaga w konfiguracji: photoprism.baseUrl (http/https://...), "
                                + "photoprism.username i photoprism.password.");
            }
        } else {
            if (resolveDownloadDir(positionalDownloadDir) == null) {
                throw new ConfigException(
                        "tryb pobierania wymaga katalogu: podaj argument pozycyjny (np. \"downloads\") "
                                + "albo uzupełnij downloads.path w config/application.json.");
            }
        }
    }

    // ---- pomocnicze ----

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static boolean isHttpUrl(String url) {
        if (url == null) return false;
        String u = url.trim().toLowerCase();
        return u.startsWith("http://") || u.startsWith("https://");
    }

    private static long pick(Object value, long def, long max) {
        if (value instanceof Integer i) {
            long v = i.longValue();
            if (v > 0) return Math.min(v, max);
        } else if (value instanceof Long l) {
            long v = l.longValue();
            if (v > 0) return Math.min(v, max);
        }
        return def;
    }

    private static Integer timeoutOf(Integer v) {
        return v;
    }
}

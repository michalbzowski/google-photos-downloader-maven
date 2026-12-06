package pl.bzowski;

import com.google.gson.JsonArray;

import java.nio.file.Path;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * Klient PhotoPrism API v1 — logowanie (token sesji) + check istnienia zdjęcia po nazwie.
 * Założenie bezpieczeństwa: jakikolwiek niedojednoznaczny stan (błąd sieci, http, format)
 * rzuca PhotoPrismUnavailableException — wtedy zdjęcie NIE jest oznaczane jako "istniejące".
 */
public final class PhotoPrism {

    private final String baseUrl;
    private final String username;
    private final String password;
    private final HttpClient http;
    private volatile String token;

    public PhotoPrism(String baseUrl, String username, String password) {
        if (baseUrl == null || baseUrl.isBlank() || username == null || password == null) {
            throw new ConfigException("PhotoPrism wymaga baseUrl, username i password w konfiguracji.");
        }
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.username = username;
        this.password = password;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();
    }

    /**
     * Czy plik o nazwie "filename" istnieje w PhotoPrism?
     *
     * @throws PhotoPrismUnavailableException gdy API jest niedostępne albo niejasne
     */
    public boolean photoExists(String filename) {
        String query = "name:" + quote(filename);
        String url = baseUrl + "/api/v1/photos?count=1&q=" + URLEncoder.encode(query, StandardCharsets.UTF_8);
        for (int attempt = 0; attempt < 2; attempt++) {
            ensureToken();
            try {
                HttpResponse<String> response = http.send(get(url), HttpResponse.BodyHandlers.ofString());
                int status = response.statusCode();
                if (status == 401) {
                    // token wygasł — odśwież i spróbuj jeszcze raz
                    Log.warn("PhotoPrism: sesja wygasła (401), loguję się ponownie");
                    this.token = null;
                    continue;
                }
                if (status != 200) {
                    throw new PhotoPrismUnavailableException(
                            "PhotoPrism zwróciło HTTP " + status + " dla zdjęcia [" + filename + "] — stan nieznany, pomijam.");
                }
                return parseExists(response.body(), filename);
            } catch (PhotoPrismUnavailableException e) {
                throw e;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new PhotoPrismUnavailableException("Zapytanie do PhotoPrism przerwane", e);
            } catch (Exception e) {
                throw new PhotoPrismUnavailableException(
                        "Zapytanie do PhotoPrism nie powiodło się: " + e.getMessage(), e);
            }
        }
        throw new PhotoPrismUnavailableException("PhotoPrism: 2× HTTP 401 — problem z tożsamością/kredensialami?");
    }

    private boolean parseExists(String body, String filename) {
        if (body == null || body.isBlank()) {
            throw new PhotoPrismUnavailableException("PhotoPrism: pusta odpowiedź dla [" + filename + "]");
        }
        try {
            JsonArray items = JsonParser.parseString(body).getAsJsonArray();
            return !items.isEmpty();
        } catch (Exception e) {
            // np. obiekt błędowy zamiast tablicy — stan niejasny, nie wolno tego czytać jako "brak zdjęcia"
            throw new PhotoPrismUnavailableException(
                    "PhotoPrism: nieoczekiwany format odpowiedzi dla [" + filename + "] — stan nieznany, pomijam.", e);
        }
    }

    private HttpRequest get(String url) {
        return HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("Authorization", "Bearer " + token)
                .header("Accept", "application/json")
                .timeout(Duration.ofSeconds(30))
                .GET()
                .build();
    }

    private synchronized void ensureToken() {
        if (token != null) {
            return;
        }
        JsonObject payload = new JsonObject();
        payload.addProperty("username", username);
        payload.addProperty("password", password);
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/api/v1/session"))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .timeout(Duration.ofSeconds(30))
                .POST(HttpRequest.BodyPublishers.ofString(payload.toString()))
                .build();
        try {
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new PhotoPrismUnavailableException(
                        "Logowanie do PhotoPrism nie powiodło się (HTTP " + response.statusCode() + ")");
            }
            JsonObject json = JsonParser.parseString(response.body()).getAsJsonObject();
            token = json.get("id").getAsString(); // nie wypisujemy tokenu do logu
            Log.inf("Połączono z PhotoPrism (" + baseUrl + ")");
        } catch (PhotoPrismUnavailableException e) {
            throw e;
        } catch (Exception e) {
            throw new PhotoPrismUnavailableException("Logowanie do PhotoPrism nie powiodło się: " + e.getMessage(), e);
        }
    }

    private static String quote(String name) {
        return "\"" + name.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    /**
     * Służebne wejście: PhotoPrism <config.json> <nazwa_zdjęcia>.
     * Wyświetla TAK/NIE; kod wyjścia 0=tak, 1=nie, 3=nie wiadomo (błąd API).
     */
    public static void main(String[] args) {
        if (args.length != 2) {
            System.err.println("Służbne: PhotoPrism <config.json> <nazwa_zdjęcia>");
            System.exit(4);
        }
        try {
            Config cfg = Config.load(Path.of(args[0]));
            if (!cfg.hasPhotoPrism()) {
                System.err.println("Konfiguracja nie zawiera pełnych danych PhotoPrism.");
                System.exit(4);
            }
            boolean exists = new PhotoPrism(cfg.photoprismBaseUrl(), cfg.photoprismUsername(), cfg.photoprismPassword())
                    .photoExists(args[1]);
            System.out.println((exists ? "TAK" : "NIE") + ": " + args[1] + " w PhotoPrism");
            System.exit(exists ? 0 : 1);
        } catch (PhotoPrismUnavailableException e) {
            System.err.println("Nie wiem: " + e.getMessage());
            System.exit(3);
        } catch (ConfigException e) {
            System.err.println(e.getMessage());
            System.exit(4);
        }
    }
}

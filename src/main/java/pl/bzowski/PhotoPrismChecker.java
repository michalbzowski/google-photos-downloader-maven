package pl.bzowski;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

public class PhotoPrismChecker {

    private static final String BASE_URL = "";
    private static final HttpClient httpClient = HttpClient.newHttpClient();
    private static String token = null;

    public static void main(String[] args) {
        String photoName = "20260220_212640.jpg"; // Przykładowy UID szukanego zdjęcia
        doIt(photoName);
    }

    public static boolean doIt(String photoName) {
        String username = "";
        String password = "";

        try {
            // 1. Logowanie i pobranie tokenu sesji
            String token = loginAndGetToken(username, password);
            if (token == null || token.isEmpty()) {
                System.out.println("Błąd: Nie udało się zalogować i uzyskać tokenu.");
                return false;
            }
            System.out.println("Zalogowano pomyślnie. Token: " + token);

            // 2. Sprawdzenie czy zdjęcie istnieje
            boolean exists = checkIfPhotoExists(token, photoName);
            System.out.println("Czy zdjęcie o UID [" + photoName + "] istnieje? -> " + (exists ? "TAK" : "NIE"));
            return exists;
        } catch (Exception e) {
            e.printStackTrace();
            return false;
        }
    }

    private static String loginAndGetToken(String username, String password) throws Exception {
        if (PhotoPrismChecker.token != null) {
            return PhotoPrismChecker.token;
        }
        // PhotoPrism w zależności od wersji API/UI wymaga klucza "password" lub "secret".
        // Wysyłamy oba jednocześnie, aby zapewnić 100% kompatybilności.
        String jsonPayload = String.format(
                "{\"username\":\"%s\",\"password\":\"%s\",\"secret\":\"%s\"}",
                username, password, password
        );

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(BASE_URL + "/api/v1/session"))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(jsonPayload))
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

        // Diagnoza: Jeśli coś pójdzie nie tak, wypisujemy szczegóły w konsoli
        if (response.statusCode() != 200) {
            System.err.println("--- BŁĄD LOGOWANIA ---");
            System.err.println("Status HTTP: " + response.statusCode());
            System.err.println("Odpowiedź serwera: " + response.body());
            System.err.println("----------------------");
            return null;
        }

        // Wyciąganie tokenu z pola "id" za pomocą wyrażenia regularnego
        Pattern pattern = Pattern.compile("\"id\"\\s*:\\s*\"([^\"]+)\"");
        Matcher matcher = pattern.matcher(response.body());
        if (matcher.find()) {
            String token = matcher.group(1);
            PhotoPrismChecker.token = token;
            return token;
        }

        System.err.println("Błąd: Serwer zwrócił HTTP 200, ale brak pola 'id' w JSON: " + response.body());
        return null;
    }


    private static boolean checkIfPhotoExists(String token, String filename) throws Exception {
        // 1. Definiujemy filtr wyszukiwania dla PhotoPrism


        // 2. Kodujemy zapytanie (np. spacja zamieni się na %20, a tylda zostanie poprawnie przesłana)
        String encodedQuery = "name:" + URLEncoder.encode("\"" + filename + "\"", StandardCharsets.UTF_8);

        // 3. Budujemy pełny URL do endpointu wyszukiwania
        String searchUrl = BASE_URL + "/api/v1/photos?count=1&q=" + encodedQuery;

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(searchUrl))
                .header("Authorization", "Bearer " + token)
                .header("Accept", "application/json")
                .GET()
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        //https://photoprism.michalbzowski.pl/api/v1/photos?q=filename:20260503_142844~2.jpg
        //https://photoprism.michalbzowski.pl/api/v1/photos?q=name:%2220260220_212640.jpg%22
        //                                                    name%3A20260503_142844%7E2.jpg
        https:
//photoprism.michalbzowski.pl/api/v1/photos?count=1&q=name:%2220260503_142844%7E2.jpg%22
        //
        if (response.statusCode() == 200) {
            String body = response.body().trim();
            // Jeśli PhotoPrism nie znajdzie pliku, zwróci pustą tablicę JSON "[]"
            return !body.equals("[]") && body.length() > 2;
        } else {
            System.err.println("Błąd zapytania o zdjęcie. Status HTTP: " + response.statusCode());
            return false;
        }
    }
}

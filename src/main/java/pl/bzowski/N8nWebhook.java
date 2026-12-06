package pl.bzowski;

import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

import java.io.File;
import java.nio.file.Files;
import java.time.Duration;

/**
 * Opcjonalna wysyłka każdego pobranego zdjęcia do webhooka n8n (multipart/form-data).
 * Wyłączony, gdy URL nie jest podany. Błąd wysyłki NIGDY nie zatrzymuje zbieracza —
 * zdjęcie jest już pobrane i zarchiwizowane; logujemy ostrzeżenie.
 */
public final class N8nWebhook {

    private final String url;
    private final OkHttpClient client;

    public N8nWebhook(String url) {
        this.url = (url == null || url.isBlank()) ? null : url.trim();
        this.client = new OkHttpClient.Builder()
                .connectTimeout(Duration.ofSeconds(15))
                .readTimeout(Duration.ofSeconds(60))
                .writeTimeout(Duration.ofSeconds(60))
                .build();
    }

    public boolean enabled() {
        return url != null && (url.startsWith("http://") || url.startsWith("https://"));
    }

    public void send(File photo) {
        if (!enabled()) {
            return;
        }
        try {
            MediaType contentType = MediaType.parse("image/jpeg");
            RequestBody body = new MultipartBody.Builder()
                    .setType(MultipartBody.FORM)
                    .addFormDataPart("photo", photo.getName(),
                            RequestBody.create(contentType, Files.readAllBytes(photo.toPath())))
                    .addFormDataPart("source", "google-photos-downloader")
                    .addFormDataPart("timestamp", String.valueOf(System.currentTimeMillis()))
                    .build();
            Request request = new Request.Builder().url(url).post(body).build();
            try (Response response = client.newCall(request).execute()) {
                if (response.isSuccessful()) {
                    Log.inf("Wysłano do n8n: " + photo.getName());
                } else {
                    Log.warn("n8n zwróciło kod " + response.code() + " — plik " + photo.getName() + " nie został wysłany");
                }
            }
        } catch (Exception e) {
            Log.warn("Nie udało się wysłać do n8n: " + e.getMessage() + " (plik: " + photo.getName() + ")");
        }
    }
}

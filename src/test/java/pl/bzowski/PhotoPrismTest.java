package pl.bzowski;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Testy klienta PhotoPrism przeciw lokalnemu stubowi API:
 * walidacja payloadu logowania (Gson, nie String.format), kach tokena, odświeżenie po 401,
 * i — kluczowe — NIEJASNY stan API musi dawać wyjątek (nie usuwamy zdjęcia).
 */
class PhotoPrismTest {

    private HttpServer server;
    private final AtomicInteger sessionLogins = new AtomicInteger();
    private final AtomicReference<String> lastSessionBody = new AtomicReference<>();
    private volatile boolean force401Once = false;

    @AfterEach
    void stop() {
        if (server != null) server.stop(0);
        sessionLogins.set(0);
        force401Once = false;
    }

    private int startServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/session", ex -> {
            byte[] reqBody = ex.getRequestBody().readAllBytes();
            lastSessionBody.set(new String(reqBody, StandardCharsets.UTF_8));
            sessionLogins.incrementAndGet();
            respond(ex, 200, """
                    {"id":"tok-123","username":"u"}
                    """);
        });
        server.createContext("/api/v1/photos", ex -> {
            if (force401Once) {
                force401Once = false;
                respond(ex, 401, """
                        {"type":"error","message":"invalid token"}
                        """);
                return;
            }
            String q = ex.getRequestURI().getQuery();
            if (lastSessionBody.get() == null || !q.contains("istnieje-tak")) {
                respond(ex, 200, "[]");
            } else {
                respond(ex, 200, """
                        [{"id":1,"name":"istnieje-tak.jpg"}]
                        """);
            }
        });
        server.start();
        return server.getAddress().getPort();
    }

    private static void respond(com.sun.net.httpserver.HttpExchange ex, int code, String body) throws IOException {
        byte[] out = body.getBytes(StandardCharsets.UTF_8);
        ex.sendResponseHeaders(code, out.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(out);
        }
    }

    @Test
    void returnsFalseOnEmptyResult() throws Exception {
        int port = startServer();
        PhotoPrism ppm = new PhotoPrism("http://127.0.0.1:" + port, "u", "p@ss\"word");
        assertFalse(ppm.photoExists("brak-tak.jpg"));
        assertEquals(1, sessionLogins.get()); // token w kach — drugie wywołanie bez relogowania
        assertFalse(ppm.photoExists("kolejny-brak.jpg"));
        assertEquals(1, sessionLogins.get());
    }

    @Test
    void returnsTrueOnNonEmptyResult() throws Exception {
        int port = startServer();
        PhotoPrism ppm = new PhotoPrism("http://127.0.0.1:" + port, "u", "s");
        assertTrue(ppm.photoExists("istnieje-tak.jpg"));
    }

    @Test
    void loginPayloadIsValidJsonWithSpecialChars() throws Exception {
        int port = startServer();
        String trickyPassword = "p@ss\"w";
        PhotoPrism ppm = new PhotoPrism("http://127.0.0.1:" + port, "u\\x", trickyPassword);
        ppm.photoExists("cokolwiek.jpg");
        // payload musiał przeżyć jako poprawny JSON (stary kod łapał to w String.format i gubił znaki)
        JsonObject payload = JsonParser.parseString(lastSessionBody.get()).getAsJsonObject();
        assertEquals("u\\x", payload.get("username").getAsString());
        assertEquals(trickyPassword, payload.get("password").getAsString());
    }

    @Test
    void reloginsOnceAfter401() throws Exception {
        int port = startServer();
        force401Once = true;
        PhotoPrism ppm = new PhotoPrism("http://127.0.0.1:" + port, "u", "s");
        assertTrue(ppm.photoExists("istnieje-tak.jpg"));
        assertEquals(2, sessionLogins.get()); // startowy + po 401
    }

    @Test
    void ambiguousResponseIsANotFoundErrorNotFalse() throws Exception {
        // stub zwraca obiekt błędu zamiast tablicy — klient MUSI tego potraktować jako błąd, nie "brak zdjęcia"
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/session", ex -> respond(ex, 200, """
                {"id":"tok","username":"u"}
                """));
        server.createContext("/api/v1/photos", ex -> respond(ex, 200, """
                {"type":"error","message":"boom"}
                """));
        server.start();
        int port = server.getAddress().getPort();

        PhotoPrism ppm = new PhotoPrism("http://127.0.0.1:" + port, "u", "s");
        assertThrows(PhotoPrismUnavailableException.class, () -> ppm.photoExists("cokolwiek.jpg"));
    }

    @Test
    void connectionRefusedIsUnavailableNotFalse() throws Exception {
        // zamknięty port = gwarantowany ECONNREFUSED
        HttpServer s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        int deadPort = s.getAddress().getPort();
        s.start();
        s.stop(0);

        PhotoPrism ppm = new PhotoPrism("http://127.0.0.1:" + deadPort, "u", "s");
        assertThrows(PhotoPrismUnavailableException.class, () -> ppm.photoExists("x.jpg"));
    }

    @Test
    void constructorRejectsMissingCredentials() {
        assertThrows(ConfigException.class, () -> new PhotoPrism(null, "u", "p"));
        assertThrows(ConfigException.class, () -> new PhotoPrism("http://x", null, "p"));
    }
}

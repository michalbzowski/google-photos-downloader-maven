package pl.bzowski;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** ensureDirectory w BrowserSession: istnieje → pomijam, plik → czytelny błąd, brak → tworzenie. */
class DirectoryGuardsTest {

    @TempDir
    Path tmp;

    @Test
    void existingDirectoryIsLeftAlone() throws Exception {
        Path d = tmp.resolve("istniejacy");
        Files.createDirectories(d);
        long beforeMtime = Files.getLastModifiedTime(d).toMillis();
        BrowserSession.ensureDirectory(d, "testowy katalog"); // musi nie wyrzucić
        assertTrue(Files.isDirectory(d));
    }

    @Test
    void pathBlockedByFileGivesReadableError() throws Exception {
        Path fileInWay = tmp.resolve("blokuje");
        Files.writeString(fileInWay, "stary plik, nie katalog");
        ConfigException ex = assertThrows(ConfigException.class,
                () -> BrowserSession.ensureDirectory(fileInWay, "katalog pobierania"));
        assertTrue(ex.getMessage().contains("PLIKIEM"), "komunikat miałby wyjaśniać, że to plik: " + ex.getMessage());
    }

    @Test
    void missingNestedPathIsCreated() throws Exception {
        Path deep = tmp.resolve("a/b/c");
        BrowserSession.ensureDirectory(deep, "testowy katalog");
        assertTrue(Files.isDirectory(deep));
    }
}

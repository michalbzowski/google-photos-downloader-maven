package pl.bzowski;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.TreeSet;

/**
 * Czekanie na zakończenie pobierania w Chromium/Chrome.
 *
 * Dwa etapy, oba z limitem czasu (poprzednia implementacja kręciła się w nieskończoność):
 *  1) START — musi pojawić się NOWY plik .crdownload (albo, dla małych plików, świeży
 *     gotowy plik); stare .crdownload z wcześniejszych, przerwanych przebiegów są ignorowane;
 *  2) DONE  — aktywny .crdownload musi zniknąć, a końcowy plik musi ustabilizować rozmiar.
 */
public final class DownloadWaiter {

    /** Plik pobierania nie wystartował w limicie czasu, albo nie zakończył się w limicie. */
    public static class DownloadFailureException extends RuntimeException {
        public DownloadFailureException(String message) { super(message); }

        public DownloadFailureException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    private DownloadWaiter() {
    }

    public static File await(Path dir, Duration startTimeout, Duration maxTotal) {
        if (dir == null) {
            throw new DownloadFailureException("Brak ścieżki do katalogu pobierania.");
        }
        ensureDirectory(dir);

        Set<String> before = listing(dir); // stan katalogu PRZED akcją pobierania
        String activeCrdownload = null; // ścieżka absolutna do nowego pliku .crdownload

        long startDeadline = System.nanoTime() + toNanos(startTimeout);
        while (true) {
            Set<String> now = listing(dir);
            for (String name : sortedNewFiles(now, before)) {
                Path p = dir.resolve(name);
                if (name.endsWith(".crdownload")) {
                    activeCrdownload = p.toString();
                    break;
                }
                // nowy plik bez .crdownload — małe zdjęcie mogło się pobrać błyskawicznie
                if (looksStable(p)) {
                    Log.inf("Pobranie zakończone błyskawicznie: " + name);
                    return p.toFile();
                }
            }
            if (activeCrdownload != null) {
                break;
            }
            if (System.nanoTime() >= startDeadline) {
                break;
            }
            Log.sleepMs(300);
        }

        if (activeCrdownload == null) {
            throw new DownloadFailureException(
                    "Pobranie nie zostało rozpoczęte w czasie " + startTimeout.getSeconds() + " s — "
                            + "sprawdź, czy zdjęcie było otwarte i czy skrót shift+d zadziałał w tym Chromium.");
        }

        long maxDeadline = System.nanoTime() + toNanos(maxTotal);
        String finalName = activeCrdownload.substring(0, activeCrdownload.length() - ".crdownload".length());
        Path finalPath = Path.of(finalName);
        while (System.nanoTime() < maxDeadline) {
            if (!Files.exists(Path.of(activeCrdownload))) {
                if (looksStable(finalPath)) {
                    return finalPath.toFile();
                }
                // plik się pojawił, ale jeszcze nie stabilny — Chrome kończy zapisywanie
            }
            Log.sleepMs(400);
        }
        throw new DownloadFailureException(
                "Pobieranie nie zakończyło się w czasie " + maxTotal.getSeconds() + " s. Aktywny plik: "
                        + new File(finalName).getName());
    }

    /** Czy plik istnieje, ma rozmiar > 0 i ten sam rozmiar w dwóch pomiarach (stabilność zapisu). */
    private static boolean looksStable(Path p) {
        if (!Files.isRegularFile(p)) {
            return false;
        }
        long s1 = sizeQuietly(p);
        Log.sleepMs(600);
        long s2 = sizeQuietly(p);
        return s1 > 0 && s1 == s2;
    }

    private static long sizeQuietly(Path p) {
        try {
            return Files.size(p);
        } catch (Exception e) {
            return -1;
        }
    }

    public static Set<String> listing(Path dir) {
        if (dir == null || !Files.isDirectory(dir)) {
            return Set.of();
        }
        try (var stream = Files.list(dir)) {
            Set<String> out = new LinkedHashSet<>();
            stream.filter(Files::isRegularFile).forEach(p -> out.add(p.getFileName().toString()));
            return out;
        } catch (Exception e) {
            return Set.of();
        }
    }

    private static TreeSet<String> sortedNewFiles(Set<String> now, Set<String> before) {
        TreeSet<String> out = new TreeSet<>();
        for (String n : now) {
            if (!before.contains(n)) {
                out.add(n);
            }
        }
        return out;
    }

    private static long toNanos(Duration d) {
        return d.toMillis() * 1_000_000L;
    }
    /** Katalog musi istnieć jako KATALOG: nie ma → tworzymy; jest katalog → pomijamy;
     *  jest plik → czytelny błąd (mkdir na pliku pada "Operation not supported" i myli diagnostykę). */
    private static void ensureDirectory(Path dir) {
        try {
            if (Files.exists(dir)) {
                if (!Files.isDirectory(dir)) {
                    long size = 0;
                    try { size = Files.size(dir); } catch (Exception ignore) { }
                    throw new DownloadFailureException("Katalog pobierania '" + dir
                            + "' jest PLIKIEM, nie katalogiem (rozmiar: " + (size / 1_000_000) + " MB)"
                            + " — usuń ten plik albo zmień ścieżkę w configu");
                }
                return;
            }
            Files.createDirectories(dir);
        } catch (DownloadFailureException e) {
            throw e;
        } catch (Exception e) {
            throw new DownloadFailureException("Nie da się utworzyć/otworzyć katalogu '" + dir + "': " + e.getMessage(), e);
        }
    }
}

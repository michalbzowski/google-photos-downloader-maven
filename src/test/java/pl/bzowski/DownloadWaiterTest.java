package pl.bzowski;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

class DownloadWaiterTest {

    @TempDir
    Path dir;

    private static void later(long delayMs, Runnable r) {
        // Napis musi nastąpić PO chwili startu await() — inaczej plik wpadnie do zbioru "przed"
        Thread t = new Thread(() -> {
            try { Thread.sleep(delayMs); } catch (InterruptedException ignored) {}
            r.run();
        });
        t.start();
    }

    @Test
    void detectsImmediatelyCompletedFile() throws Exception {
        later(300, () -> quietly(() -> Files.write(dir.resolve("IMG_1.jpg"), new byte[]{1, 2, 3})));
        var f = DownloadWaiter.await(dir, Duration.ofSeconds(5), Duration.ofSeconds(10));
        assertEquals("IMG_1.jpg", f.getName());
    }

    @Test
    void followsCrdownloadUntilCompletion() throws Exception {
        Path crd = dir.resolve("film.mp4.crdownload");
        Path finalFile = dir.resolve("film.mp4");
        later(200, () -> quietly(() -> Files.write(crd, new byte[1024])));
        later(2000, () -> quietly(() -> {
            Files.deleteIfExists(crd);
            return Files.write(finalFile, new byte[4096]);
        }));

        var f = DownloadWaiter.await(dir, Duration.ofSeconds(5), Duration.ofSeconds(10));
        assertEquals("film.mp4", f.getName());
    }

    @Test
    void ignoresStaleCrdownloadFromPreviousRun() throws Exception {
        // pozostało po przerwanej poprzedniej sesji — nie ma prawa zostać "naszym" pobraniem
        quietly(() -> Files.write(dir.resolve("stary.bin.crdownload"), new byte[10]));
        later(400, () -> quietly(() -> Files.write(dir.resolve("nowe.jpg"), new byte[]{9})));
        var f = DownloadWaiter.await(dir, Duration.ofSeconds(5), Duration.ofSeconds(10));
        assertEquals("nowe.jpg", f.getName());
    }

    @Test
    void timesOutWhenDownloadNeverStarts() {
        DownloadWaiter.DownloadFailureException ex = assertThrows(
                DownloadWaiter.DownloadFailureException.class,
                () -> DownloadWaiter.await(dir, Duration.ofMillis(800), Duration.ofSeconds(3)));
        String msg = ex.getMessage();
        assertTrue(msg != null && msg.length() > 10);
    }

    @Test
    void timesOutWhenTransferHangsHalfway() throws Exception {
        later(250, () -> quietly(() -> Files.write(dir.resolve("hang.mp4.crdownload"), new byte[64])));
        DownloadWaiter.DownloadFailureException ex = assertThrows(
                DownloadWaiter.DownloadFailureException.class,
                () -> DownloadWaiter.await(dir, Duration.ofSeconds(3), Duration.ofSeconds(2)));
        assertTrue(ex.getMessage().contains("hang.mp4"));
    }

    private static void quietly(java.util.concurrent.Callable<?> c) {
        try {
            c.call();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}

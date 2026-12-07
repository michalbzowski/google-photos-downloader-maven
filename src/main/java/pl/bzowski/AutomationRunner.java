package pl.bzowski;

import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.Keys;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.interactions.Actions;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.time.Duration;

/**
 * Serce automatyzacji — oba tryby pracy z pełną ochroną przed pętlami nieskończonymi:
 *  - budżet zdjęć na przebieg (limits.maxPhotosPerRun),
 *  - wykrycie „dojechania koła” (powrót do pierwszego zdjęcia = koniec listy),
 *  - zakleszczenie na tym samym zdjęciu (2×) → czyste zatrzymanie,
 *  - 3 nieudane usunięcia/pobrania z rzędu → czyste zatrzymanie,
 *  - ograniczona liczba powrotów do widoku po utracie kontekstu.
 *
 * Zasada nadrzędna: w razie wątpliwości — zdjęcie zostaje.
 */
public final class AutomationRunner {

    // selektory PL + EN (Google potrafi przełączyć język interfejsu)
    private static final By NEXT_ARROW = By.cssSelector(
            "[aria-label='Wyświetl następne zdjęcie'], [aria-label='Display next photo'], "
                    + "[aria-label='Następne zdjęcie'], [aria-label='Next photo']");
    private static final By PHOTO_GRID_ITEM = By.cssSelector("a[href*='/photo/']");
    private static final By GRID_ITEMS = By.cssSelector("a[href*='/photo/'], a[href*='/album/photo/']");
    private static final By FILENAME_LABEL = By.cssSelector(
            "[aria-label^='Nazwa pliku'], [aria-label^='File name']");
    private static final By INFO_TRIGGER = By.cssSelector(
            "[aria-label='Otwórz informacje'], [aria-label='Open information']");
    private static final By TRASH_ITEM = By.xpath(
            "//span[contains(text(),'Przenieś do kosza') or contains(text(),'Move to trash')]");

    private static final String[] NAME_PREFIXES = {"Nazwa pliku:", "File name:"};

    // limity niezawodności
    private static final int MAX_CONSECUTIVE_FAILURES = 3;
    private static final int MAX_VIEW_RECOVERIES = 3;
    private static final int MAX_CHECKER_FAILURES = 5;
    private static final int MAX_UNKNOWN_ARROW_STREAK = 8;

    private enum ArrowState { HAS_NEXT, LAST_PHOTO, UNKNOWN }

    /** Sygnał czystego zakończenia: biblioteka pusta / koniec listy. */
    private static final class EndOfList extends RuntimeException {
        EndOfList() { super("end of list"); }
    }

    private final WebDriver driver;
    private final Config cfg;
    private final N8nWebhook n8n;
    private final Path downloadDir; // null w trybie --archive

    // stan pętli
    private long processedCount = 0;
    private int viewRecoveriesUsed = 0;
    private int unknownArrowStreak = 0;
    private String firstPhotoName = null;
    private String lastName = null;
    private int stuckRepeats = 0;
    private int consecutiveFailures = 0;

    public AutomationRunner(BrowserSession session, Config cfg, Path downloadDir) {
        this.driver = session.driver();
        this.cfg = cfg;
        this.n8n = new N8nWebhook(cfg.n8nWebhookUrl());
        this.downloadDir = downloadDir;
    }

    // ================= pętle publiczne =================

    public void runDownloadLoop() {
        Log.inf("Tryb POBIERANIE — katalog: " + downloadDir);
        try {
            while (true) {
                String name = nextIteration();
                if (name == null) break;
                processDownload(name);
            }
        } catch (EndOfList e) {
            // czyste zakończenie wykryte przy powrocie do widoku
        }
        finishSummary("pobieranie");
    }

    public void runArchiveLoop() {
        Log.inf("Tryb CZYSZCZENIE — usuwam zdjęcia z archiwum, które istnieją już w PhotoPrism");
        PhotoPrism ppm = new PhotoPrism(
                cfg.photoprismBaseUrl(), cfg.photoprismUsername(), cfg.photoprismPassword());
        int checkerFails = 0;
        try {
            while (true) {
                String name = nextIteration();
                if (name == null) break;

                boolean exists;
                try {
                    exists = ppm.photoExists(name);
                    checkerFails = 0;
                } catch (PhotoPrismUnavailableException e) {
                    checkerFails++;
                    Log.warn("PhotoPrism niedostępne: " + e.getMessage()
                            + " — pomijam zdjęcie [" + name + "] (" + checkerFails + "/" + MAX_CHECKER_FAILURES + ")");
                    if (checkerFails >= MAX_CHECKER_FAILURES) {
                        throw new StuckException(MAX_CHECKER_FAILURES + " niedostępnych sprawdzeń PhotoPrism z rzędu — "
                                + "zatrzymuję się, bo nie wolno mi kasować bez weryfikacji. Sprawdź serwer i odpal ponownie.");
                    }
                    // Zasada nadrzędna: przy niejasności NIE usuwamy — pomijam zdjęcie i idę dalej.
                    if (!advanceToNext(name)) {
                        bumpConsecutiveFailures("nieudane przejście po pominiętym [" + name + "]");
                    }
                    continue;
                }

                if (exists) {
                    Log.inf("Jest w PhotoPrism: [" + name + "] → przenoszę do kosza Google");
                    if (deleteVerified(name)) {
                        consecutiveFailures = 0;
                    } else {
                        bumpConsecutiveFailures("nieudane usunięcie zdjęcia [" + name + "]");
                    }
                } else {
                    Log.inf("Niewidoczne w PhotoPrism: [" + name + "] → pomijam, schodzę na kolejne");
                    if (advanceToNext(name)) {
                        consecutiveFailures = 0;
                    } else {
                        bumpConsecutiveFailures("nieudane przejście do kolejnego po [" + name + "]");
                    }
                }
            }
        } catch (EndOfList e) {
            // czyste zakończenie
        }
        finishSummary("czyszczenie");
    }

    private void bumpConsecutiveFailures(String what) {
        consecutiveFailures++;
        Log.err(what + " (" + consecutiveFailures + "/" + MAX_CONSECUTIVE_FAILURES + ")");
        if (consecutiveFailures >= MAX_CONSECUTIVE_FAILURES) {
            throw new StuckException(MAX_CONSECUTIVE_FAILURES + " " + what + " z rzędu — zatrzymuję się awaryjnie.");
        }
    }

    // ================= sterowanie pętlą =================

    /**
     * Przygotowuje bieżące zdjęcie: pilnuje budżetu, strzałki, widoku, zakleszczeń i „koła”.
     * Zwraca nazwę (przetwarzaj) albo null (czytliwe zakończenie).
     */
    private String nextIteration() {
        processedCount++;
        if (processedCount > cfg.maxPhotosPerRun()) {
            throw new StuckException(
                    "Osiągnięty limit zdjęć na przebieg: " + cfg.maxPhotosPerRun() + " — zatrzymuję się bezpiecznie. "
                            + "Odpal ponownie, by kontynuować od tego miejsca.");
        }

        ArrowState arrow = nextArrowState();
        switch (arrow) {
            case LAST_PHOTO -> {
                Log.inf("Strzałka „dalej” nieaktywna — to ostatnie zdjęcie listy. Kończę.");
                return null;
            }
            case HAS_NEXT -> unknownArrowStreak = 0;
            case UNKNOWN -> {
                if (++unknownArrowStreak >= MAX_UNKNOWN_ARROW_STREAK) {
                    throw new StuckException(
                            MAX_UNKNOWN_ARROW_STREAK + " razy z rzędu nie rozpoznałem przycisku „dalej” — prawdopodobnie zmiana UI Google. "
                                    + "Zatrzymuję się, żeby nie krążyć po bibliotece.");
                }
            }
        }

        ensurePhotoView();

        String name = readPhotoName();
        if (firstPhotoName == null) {
            firstPhotoName = name;
        }

        // Wrót do pierwszego zdjęcia po odzyskaniu widoku = przeszliśmy całą listę.
        if (viewRecoveriesUsed > 0 && processedCount > 5 && name.equals(firstPhotoName)) {
            Log.inf("Po odzyskaniu widoku wracacz na pierwsze zdjęcie [" + name + "] — koło zamknięte, koniec listy.");
            return null;
        }

        // Zakleszczenie: to samo zdjęcie z rzędu (akcje nie działają).
        if (lastName != null && name.equals(lastName)) {
            stuckRepeats++;
            Log.warn("Po raz " + stuckRepeats + " te samo zdjęcie: [" + name + "]");
            if (stuckRepeats >= 2) {
                throw new StuckException(
                        "Program zakleszczył się na zdjęciu [" + name + "] — nie mogę go obsłużyć ani obejść.\n"
                                + "Otwórz je ręcznie w Google Photos (np. uszkodzony plik), usuń/napraw i odpal ponownie.");
            }
        } else {
            stuckRepeats = 0;
        }

        return name;
    }

    private ArrowState nextArrowState() {
        try {
            WebElement el = new WebDriverWait(driver, Duration.ofSeconds(4))
                    .until(ExpectedConditions.presenceOfElementLocated(NEXT_ARROW));
            boolean disabled = !el.isEnabled() || "true".equals(el.getAttribute("aria-disabled"));
            return disabled ? ArrowState.LAST_PHOTO : ArrowState.HAS_NEXT;
        } catch (Exception e) {
            return ArrowState.UNKNOWN;
        }
    }

    private void ensurePhotoView() {
        try {
            new WebDriverWait(driver, Duration.ofSeconds(3))
                    .until(ExpectedConditions.presenceOfElementLocated(FILENAME_LABEL));
            return;
        } catch (Exception ignored) {
            // nie ma widoku zdjęcia — odzyskuję poniżej
        }
        if (viewRecoveriesUsed >= MAX_VIEW_RECOVERIES) {
            throw new StuckException(
                    "Przekroczony limit powrotów do widoku zdjęcia (" + MAX_VIEW_RECOVERIES + ") — zatrzymuję się awaryjnie.");
        }
        viewRecoveriesUsed++;
        Log.warn("Utracony widok zdjęcia (np. błędna strona). Wracam do biblioteki i otwieram pierwsze zdjęcie "
                + "(" + viewRecoveriesUsed + "/" + MAX_VIEW_RECOVERIES + ")");

        try {
            driver.get("https://photos.google.com/"); // root — na starym UI /library potrafi dać 404
            openFirstPhoto();
            Log.inf("Widok zdjęcia odzyskany.");
        } catch (Exception first) {
            try {
                driver.navigate().refresh();
                openFirstPhoto();
                Log.inf("Widok zdjęcia odzyskany (druga próba).");
                return;
            } catch (Exception second) {
                if (libraryTrulyEmpty()) {
                    throw new EndOfList();
                }
                throw new StuckException(
                        "Nie mogę odzyskać widoku zdjęcia po 2 próbach — zatrzymuję się awaryjnie.", second);
            }
        }
    }

    private void openFirstPhoto() {
        // Czekam na jakąkolwiek kafelek siatki — nowy UI (linki) albo stary (duże img).
        new WebDriverWait(driver, Duration.ofSeconds(25)).until(d -> !tiles(d).isEmpty());
        List<WebElement> t = tiles(driver);
        // Biblioteka sortuje najpierw najnowsze — ostatni kafelek to najstarsze zdjęcie.
        WebElement target = t.get(t.size() - 1);
        ((JavascriptExecutor) driver).executeScript("arguments[0].scrollIntoView({block:'center'});", target);
        clickGently(target);
        new WebDriverWait(driver, Duration.ofSeconds(20))
                .until(ExpectedConditions.presenceOfElementLocated(FILENAME_LABEL));
    }

    /** Kandydaci na kafelki: linki nowego UI, a w ich braku duże wizerunki. */
    private List<WebElement> tiles(WebDriver d) {
        try {
            List<WebElement> links = d.findElements(GRID_ITEMS);
            if (!links.isEmpty()) {
                return links;
            }
        } catch (Exception ignored) {
            // linków nie ma — spróbuję po wizerunkach
        }
        List<WebElement> big = new ArrayList<>();
        try {
            for (WebElement i : d.findElements(By.cssSelector("img"))) {
                try {
                    if (i.isDisplayed() && i.getSize().getWidth() >= 120 && i.getSize().getHeight() >= 120) {
                        big.add(i);
                    }
                } catch (Exception ignored) {
                    // element zniknął — pomijam
                }
            }
        } catch (Exception ignored) {
            // strona się przerysowuje
        }
        return big;
    }

    /** Klik zaufany: normalny, a przy nakładce — przez JS. */
    private void clickGently(WebElement el) {
        try {
            el.click();
            return;
        } catch (Exception ignored) {
            // coś blokuje realny klik
        }
        ((JavascriptExecutor) driver).executeScript("arguments[0].click();", el);
    }

    /**
     * Przywraca fokus na aktualne zdjęcie: realny klik w środek widoku (w viewerze
     * trafia na duży wizerunek). Po pobraniu Chrome potrafi zabrać fokus — bez tego
     * skróty klawiszowe (shift+a) wykonują się w próżnię.
     */
    private void refocusOnPhoto() {
        try {
            @SuppressWarnings("unchecked")
            Map<?, ?> p = (Map<?, ?>) ((JavascriptExecutor) driver).executeScript(
                    "return {x: Math.round(window.innerWidth/2), y: Math.round(window.innerHeight/2)};");
            int x = Integer.parseInt(String.valueOf(p.get("x")));
            int y = Integer.parseInt(String.valueOf(p.get("y")));
            Object elObj = ((JavascriptExecutor) driver).executeScript(
                    "var e = document.elementFromPoint(arguments[0], arguments[1]);"
                            + " if (e && typeof e.focus === 'function') { try { e.focus(); } catch (ignored) {} }"
                            + " return e;", x, y);
            if (elObj instanceof WebElement el) {
                clickGently(el);
                return;
            }
        } catch (Exception ignored) {
            // środek niedostępny — fallback poniżej
        }
        try {
            List<WebElement> big = tiles(driver);
            if (!big.isEmpty()) {
                clickGently(big.get(big.size() - 1));
                return;
            }
        } catch (Exception ignored) {
            // nic
        }
        Log.warn("Nie udało się przywrócić fokusu na zdjęciu — skróty klawiszowe mogą nie zadziałać");
    }

    private boolean libraryTrulyEmpty() {
        // Tylko przy pełnym dowodzie: host photos + NUL kafelków + jawnie napisane.
        String url = driver.getCurrentUrl() == null ? "" : driver.getCurrentUrl().toLowerCase();
        if (!url.contains("photos.google")) {
            return false;
        }
        if (!tiles(driver).isEmpty()) {
            return false;
        }
        try {
            new WebDriverWait(driver, Duration.ofSeconds(5)).until(ExpectedConditions.presenceOfElementLocated(
                    By.xpath("//*[contains(text(),'Brak zdjęć') or contains(text(),'No photos')]")));
            Log.inf("Biblioteka jest pusta — wszystkie zdjęcia przetworzone.");
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void finishSummary(String mode) {
        Log.inf("Koniec trybu [" + mode + "]: obsłużono " + processedCount + " zdjęć, powrotów do widoku: " + viewRecoveriesUsed);
    }

    // ================= tryb pobierania =================

    private void processDownload(String name) {
        Log.inf("Pobieram: [" + name + "] (shift+d)");
        refocusOnPhoto(); // skróty działają tylko, gdy fokus jest na zdjęciu
        new Actions(driver).keyDown(Keys.SHIFT).sendKeys("d").perform();

        File photo;
        try {
            photo = DownloadWaiter.await(downloadDir,
                    Duration.ofSeconds(cfg.downloadStartSeconds()),
                    Duration.ofSeconds(cfg.downloadMaxSeconds()));
        } catch (DownloadWaiter.DownloadFailureException e) {
            Log.err(e.getMessage());
            bumpConsecutiveFailures("nieudane pobranie [" + name + "]");
            advanceToNext(name); // nie zostaję przy martwym widoku
            return;
        }
        consecutiveFailures = 0;
        Log.inf("Pobranie zakończone: " + photo.getName());
        n8n.send(photo); // no-op, gdy webhook nie skonfigurowany

        archivePhoto(name);
    }

    /** Shift+A + weryfikacja — archiwizacja liczy się tylko, jeśli przeszedłem na kolejne zdjęcie. */
    private void archivePhoto(String name) {
        for (int t = 1; t <= 2; t++) {
            // Po pobraniu przeglądarka traci fokus na zdjęciu — bez refokusu shift+a pada w próżnię.
            refocusOnPhoto();
            new Actions(driver).keyDown(Keys.SHIFT).sendKeys("a").perform();
            if (waitNameChange(name, Duration.ofSeconds(cfg.actionWaitSeconds()))) {
                return;
            }
            Log.warn("Po shift+a przeskok nie nastąpił (" + t + "/2) — ponawiam po ponownym fokusie na zdjęciu");
        }
        Log.warn("Shift+a nie działa — spróbuję strzałką w prawo");
        if (!advanceToNext(name)) {
            throw new ActionFailedException(
                    "Zdjęcie [" + name + "] zostało pobrane, ale nie udało się go ani zarchiwizować, ani obejść. "
                            + "Sprawdź listę ręcznie i odpal ponownie.");
        }
    }

    // ================= tryb czyszczenia =================

    private boolean deleteVerified(String name) {
        for (int attempt = 1; attempt <= MAX_CONSECUTIVE_FAILURES; attempt++) {
            Log.inf("Usuwanie [" + name + "] (próba " + attempt + "/" + MAX_CONSECUTIVE_FAILURES + ") — shift+3");
            new Actions(driver).keyDown(Keys.SHIFT).sendKeys("3").perform();
            Log.sleepMs(800);

            boolean menuClicked = false;
            try {
                WebElement item = new WebDriverWait(driver, Duration.ofSeconds(8))
                        .until(ExpectedConditions.elementToBeClickable(TRASH_ITEM));
                try {
                    item.click();
                } catch (Exception e) {
                    ((JavascriptExecutor) driver).executeScript("arguments[0].click();", item); // np. nakładka blokuje
                }
                menuClicked = true;
            } catch (Exception e) {
                Log.warn("Menu „Przenieś do kosza” nie pojawiło się (próba " + attempt + ")");
            }
            if (!menuClicked) {
                Log.sleepMs(1200);
                continue;
            }

            if (waitNameChange(name, Duration.ofSeconds(cfg.actionWaitSeconds()))) {
                Log.inf("Usunięte: [" + name + "] — widok przeszedł na kolejne zdjęcie.");
                return true;
            }
            Log.warn("Po kliknięciu „kosza” nazwa pliku się nie zmieniła — kolejna próba");
        }
        return false;
    }

    // ================= prymitywy UI =================

    /** Strzałka w prawo + oczekiwanie, aż nazwa pliku się zmieni. */
    private boolean advanceToNext(String fromName) {
        refocusOnPhoto(); // nawigacja klawiaturą też wymaga fokusu na zdjęciu
        new Actions(driver).sendKeys(Keys.ARROW_RIGHT).perform();
        boolean ok = waitNameChange(fromName, Duration.ofSeconds(cfg.actionWaitSeconds()));
        if (!ok) {
            Log.warn("Nie przeszedłem do kolejnego zdjęcia (oczekiwano innej nazwy niż [" + fromName + "])");
        }
        return ok;
    }

    private boolean waitNameChange(String fromName, Duration timeout) {
        try {
            return new WebDriverWait(driver, timeout, Duration.ofMillis(500)).until(inv -> {
                String current = currentNameQuiet();
                return current != null && !current.equals(fromName);
            });
        } catch (Exception e) {
            return false;
        }
    }

    private String currentNameQuiet() {
        try {
            var els = driver.findElements(FILENAME_LABEL);
            if (els.isEmpty()) {
                return null;
            }
            return extractName(els.get(0));
        } catch (Exception e) {
            return null;
        }
    }

    private String readPhotoName() {
        try {
            WebElement el = new WebDriverWait(driver, Duration.ofSeconds(cfg.actionWaitSeconds()))
                    .until(ExpectedConditions.presenceOfElementLocated(FILENAME_LABEL));
            String name = extractName(el);
            if (!name.isEmpty()) {
                return name;
            }
        } catch (Exception ignored) {
            // spróbuję przez szufladę informacji
        }
        try {
            WebElement trigger = new WebDriverWait(driver, Duration.ofSeconds(5))
                    .until(ExpectedConditions.elementToBeClickable(INFO_TRIGGER));
            trigger.click();
            Log.inf("Otworzyłem szufladę z informacjami");
        } catch (Exception ignored) {
            // bez szuflady
        }
        try {
            WebElement el = new WebDriverWait(driver, Duration.ofSeconds(10))
                    .until(ExpectedConditions.presenceOfElementLocated(FILENAME_LABEL));
            String name = extractName(el);
            if (!name.isEmpty()) {
                return name;
            }
        } catch (Exception second) {
            // dalej nic
        }
        throw new ActionFailedException("Nie mogę odczytać nazwy pliku bieżącego zdjęcia (UI Google zmieniła?)");
    }

    /**
     * Wyciąga czytelna nazwę pliku z etykiety: aria-label typu „Nazwa pliku: X.jpg” albo prosty tekst.
     */
    static String extractName(WebElement el) {
        String raw = null;
        try {
            raw = el.getAttribute("aria-label");
        } catch (Exception ignored) {
            // element nieaktywny
        }
        if (raw == null || raw.isBlank()) {
            try {
                raw = el.getText();
            } catch (Exception e) {
                raw = "";
            }
        }
        if (raw == null) {
            return "";
        }
        raw = raw.trim();
        for (String prefix : NAME_PREFIXES) {
            if (raw.startsWith(prefix)) {
                return raw.substring(prefix.length()).trim();
            }
        }
        int colon = raw.lastIndexOf(':');
        if (colon >= 0 && colon < raw.length() - 1) {
            String tail = raw.substring(colon + 1).trim();
            if (!tail.contains("\n")) {
                return tail;
            }
        }
        return raw;
    }
}

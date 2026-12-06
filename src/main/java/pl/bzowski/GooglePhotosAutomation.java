package pl.bzowski;

import org.openqa.selenium.*;
import org.openqa.selenium.chrome.ChromeDriver;
import org.openqa.selenium.chrome.ChromeOptions;
import org.openqa.selenium.interactions.Actions;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;
import okhttp3.*;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

public class GooglePhotosAutomation {
    private static final String WEBHOOK_URL = "https://your-n8n-instance/webhook/photos";
    private static final String EMAIL = "";
    private static final String PASSWORD = ""; // Użyj App Password z Google
    public static final String CSS_SELECTOR = "[aria-label*='Zdjęcie'], [aria-label*='Odtwarzacz'], [aria-label*='Film']";

    public static void main(String[] args) {
        WebDriver driver = null;
        String downloadPath = args[0];
        boolean archive = args[1] != null;
        try {
            driver = setupDriver(downloadPath);

            // 1. Logowanie do Google Photos
//            loginToGooglePhotos(driver, archive);

            // 2. Wyświetlenie pierwszego zdjęcia
//            waitForFirstPhoto(driver);

            System.out.println("Znaleziono pierwsze zdjęcie");

            // 3. Pobranie pierwszego zdjęcia
            while (thereIsNextArrow(driver)) {
                if (archive) {
                    String photoName = getPhotoName(driver);
                    boolean photoArchived = checkIsPhotoInPhotoPrism(photoName);
                    if (photoArchived) {
                        deletePhoto(driver, photoName);
                    } else {
                        System.out.println("Wait a moment - what to do?" + photoName);

                        WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(15), Duration.ofSeconds(2));
                        try {
                            WebDriver finalDriver = driver;
                            wait.until(okej -> {
                                        clickOnThePhoto(finalDriver, 2, By.cssSelector(CSS_SELECTOR));
                                        new Actions(finalDriver)
                                                .sendKeys(Keys.ARROW_RIGHT)
                                                .perform();
                                        System.out.println("Poszła strzałka w prawo");
                                        WebElement nazwaPliku = wait.until(
                                                ExpectedConditions.presenceOfElementLocated(By.cssSelector("[aria-label^='Nazwa pliku']"))
                                        );

                                        String nazwaPlikuStirng = nazwaPliku.getText();
                                        System.out.println("xNowa Nazwa pliku: " + nazwaPlikuStirng);
                                        System.out.println("xStar Nazwa pliku: " + photoName);
                                        return !photoName.equals(nazwaPlikuStirng);
                                    }
                            );
                        } catch (Exception ex) {
                            System.out.println("Sam se kliknij");
                        }
                    }

                } else {
                    downloadPhoto(driver);
                    waitForCrDownload(downloadPath);
                    archivePhoto(driver);
                }
            }

            // 4. Wysłanie do n8n webhook
//            sendToN8nWebhook(downloadedPhoto);

            System.out.println("Automatyzacja zakończona pomyślnie!");

        } catch (Exception e) {
            e.printStackTrace();
        } finally {
            if (driver != null) {
                driver.quit();
            }
        }
    }

    private static void archivePhoto(WebDriver driver) {
//        clickOnThePhoto(driver, 15, By.cssSelector(CSS_SELECTOR));
        System.out.println("Próba archiwizacji");
        new Actions(driver)
                .keyDown(Keys.SHIFT)
                .sendKeys("a")
                .perform();
        System.out.println("Archiwizacja kliknięta");
    }

    private static String getPhotoName(WebDriver driver) {
        WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(5));
        WebElement otworzInformacje = wait.until(
                ExpectedConditions.presenceOfElementLocated(By.cssSelector("[aria-label='Otwórz informacje']"))
        );

        try {
            WebElement szufladaInformacji = wait.until(
                    ExpectedConditions.presenceOfElementLocated(By.xpath("//div[contains(text(), 'Informacje')]"))
            );
        } catch (Exception exception) {
            System.out.println("Nie ma szuflady z informacjami, otwieram ---");
            otworzInformacje.click();

        }

        WebElement szufladaOtwarta = wait.until(
                ExpectedConditions.presenceOfElementLocated(By.xpath("//div[contains(text(), 'Informacje')]"))
        );

        WebElement nazwaPliku = wait.until(
                ExpectedConditions.presenceOfElementLocated(By.cssSelector("[aria-label^='Nazwa pliku']"))
        );

        String nazwaPlikuStirng = nazwaPliku.getText();
        System.out.println("Nazwa pliku: " + nazwaPlikuStirng);
        return nazwaPlikuStirng;
    }

    private static boolean checkIsPhotoInPhotoPrism(String photoName) {
        return PhotoPrismChecker.doIt(photoName);
    }

    private static void deletePhoto(WebDriver driver, String photoName) {
        System.out.println("Próba usuniecia");
        new Actions(driver)
                .keyDown(Keys.SHIFT)
                .sendKeys("3")
                .perform();
        try {
            Thread.sleep(2000);
        } catch (Exception exception) {
            System.out.println("LOL1");
        }
        System.out.println("Usunięcie kliknięta");
        WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(15), Duration.ofSeconds(2));
        try {
            WebElement element = wait.until(
                    ExpectedConditions.presenceOfElementLocated(By.xpath("//span[contains(text(), 'Przenieś do kosza')]"))
            );
            System.out.println("Próba enterowania");
            new Actions(driver)
                    .sendKeys(Keys.ENTER)
                    .perform();
            System.out.println("Usunięcie potwierdzone");
            try {
                Thread.sleep(2000);
            } catch (Exception exception) {
                System.out.println("LOL1");
            }
        } catch (Exception exception) {
            System.out.println("Ponowię próbę usunięcia");
            new Actions(driver)
                    .keyDown(Keys.SHIFT)
                    .sendKeys("3")
                    .perform();
            try {
                Thread.sleep(2000);
            } catch (Exception e) {
                System.out.println("LOL1");
            }
            System.out.println("Usunięcie kliknięto drugi raz");
            WebElement element = wait.until(
                    ExpectedConditions.presenceOfElementLocated(By.xpath("//span[contains(text(), 'Przenieś do kosza')]"))
            );
        }
        System.out.println("Próba enterowania");
        new Actions(driver)
                .sendKeys(Keys.ENTER)
                .perform();
        System.out.println("Usunięcie potwierdzone");
        try {
            Thread.sleep(2000);
        } catch (Exception exception) {
            System.out.println("LOL1");
        }
        //powinna byc nowa nazwa pliku
        try {
            wait.until(okej -> {
                        WebElement nazwaPliku = wait.until(
                                ExpectedConditions.presenceOfElementLocated(By.cssSelector("[aria-label^='Nazwa pliku']"))
                        );

                        String nazwaPlikuStirng = nazwaPliku.getText();
                        System.out.println("Nowa Nazwa pliku: " + nazwaPlikuStirng);
                        System.out.println("Star Nazwa pliku: " + photoName);
                        return !photoName.equals(nazwaPlikuStirng);
                    }
            );
        } catch (Exception ex) {
//            clickOnThePhoto(driver, 15, By.cssSelector(CSS_SELECTOR));
            System.out.println("Sam se kliknij");
        }


    }

    private static boolean thereIsNextArrow(WebDriver driver) {
        try {
//            clickOnThePhoto(driver, 15, By.cssSelector(CSS_SELECTOR));
            WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(30));
            System.out.println("Czekam na sprawdzenie strzałki");
            WebElement element = wait.until(
                    ExpectedConditions.presenceOfElementLocated(By.cssSelector("[aria-label='Wyświetl następne zdjęcie']"))
            );
            System.out.println("Strzałka is enabled?:" + element.isEnabled());
            return element.isEnabled();
        } catch (NoSuchElementException | TimeoutException e) {
            driver.navigate().to("https://photos.google.com");
            waitForFirstPhoto(driver);
            return true;
        }
    }

    private static WebDriver setupDriver(String downloadFilePath) {
        ChromeOptions options = new ChromeOptions();
        options.addArguments("--no-sandbox");
        options.addArguments("--disable-dev-shm-usage");
        options.addArguments("--disable-blink-features=AutomationControlled");

        Map<String, Object> prefs = new HashMap<>();
        prefs.put("download.default_directory", downloadFilePath);
        options.setExperimentalOption("prefs", prefs);

        options.addArguments("--user-agent=Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36");
        WebDriver driver = new ChromeDriver(options);
        ((JavascriptExecutor) driver).executeScript("Object.defineProperty(navigator, 'webdriver', {get: () => undefined})");
        driver.manage().window().maximize();
        driver.manage().timeouts().pageLoadTimeout(Duration.ofSeconds(30));

        return driver;
    }

    private static void loginToGooglePhotos(WebDriver driver, boolean archive) {
        driver.get("https://photos.google.com");

        // Czekaj na przycisk logowania
        WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(20));
        wait.until(ExpectedConditions.elementToBeClickable(By.xpath("//div[contains(text(), 'Otwórz Zdjęcia Google')]")))
                .click();

        // Wpisz email
        WebElement emailField = wait.until(ExpectedConditions.visibilityOfElementLocated(
                By.xpath("//input[@type='email']")));
        emailField.clear();
        emailField.sendKeys(EMAIL);

        driver.findElement(By.id("identifierNext")).click();

        // Wpisz hasło (użyj App Password)
        WebElement passwordField = wait.until(ExpectedConditions.visibilityOfElementLocated(
                By.xpath("//input[@type='password']")));
        passwordField.clear();
        passwordField.sendKeys(PASSWORD);


        driver.findElement(By.id("passwordNext")).click();

        //2fa chellenge click
//        driver.findElement(By.xpath("/html/body/div[2]/div/div/div/div/form/div[1]/section[2]/div/section/div/div/ul/li[3]/div/button")).click(); //Tak</strong> na telefonie lub tablecie
        // Czekaj na załadowanie biblioteki zdjęć
        wait.until(ExpectedConditions.urlContains("photos.google.com"));
        System.out.println("Zalogowano pomyślnie");
        if (archive) {
            driver.get("https://photos.google.com/u/1/archive");
            wait.until(ExpectedConditions.urlContains("photos.google.com/u/1/archive"));
        }
    }

    private static void waitForFirstPhoto(WebDriver driver) {
        WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(30));

        WebElement firstPhoto = wait.until(
                ExpectedConditions.presenceOfElementLocated(
                        By.cssSelector("a[href*='/photo/']")
                )
        );

        firstPhoto.click();
    }

    private static void downloadPhoto(WebDriver driver) {
//        clickOnThePhoto(driver, 15, By.cssSelector(CSS_SELECTOR));
        System.out.println("Próba pobrania!");
        new Actions(driver)
                .keyDown(Keys.SHIFT)
                .sendKeys("d")
                .perform();

        System.out.println("Kliknięto pobranie!");
    }

    private static void clickOnThePhoto(WebDriver driver, int seconds, By locator) {
        System.out.println("Czekam na kliknięcie zdjecia");
        JavascriptExecutor js = (JavascriptExecutor) driver;
        try {
            WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(seconds));
            WebElement element = wait.until(ExpectedConditions.presenceOfElementLocated(locator));
            js.executeScript("arguments[0].click();", element);
        } catch (RuntimeException e) {
            // jeśli wystąpi, spróbuj ponownie wyszukać element
            try {
                System.out.println("caught RuntimeException");
                WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(seconds));
                WebElement element = wait.until(ExpectedConditions.presenceOfElementLocated(locator));
                js.executeScript("arguments[0].click();", element);
            } catch (RuntimeException ex) {
                System.out.println("caught another exception - going further");
            }
        }
        System.out.println("Kliknałem zdjęcie");
    }

    public static void waitForCrDownload(String downloadPath) {
        try {
            TimeUnit.SECONDS.sleep(2);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        System.out.println("Oczekiwanie na zakończenie pobrania!");
        String downloadsPath = downloadPath;
        File downloadsDir = new File(downloadsPath);
        while (true) {
            File[] files = downloadsDir.listFiles((dir, name) -> name.toLowerCase().contains(".crdownload"));

            if (files != null && files.length > 0) {
                String name = files[0].getName();
                System.out.println("Wykryto plik .crdownload: " + name);
                try {
                    if (name.contains("mp4")) {
                        TimeUnit.SECONDS.sleep(5);
                    } else {
                        TimeUnit.SECONDS.sleep(2);
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            } else {
                System.out.println("Zdjęcie pobrano pomyślnie!");
                break;
            }
        }
    }

    private static void sendToN8nWebhook(File photoFile) throws IOException {
        OkHttpClient client = new OkHttpClient();
        MediaType mediaType = MediaType.parse("image/jpeg");
        RequestBody body = new MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("photo", photoFile.getName(),
                        RequestBody.create(mediaType, Files.readAllBytes(photoFile.toPath())))
                .addFormDataPart("source", "google-photos")
                .addFormDataPart("timestamp", String.valueOf(System.currentTimeMillis()))
                .build();

        Request request = new Request.Builder()
                .url(WEBHOOK_URL)
                .post(body)
                .build();

        try (Response response = client.newCall(request).execute()) {
            if (response.isSuccessful()) {
                System.out.println("Zdjęcie wysłane do n8n pomyślnie");
            } else {
                System.out.println("Błąd wysyłania do n8n: " + response.code());
            }
        }
    }
}

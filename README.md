# Google Photos Downloader

Program zbierający zdjęcia z Google Zdjęć. Dwa tryby pracy:

1. **Tryb pobierania (domyślny)** — odblokowuje kolejne zdjęcia, pobiera każde do
   wybranego katalogu (skrót `Shift+D`) i po zakończonym pobraniu przenosi je do
   **archiwum** Google Zdjęć (`Shift+A`), aż skończy się linia czasu.
2. **Tryb czyszczenia (`--archive`)** — dla zdjęcia już w archiwum sprawdza, czy
   istnieje w PhotoPrism; jeśli tak, usuwa je do kosza Google. Pozwala opróżnić
   archiwum, którego zawartość ma już pewny backup.

Napędzany Selenium + Chrome/Chromium. **Wszelkie dane logowania i adresy są tylko w
lokalnym pliku `config/application.json`, który jest na liście `.gitignore`** — w
repozytorium nie ma i nie będzie haseł.

## Wymagania
- JDK 17+ (Java 21 OK)
- Chrome lub Chromium (np. na Fedorze: `chromium-browser`)
- Maven — w projekcie jest wrapper, więc wystarczy:

```bash
./mvnw -version
```

## Pierwszy start (logowanie)
Google zezwoli na automatyczne logowanie tylko, jeśli najpierw raz zalogujesz się
ręcznie i zapamiętasz sesję w lokalnym profilu przeglądarki:

1. Skopiuj konfigurację: `cp config/application.example.json config/application.json`
   i uzupełnij pola (`google.email`, `google.appPassword`, `photoprism.*`).
2. Uruchom raz z oknem (headful), na żywo wykona się logowanie:

```bash
./mvnw -q exec:java -Dexec.args="downloads --headless=false"
```

   Jeśli Google poprosi o drugi czynnik (SMS / kod z aplikacji), program po prostu
   zaczeka, dopóki dokończysz na telefonie — limit: `login.twoFactorTimeoutSeconds`
   (domyślnie 240 s). Przy CAPTCHĘ („zbyt wiele prób”) zatrzyma się z kodem `2`
   i jasną instrukcją; wtedy otwórz okno, dokończ raz ręcznie i odpal znów.
   Sesja zostaje w `chrome-profile/`.

3. Kolejne uruchomienia (nawet headless) nie potrzebują już hasła — sesja żyje
   kilka tygodni, więc program loguje się sam dopiero gdy ona wygaśnie.

## Uruchamianie
```bash
# pobieranie zdjęć do katalogu ./downloads
./mvnw -q exec:java -Dexec.args="downloads"
# pobieranie do wybranego katalogu
./mvnw -q exec:java -Dexec.args="/home/mbzowski/Downloads/photozi"
# czyszczenie archiwum (zdjęcia już w PhotoPrism → kosz)
./mvnw -q exec:java -Dexec.args="--archive"
# tryb headless + własny plik konfiguracji
./mvnw -q exec:java -Dexec.args="downloads --headless --config config/application.json"
```

Pomoc: `./mvnw -q exec:java -Dexec.args="--help"`.

## Kody wyjścia
| kod | znaczenie |
|-----|-----------|
| 0   | sukces |
| 1   | niespodziewany błąd akcji (np. brak menu „Przenieś do kosza”) |
| 2   | zablokowane logowanie — 2FA/CAPTCHA, wymaga interwencji człowieka |
| 3   | zatrzymanie awaryjne — program zakleszczył się lub przekroczył budżet zdjęć |
| 4   | błąd konfiguracji / argumentów |

## Konfiguracja (`config/application.json`)
| klucz | opis | domyślne |
|-------|------|----------|
| `browser.headless` | uruchamianie bez okna | `false` |
| `browser.binaryPath` | ścieżka do Chrome/Chromium (puste = autodetekcja) | `""` |
| `browser.userDataDir` | katalog profilu — **tu trafia sesja logowania** | `./chrome-profile` |
| `browser.userAgent` | własny user-agent (pusty = rozsądny domyślny UA Chrome) | UA desktopu |
| `downloads.path` | katalog pobierania (alternatywa dla argumentu pozycyjnego; jeśli podany jest argument, wygrywa on) | `""` |
| `google.email` / `google.appPassword` | dane do logowania (aplikacyjne hasło Google, 16 znaków) | — |
| `login.twoFactorTimeoutSeconds` | jak długo czekać na drugi czynnik logowania (2FA), s | `240` |
| `photoprism.baseUrl` / `username` / `password` | PhotoPrism; obowiązkowe tryb `--archive` | — |
| `n8n.webhookUrl` | opcjonalny webhook per zdjęcie (multipart: photo, source, timestamp); puste = wyłączony | `""` |
| `timeouts.actionWaitSeconds` | oczekiwanie na efekty akcji UI | `20` |
| `timeouts.downloadStartSeconds` | jak długo czekać, aż pobranie się rozpocznie | `60` |
| `timeouts.downloadMaxSeconds` | globalny limit czasu transferu (filmów!) | `1800` |
| `limits.maxPhotosPerRun` | twardy budżet zdjęć na jeden przebieg (ochrona przed pętlą) | `10000` |

## Jak program pilnuje swojej niezawodności
- **Budżet iteracji + wykrywanie „dojechania koła”** — po powrocie do pierwszego
  zdjęcia linii czasu program uznaje, że przeszedł całą listę, i kończy.
- **Ochrona przed zakleszczeniem** — samo zdjęcie 2× z rzędem, 3 nieudane usunięcia/pobrania
  z rzędu → czyste zatrzymanie (kod `3`) zamiast nieskończonej pętli.
- **Prawdziwe oczekiwanie pobrania** — najpierw musi pojawić się nowy plik
  `.crdownload`, potem musi zniknąć i ustabilizować rozmiar; stare `.crdownload`
  z poprzedniego, przerwonego przebiegu są ignorowane. Oba etapy mają limity czasu.
- **Weryfikacja efektu każdej akcji** — usunięcie liczy się tylko gdy nazwa pliku
  zmieniła się; archiwizacja tylko gdy przeskoczyliśmy na kolejne zdjęcie.
- **Ograniczone odzyskiwanie** — po upadku kontekstu (np. „strona błędu”) program
  wraca do biblioteki i odblokowuje widok zdjęcia, ale max `3` razy w całym przebiegu.
- **Znaki UI PL + EN** — selektory obsługują oba języki interfejsu Google.
- **Sesja to adres URL, nie zgadywanie po stronie** — `accounts.google.com` = wymaga logowania, `photos.google.com/library` = aktywna; marketingowa strona `/about` i widok gościa NIE są raportowane jako „sesja aktywna”.
- **Oczekiwanie na drugi czynnik (2FA)** — po wpisie hasła program czeka do `login.twoFactorTimeoutSeconds`, aż dokończysz weryfikację telefonem; wygaśnięcie limitu → kod `2` z instrukcją.
- **PhotoPrism: realne JSON** (Gson) zamiast regexów; niewyjaśniony błąd API →
  zdjęcie jest **pomijane, nie usuwane**; 5 nieudanych sprawdzeń z rzędu → stop.
- **Token sesji PhotoPrism buforowany i odświeżany po HTTP 401.**
- **Maseczki sekretów** — tokeny i hasła nie są wypisywane do logu.

## Testy
```bash
./mvnw verify                                          # testy logiki: CLI, config, downloader, PhotoPrism (vs stub API)
./mvnw -Dtest=BrowserSessionSmokeTest \
        -DGP_BROWSER_SMOKE=true verify                 # dodatkowo: realny boot headless Chromia + nasza sesja
```

## Usterki / diagnostyka
- **Kod 2** → uruchom `--headless=false`, dokończ weryfikację ręcznie, odpal ponownie.
- **„zakleszczenie” na konkretnym zdjęciu (kod 3)** → otwórz ręcznie to nazwą z logu,
  usuń je z archiwum albo odczekaj; ponowny start obsłuży dalszą listę.
- **Chromium nie chce się uruchomić** → ustaw `browser.binaryPath` (np. `/usr/bin/chromium-browser`)
  i upewnij się, że chromedriver pasujący do wersji chromia jest na PATH.

*Zasada: w razie wątpliwości — zdjęcie zostaje. Program wolniej, ale nigdy nie kasuje tego, co nie ma backupu.*

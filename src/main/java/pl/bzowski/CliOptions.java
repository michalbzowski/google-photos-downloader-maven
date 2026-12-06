package pl.bzowski;

import java.nio.file.Path;

/**
 * Argumenty komendowe: [KATALOG] [--archive] [--config PLIK] [--headless true|false] [--help].
 * Pozycyjny argument (katalog pobierania) jest opcjonalny — w trybie --archive go nie wymaga.
 */
public final class CliOptions {

    public static final String USAGE = """
            Google Photos Downloader

            Użycie:
              google-photos-downloader [KATALOG_POBIERANIA] [opcje]

            Opcje:
              --archive            tryb czyszczenia: zdjecia z archiwum, które są już w PhotoPrism, trafiają do kosza Google
                                   (bez tej flagi: tryb pobierania + archiwizacji w Google)
              --config PLIK        ścieżka do konfiguracji (domyślnie: config/application.json)
              --headless [true|false]   uruchom bez okna albo z oknem; nadpisuje browser.headless z konfiguracją
                                  (bez wartości: true)
              -h, --help                pokaż tę pomoc

            Przykłady:
              google-photos-downloader downloads
              google-photos-downloader /home/mbzowski/Downloads/zdjęcia
              google-photos-downloader --archive
              google-photos-downloader downloads --headless --config config/application.json

            Kody wyjścia:
              0 = OK, 1 = niespodziewany błąd akcji,
              2 = logowanie zablokowane (2FA/CAPTCHA — wymaga interwencji człowieka),
              3 = zatrzymanie awaryjne (zakleszenie / przekroczony budżet zdjęć),
              4 = błąd konfiguracji lub argumentów.
            """;

    private final Path downloadDir;
    private boolean archiveMode;
    private boolean help;
    private Path configPath;
    private Boolean headlessOverride;

    private CliOptions(Path downloadDir, boolean archive, boolean help, Path configPath, Boolean headless) {
        this.downloadDir = downloadDir == null ? null : downloadDir.toAbsolutePath().normalize();
        this.archiveMode = archive;
        this.help = help;
        this.configPath = configPath;
        this.headlessOverride = headless;
    }

    public static CliOptions parse(String[] args) {
        Path positional = null;
        boolean archive = false;
        boolean help = false;
        Path configPath = null;
        Boolean headless = null;

        for (int i = 0; i < args.length; i++) {
            String a = args[i];
            String name = a;
            String inlineValue = null;
            int eq = a.indexOf('=');
            if (a.startsWith("--") && eq > 0) {
                name = a.substring(0, eq);
                inlineValue = a.substring(eq + 1);
            }
            switch (name) {
                case "-h", "--help" -> help = true;
                case "--archive" -> archive = true;
                case "--headless" -> {
                    String v = inlineValue == null ? "true" : inlineValue;
                    if (v.equalsIgnoreCase("true") || v.equals("1")) {
                        headless = true;
                    } else if (v.equalsIgnoreCase("false") || v.equals("0")) {
                        headless = false;
                    } else {
                        throw new ConfigException("--headless przyjmuje true albo false, dostałem: " + v);
                    }
                }
                case "--config" -> {
                    String v = inlineValue;
                    if (v == null) {
                        if (i + 1 >= args.length) throw new ConfigException("--config wymaga ścieżki do pliku");
                        i++;
                        v = args[i];
                    }
                    configPath = Path.of(v);
                }
                default -> {
                    if (a.startsWith("-") && a.length() > 1) {
                        throw new ConfigException("Nieznana opcja: " + a + "\n\n" + USAGE);
                    }
                    if (positional != null) {
                        throw new ConfigException("Podano dwa katalogi pozycyjne (" + positional + " i " + a + ").\nUżyj jednego.\n\n" + USAGE);
                    }
                    positional = Path.of(a);
                }
            }
        }
        return new CliOptions(positional, archive, help, configPath, headless);
    }

    public Path downloadDir() { return downloadDir; }
    public boolean archive() { return archiveMode; }
    public boolean help() { return help; }
    public Path configPath() { return configPath; }
    /** null = brak nadpisanego; true/false = jawna flaga z komendy */
    public Boolean headlessOverride() { return headlessOverride; }

    public static String usage() { return USAGE; }
}

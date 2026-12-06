package pl.bzowski;

import java.nio.file.Path;

/** Wejście aplikacyjne: parsowanie → konfiguracja → browser → logowanie → pętla. */
public final class App {

    private App() {
    }

    public static void main(String[] args) {
        long t0 = System.currentTimeMillis();
        int code = 1;
        boolean doneHelp = false;
        try {
            CliOptions opts = CliOptions.parse(args);
            boolean help = opts.help();
            if (help) {
                System.out.print(CliOptions.usage());
                code = 0;
                doneHelp = true;
                return;
            }

            Config cfg = Config.load(opts.configPath());
            String dirArg = opts.downloadDir() == null ? null : opts.downloadDir().toString();
            cfg.validate(opts.archive(), dirArg);
            Path downloadDir = opts.archive() ? null : cfg.resolveDownloadDir(dirArg);

            Log.inf("Start — tryb: " + (opts.archive() ? "CZYSZCZENIE (--archive)"
                    : ("POBIERANIE do " + downloadDir)));

            try (BrowserSession session = BrowserSession.open(cfg, opts.headlessOverride(), downloadDir)) {
                Login.ensureLoggedIn(session, cfg);
                AutomationRunner runner = new AutomationRunner(session, cfg, downloadDir);
                if (opts.archive()) {
                    runner.runArchiveLoop();
                } else {
                    runner.runDownloadLoop();
                }
                code = 0;
            }
        } catch (ConfigException e) {
            code = 4;
            Log.err("Konfiguracja/argumenty: " + e.getMessage());
        } catch (LoginBlockedException e) {
            code = 2;
            Log.err(e.getMessage());
        } catch (StuckException e) {
            code = 3;
            Log.err(e.getMessage());
        } catch (ActionFailedException e) {
            code = 1;
            Log.err(e.getMessage());
        } catch (IllegalStateException e) {
            // np. przerwany sen (Ctrl+C)
            code = 130;
            Log.warn("Przerwano: " + e.getMessage());
        } finally {
            if (!doneHelp) {
                long secs = (System.currentTimeMillis() - t0) / 1000L;
                Log.inf("Zakończyłem po " + secs + " s");
            }
        }
        if (!"HELP".equals(Thread.currentThread().getName())) {
            System.exit(code);
        }
    }
}

package pl.bzowski;

/** Awaryjne zatrzymanie pętli (zakleszczenie, budżet, powtórzy się nieobsłużone zdjecie) — kod wyjścia 3. */
public class StuckException extends RuntimeException {
    public StuckException(String message) { super(message); }
    public StuckException(String message, Throwable cause) { super(message, cause); }
}

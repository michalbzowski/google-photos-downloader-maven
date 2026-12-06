package pl.bzowski;

/** PhotoPrism niedostępne albo odpowiedź niejasna — zdjęcie traktujemy jako NIEZWERYFIKOWANE (nie usuwamy). */
public class PhotoPrismUnavailableException extends RuntimeException {
    public PhotoPrismUnavailableException(String message) { super(message); }
    public PhotoPrismUnavailableException(String message, Throwable cause) { super(message, cause); }
}

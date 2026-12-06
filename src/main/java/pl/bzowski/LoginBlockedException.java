package pl.bzowski;

/** Logowanie zablokowane (2FA/CAPTCHA/brak danych) — kod wyjścia 2, wymaga człowieka. */
public class LoginBlockedException extends RuntimeException {
    public LoginBlockedException(String message) { super(message); }
    public LoginBlockedException(String message, Throwable cause) { super(message, cause); }
}

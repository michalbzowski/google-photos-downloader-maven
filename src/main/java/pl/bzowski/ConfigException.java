package pl.bzowski;

/** Błąd konfiguracji lub argumentów — kod wyjścia 4. */
public class ConfigException extends RuntimeException {
    public ConfigException(String message) { super(message); }
    public ConfigException(String message, Throwable cause) { super(message, cause); }
}

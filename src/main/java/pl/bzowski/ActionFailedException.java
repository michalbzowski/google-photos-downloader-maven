package pl.bzowski;

/** Nieudane działanie UI po wyczerpaniu lokalnych prób — kod wyjścia 1. */
public class ActionFailedException extends RuntimeException {
    public ActionFailedException(String message) { super(message); }
    public ActionFailedException(String message, Throwable cause) { super(message, cause); }
}

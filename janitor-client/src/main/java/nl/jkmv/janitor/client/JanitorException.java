package nl.jkmv.janitor.client;

/** De janitor heeft een foutstatus teruggegeven. De melding bevat de response van de janitor. */
public class JanitorException extends RuntimeException {

    private final int status;

    public JanitorException(int status, String message, Throwable cause) {
        super("Janitor gaf status " + status + ": " + message, cause);
        this.status = status;
    }

    public int status() {
        return status;
    }
}

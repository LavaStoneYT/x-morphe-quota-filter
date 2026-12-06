package app.morphe.extension.newx.pornfilter.model;

/** A failed model request, classified so callers know whether to retry, fall back, or treat it as a verdict. */
public final class ModelException extends Exception {
    public enum Kind {
        /** timeout, IO error, 429 or 5xx: retry with backoff and allow fallback to the next model. */
        RETRYABLE,
        /** the provider's own input safety filter blocked the request: itself a strong signal, never retried. */
        SAFETY_BLOCK,
        /** other 4xx (bad key, bad request): not retried, fallback allowed. */
        REJECTED,
        /** the response could not be understood. */
        PARSE
    }

    public final Kind kind;

    public ModelException(Kind kind, String message) {
        super(message);
        this.kind = kind;
    }

    public ModelException(Kind kind, String message, Throwable cause) {
        super(message, cause);
        this.kind = kind;
    }
}

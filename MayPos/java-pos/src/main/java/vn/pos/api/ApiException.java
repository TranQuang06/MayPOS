package vn.pos.api;

/** Safe user-facing error; never carries raw HTTP responses, credentials or JWTs. */
public final class ApiException extends RuntimeException {
    private final int status;
    private final String code;
    private final boolean outcomeUnknown;

    public ApiException(int status, String code, String message, boolean outcomeUnknown) {
        super(message);
        this.status = status;
        this.code = code;
        this.outcomeUnknown = outcomeUnknown;
    }

    public int status() { return status; }
    public String code() { return code; }
    public boolean outcomeUnknown() { return outcomeUnknown; }
}

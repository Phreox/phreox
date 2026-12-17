package talk.phreox.bot.client;

/**
 * Thrown when the Phreox REST API returns an unexpected non-2xx response or cannot be reached.
 */
public final class PhreoxApiException extends RuntimeException {

    private final int statusCode;
    private final String path;
    private final String responseBody;

    public PhreoxApiException(int statusCode, String path, String responseBody) {
        super("Phreox API error HTTP " + statusCode + " on " + path + (responseBody == null || responseBody.isBlank() ? "" : ": " + responseBody));
        this.statusCode = statusCode;
        this.path = path;
        this.responseBody = responseBody == null ? "" : responseBody;
    }

    public PhreoxApiException(String path, Throwable cause) {
        super("Phreox API request failed on " + path + ": " + cause.getMessage(), cause);
        this.statusCode = 0;
        this.path = path;
        this.responseBody = "";
    }

    public int statusCode() {
        return statusCode;
    }

    public String path() {
        return path;
    }

    public String responseBody() {
        return responseBody;
    }
}

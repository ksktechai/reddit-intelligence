package com.example.reddit.reddit;

public class RedditClientException extends RuntimeException {
    private final int httpStatus;

    public RedditClientException(String message) {
        this(message, 0);
    }

    public RedditClientException(String message, int httpStatus) {
        super(message);
        this.httpStatus = httpStatus;
    }

    public RedditClientException(String message, Throwable cause) {
        super(message, cause);
        this.httpStatus = 0;
    }

    /** The provider's HTTP status when the failure was an HTTP error response, otherwise 0. */
    public int httpStatus() {
        return httpStatus;
    }

    /** True when the key was rejected or is out of credits, so further calls would fail as well. */
    public boolean blocksFurtherCalls() {
        return httpStatus == 401 || httpStatus == 402;
    }
}

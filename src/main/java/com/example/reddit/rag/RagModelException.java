package com.example.reddit.rag;

public class RagModelException extends RuntimeException {
    public RagModelException(String message) {
        super(message);
    }

    public RagModelException(String message, Throwable cause) {
        super(message, cause);
    }
}

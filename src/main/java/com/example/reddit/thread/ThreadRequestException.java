package com.example.reddit.thread;

import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.util.Map;

/** A thread request failure carrying an HTTP status and a JSON {@code {"status","error"}} body. */
public class ThreadRequestException extends WebApplicationException {

    public ThreadRequestException(int status, String message) {
        super(message, Response.status(status)
                .type(MediaType.APPLICATION_JSON)
                .entity(Map.of("status", status, "error", message))
                .build());
    }

    static ThreadRequestException badRequest(String message) {
        return new ThreadRequestException(400, message);
    }

    static ThreadRequestException unprocessable(String message) {
        return new ThreadRequestException(422, message);
    }
}

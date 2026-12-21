package org.adnan.travner.exception;

/**
 * The AI provider could not answer: no API key, an error status, a network failure, or an
 * unreadable reply. Answered with 503 so the client can say so and offer a retry. Never cached.
 */
public class AiUnavailableException extends RuntimeException {

    public AiUnavailableException(String message) {
        super(message);
    }

    public AiUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}

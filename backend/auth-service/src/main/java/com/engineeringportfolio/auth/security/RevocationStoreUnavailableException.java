package com.engineeringportfolio.auth.security;

public class RevocationStoreUnavailableException extends RuntimeException {

    public RevocationStoreUnavailableException(String message) {
        super(message);
    }

    public RevocationStoreUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
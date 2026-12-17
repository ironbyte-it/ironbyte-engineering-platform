package com.engineeringportfolio.auth.entity;

/**
 * Application authorization roles.
 * Client representation matches Angular {@code User.role} ('admin' | 'user').
 */
public enum Role {
    USER("user"),
    ADMIN("admin");

    private final String clientValue;

    Role(String clientValue) {
        this.clientValue = clientValue;
    }

    public String getClientValue() {
        return clientValue;
    }

    public String getSpringAuthority() {
        return "ROLE_" + name();
    }
}

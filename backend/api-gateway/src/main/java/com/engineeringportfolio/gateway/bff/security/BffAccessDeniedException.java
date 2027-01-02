package com.engineeringportfolio.gateway.bff.security;

/**
 * Accès refusé à un champ GraphQL protégé (ex. {@code dashboardStats} sans rôle admin).
 * Traduit en erreur GraphQL avec le code {@code FORBIDDEN}.
 */
public class BffAccessDeniedException extends RuntimeException {

    public BffAccessDeniedException(String message) {
        super(message);
    }
}

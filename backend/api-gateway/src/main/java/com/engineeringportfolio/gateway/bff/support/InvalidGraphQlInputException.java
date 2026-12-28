package com.engineeringportfolio.gateway.bff.support;

/**
 * Paramètre GraphQL invalide (slug, filtre, pagination, locale) détecté avant tout appel
 * au service aval. Traduit en erreur GraphQL {@code BAD_USER_INPUT}.
 */
public class InvalidGraphQlInputException extends RuntimeException {

    public InvalidGraphQlInputException(String message) {
        super(message);
    }
}

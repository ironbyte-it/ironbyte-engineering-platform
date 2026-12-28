package com.engineeringportfolio.gateway.bff.security;

/**
 * Identité issue du JWT validé en amont par {@code JwtValidationFilter} et
 * {@code TokenRevocationCheckFilter}, exposée aux resolvers via le contexte GraphQL.
 *
 * @param id   sujet du JWT ({@code sub})
 * @param role rôle applicatif du claim {@code role} ({@code admin} ou {@code user})
 */
public record GraphQlUser(String id, String role) {

    public boolean isAdmin() {
        return "admin".equalsIgnoreCase(role);
    }
}

package com.engineeringportfolio.auth.security;

public record AuthPrincipal(
        Long userId,
        String email,
        String username,
        String role
) {}

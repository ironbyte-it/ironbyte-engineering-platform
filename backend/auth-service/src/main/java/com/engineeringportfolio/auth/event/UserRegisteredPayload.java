package com.engineeringportfolio.auth.event;

public record UserRegisteredPayload(
        Long userId,
        String username,
        String email,
        String role
) {}

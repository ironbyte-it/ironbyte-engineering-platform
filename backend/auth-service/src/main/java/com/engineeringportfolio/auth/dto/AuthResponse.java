package com.engineeringportfolio.auth.dto;

public record AuthResponse(
        UserDto user,
        String accessToken,
        String token,
        String tokenType,
        long expiresIn
) {
    public static AuthResponse of(UserDto user, String accessToken, long expiresIn) {
        return new AuthResponse(user, accessToken, accessToken, "Bearer", expiresIn);
    }
}

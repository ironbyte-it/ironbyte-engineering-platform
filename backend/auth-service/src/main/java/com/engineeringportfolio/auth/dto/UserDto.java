package com.engineeringportfolio.auth.dto;

import com.engineeringportfolio.auth.entity.User;

public record UserDto(
        Long id,
        String username,
        String email,
        String role,
        String avatarUrl
) {
    public static UserDto fromEntity(User user) {
        return new UserDto(
                user.getId(),
                user.getUsername(),
                user.getEmail(),
                user.getRole().getClientValue(),
                user.getAvatarUrl()
        );
    }
}

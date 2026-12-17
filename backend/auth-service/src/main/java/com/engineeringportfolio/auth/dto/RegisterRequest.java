package com.engineeringportfolio.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RegisterRequest(
        @NotBlank(message = "username is required")
        @Size(min = 2, max = 80, message = "username must be between 2 and 80 characters")
        String username,

        @NotBlank(message = "email is required")
        @Email(message = "must be a well-formed email address")
        String email,

        @NotBlank(message = "password is required")
        @Size(min = 8, max = 128, message = "password must be between 8 and 128 characters")
        String password
) {}

package com.engineeringportfolio.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record UpdateUserRoleRequest(
        @NotBlank(message = "role is required")
        @Pattern(regexp = "(?i)^(user|admin)$", message = "role must be 'user' or 'admin'")
        String role
) {}

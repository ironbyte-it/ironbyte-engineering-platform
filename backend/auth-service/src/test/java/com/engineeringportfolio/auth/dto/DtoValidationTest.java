package com.engineeringportfolio.auth.dto;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class DtoValidationTest {

    private static Validator validator;

    @BeforeAll
    static void setUp() {
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            validator = factory.getValidator();
        }
    }

    @Test
    void loginRequestAcceptsValidInput() {
        LoginRequest req = new LoginRequest("user@example.com", "Password123!");
        Set<ConstraintViolation<LoginRequest>> violations = validator.validate(req);
        assertThat(violations).isEmpty();
    }

    @Test
    void loginRequestRejectsBlankEmail() {
        LoginRequest req = new LoginRequest("   ", "Password123!");
        Set<ConstraintViolation<LoginRequest>> violations = validator.validate(req);
        assertThat(violations).hasSize(2);
        assertThat(violations).extracting(v -> v.getMessage())
                .contains("email is required", "must be a well-formed email address");
    }

    @Test
    void loginRequestRejectsInvalidEmail() {
        LoginRequest req = new LoginRequest("not-an-email", "Password123!");
        Set<ConstraintViolation<LoginRequest>> violations = validator.validate(req);
        assertThat(violations).hasSize(1);
        assertThat(violations.iterator().next().getMessage()).isEqualTo("must be a well-formed email address");
    }

    @Test
    void loginRequestRejectsBlankPassword() {
        LoginRequest req = new LoginRequest("user@example.com", "   ");
        Set<ConstraintViolation<LoginRequest>> violations = validator.validate(req);
        assertThat(violations).hasSize(1);
        assertThat(violations.iterator().next().getMessage()).isEqualTo("password is required");
    }

    @Test
    void registerRequestAcceptsValidInput() {
        RegisterRequest req = new RegisterRequest("Alice", "alice@example.com", "StrongPass123!");
        Set<ConstraintViolation<RegisterRequest>> violations = validator.validate(req);
        assertThat(violations).isEmpty();
    }

    @Test
    void registerRequestRejectsShortUsername() {
        RegisterRequest req = new RegisterRequest("A", "alice@example.com", "StrongPass123!");
        Set<ConstraintViolation<RegisterRequest>> violations = validator.validate(req);
        assertThat(violations).anyMatch(v -> v.getMessage().contains("between 2 and 80"));
    }

    @Test
    void registerRequestRejectsShortPassword() {
        RegisterRequest req = new RegisterRequest("Alice", "alice@example.com", "short");
        Set<ConstraintViolation<RegisterRequest>> violations = validator.validate(req);
        assertThat(violations).anyMatch(v -> v.getMessage().contains("between 8 and 128"));
    }

    @Test
    void registerRequestRejectsInvalidEmail() {
        RegisterRequest req = new RegisterRequest("Alice", "not-an-email", "StrongPass123!");
        Set<ConstraintViolation<RegisterRequest>> violations = validator.validate(req);
        assertThat(violations).anyMatch(v -> v.getMessage().contains("well-formed"));
    }

    @Test
    void updateUserRoleRequestAcceptsValidRoles() {
        assertThat(validator.validate(new UpdateUserRoleRequest("user"))).isEmpty();
        assertThat(validator.validate(new UpdateUserRoleRequest("admin"))).isEmpty();
        assertThat(validator.validate(new UpdateUserRoleRequest("ADMIN"))).isEmpty();
    }

    @Test
    void updateUserRoleRequestRejectsInvalidRole() {
        Set<ConstraintViolation<UpdateUserRoleRequest>> violations = validator.validate(new UpdateUserRoleRequest("moderator"));
        assertThat(violations).hasSize(1);
        assertThat(violations.iterator().next().getMessage()).isEqualTo("role must be 'user' or 'admin'");
    }

    @Test
    void updateUserRoleRequestRejectsBlankRole() {
        Set<ConstraintViolation<UpdateUserRoleRequest>> violations = validator.validate(new UpdateUserRoleRequest("   "));
        assertThat(violations).hasSize(2);
        assertThat(violations).extracting(v -> v.getMessage())
                .contains("role is required", "role must be 'user' or 'admin'");
    }

    @Test
    void updateUserStatusRequestAcceptsNullAndBoolean() {
        // null is rejected by @NotNull
        assertThat(validator.validate(new UpdateUserStatusRequest(null))).hasSize(1);
        assertThat(validator.validate(new UpdateUserStatusRequest(true))).isEmpty();
        assertThat(validator.validate(new UpdateUserStatusRequest(false))).isEmpty();
    }

    @Test
    void refreshTokenRequestRejectsBlankToken() {
        Set<ConstraintViolation<RefreshTokenRequest>> violations = validator.validate(new RefreshTokenRequest("   "));
        assertThat(violations).hasSize(1);
        assertThat(violations.iterator().next().getMessage()).isEqualTo("refreshToken is required");
    }

    @Test
    void refreshTokenRequestAcceptsValidToken() {
        Set<ConstraintViolation<RefreshTokenRequest>> violations = validator.validate(new RefreshTokenRequest("some-token"));
        assertThat(violations).isEmpty();
    }
}

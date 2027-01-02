package com.engineeringportfolio.auth.exception;

import com.engineeringportfolio.auth.dto.ApiErrorResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class GlobalExceptionHandlerTest {

    private GlobalExceptionHandler handler;
    private MockHttpServletRequest request;

    @BeforeEach
    void setUp() {
        handler = new GlobalExceptionHandler();
        request = new MockHttpServletRequest();
    }

    @Test
    void handleApiExceptionReturnsCorrectStructure() {
        ApiException ex = new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Invalid email or password");
        ResponseEntity<ApiErrorResponse> response = handler.handleApiException(ex, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        ApiErrorResponse body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.status()).isEqualTo(401);
        assertThat(body.code()).isEqualTo("INVALID_CREDENTIALS");
        assertThat(body.message()).isEqualTo("Invalid email or password");
        assertThat(body.timestamp()).isNotNull();
        assertThat(body.path()).isEqualTo("");
        assertThat(body.details()).isEmpty();
    }

    @Test
    void handleUnexpectedReturns500AndGenericMessage() {
        ResponseEntity<ApiErrorResponse> response = handler.handleUnexpected(
                new RuntimeException("db connection failed"), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        ApiErrorResponse body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.status()).isEqualTo(500);
        assertThat(body.code()).isEqualTo("INTERNAL_SERVER_ERROR");
        assertThat(body.message()).isEqualTo("An unexpected internal error occurred");
        // Must not leak the raw exception message to the client
        assertThat(body.message()).doesNotContain("db connection failed");
    }

    @Test
    void handleMissingParamReturns400() {
        org.springframework.web.bind.MissingServletRequestParameterException ex =
                new org.springframework.web.bind.MissingServletRequestParameterException("email", "String");
        ResponseEntity<ApiErrorResponse> response = handler.handleMissingParam(ex, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        ApiErrorResponse body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.status()).isEqualTo(400);
        assertThat(body.code()).isEqualTo("MISSING_PARAMETER");
    }

    @Test
    void handleAccessDeniedReturns403() {
        ResponseEntity<ApiErrorResponse> response = handler.handleAccessDenied(
                new org.springframework.security.access.AccessDeniedException("forbidden"), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        ApiErrorResponse body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.status()).isEqualTo(403);
        assertThat(body.code()).isEqualTo("ACCESS_DENIED");
    }

    @Test
    void apiErrorResponseRecordIsImmutable() {
        ApiErrorResponse.FieldErrorDetail detail = new ApiErrorResponse.FieldErrorDetail("email", "must be well-formed");
        assertThat(detail.field()).isEqualTo("email");
        assertThat(detail.reason()).isEqualTo("must be well-formed");

        ApiErrorResponse response = new ApiErrorResponse(
                Instant.now(), 400, "Bad Request", "VALIDATION_FAILED", "Invalid input",
                "/api/v1/auth/login", java.util.List.of(detail)
        );
        assertThat(response.details()).containsExactly(detail);
    }
}

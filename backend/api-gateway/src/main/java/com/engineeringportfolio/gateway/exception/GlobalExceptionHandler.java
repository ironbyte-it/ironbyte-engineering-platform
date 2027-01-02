package com.engineeringportfolio.gateway.exception;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.ServerWebInputException;

import java.time.Instant;

/**
 * Gestionnaire d'erreurs global pour l'API Gateway.
 *
 * <p>Toutes les réponses d'erreur suivent le format RFC 7807 (Problem Details for HTTP APIs)
 * afin d'être cohérentes avec les microservices backend. Aucun détail d'implémentation ni
 * stack trace n'est exposé au client.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ProblemDetail> handleResponseStatus(
            ResponseStatusException ex, ServerWebExchange exchange) {

        org.springframework.http.HttpStatusCode code = ex.getStatusCode();
        HttpStatus status = HttpStatus.valueOf(code.value());
        ProblemDetail body = new ProblemDetail(
                Instant.now(),
                status.value(),
                status.getReasonPhrase(),
                status.name(),
                ex.getReason() != null ? ex.getReason() : "An error occurred",
                exchange.getRequest().getURI().toString()
        );
        return ResponseEntity.status(status).body(body);
    }

    @ExceptionHandler(ServerWebInputException.class)
    public ResponseEntity<ProblemDetail> handleInput(
            ServerWebInputException ex, ServerWebExchange exchange) {

        ProblemDetail body = new ProblemDetail(
                Instant.now(),
                HttpStatus.BAD_REQUEST.value(),
                HttpStatus.BAD_REQUEST.getReasonPhrase(),
                "MALFORMED_REQUEST_BODY",
                "Malformed request body",
                exchange.getRequest().getURI().toString()
        );
        return ResponseEntity.badRequest().body(body);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> handleUnexpected(
            Exception ex, ServerWebExchange exchange) {

        // Log détaillé côté serveur (non exposé au client)
        log.error("Unhandled exception at {}", exchange.getRequest().getURI(), ex);

        ProblemDetail body = new ProblemDetail(
                Instant.now(),
                HttpStatus.INTERNAL_SERVER_ERROR.value(),
                HttpStatus.INTERNAL_SERVER_ERROR.getReasonPhrase(),
                "INTERNAL_SERVER_ERROR",
                "An unexpected internal error occurred",
                exchange.getRequest().getURI().toString()
        );
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(body);
    }

    /**
     * Modèle de réponse d'erreur conforme RFC 7807.
     */
    public record ProblemDetail(
            Instant timestamp,
            int status,
            String error,
            String code,
            String message,
            String path
    ) {}
}

package com.engineeringportfolio.gateway.bff.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** Langue parlée (contrat REST portfolio-service). */
@JsonIgnoreProperties(ignoreUnknown = true)
public record Language(
        Long id,
        String name,
        String level,
        int percentage,
        String flag
) {
}

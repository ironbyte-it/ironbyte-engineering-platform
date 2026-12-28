package com.engineeringportfolio.gateway.bff.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** Certification (contrat REST portfolio-service). */
@JsonIgnoreProperties(ignoreUnknown = true)
public record Certification(
        Long id,
        String name,
        String issuer,
        String date,
        String link
) {
}

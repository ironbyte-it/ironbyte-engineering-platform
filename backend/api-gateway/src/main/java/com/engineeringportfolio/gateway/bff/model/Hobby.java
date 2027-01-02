package com.engineeringportfolio.gateway.bff.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** Centre d'intérêt (contrat REST portfolio-service). */
@JsonIgnoreProperties(ignoreUnknown = true)
public record Hobby(
        Long id,
        String name,
        String icon
) {
}

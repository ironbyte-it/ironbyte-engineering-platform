package com.engineeringportfolio.gateway.bff.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** Compétence technique (contrat REST portfolio-service). */
@JsonIgnoreProperties(ignoreUnknown = true)
public record Skill(
        Long id,
        String name,
        String category,
        int level
) {
}

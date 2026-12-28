package com.engineeringportfolio.gateway.bff.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** Compétence comportementale (contrat REST portfolio-service). */
@JsonIgnoreProperties(ignoreUnknown = true)
public record SoftSkill(
        Long id,
        String title,
        String description,
        String icon
) {
}

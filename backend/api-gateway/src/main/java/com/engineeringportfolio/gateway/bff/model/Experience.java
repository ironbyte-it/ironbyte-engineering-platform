package com.engineeringportfolio.gateway.bff.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;
import java.util.Objects;

/** Expérience professionnelle ou formation (contrat REST portfolio-service). */
@JsonIgnoreProperties(ignoreUnknown = true)
public record Experience(
        Long id,
        String type,
        String role,
        String company,
        String period,
        String description,
        List<String> technologies,
        boolean isCurrent
) {
    public Experience {
        technologies = technologies == null
                ? List.of()
                : technologies.stream().filter(Objects::nonNull).toList();
    }
}

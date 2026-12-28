package com.engineeringportfolio.gateway.bff.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;
import java.util.Objects;

/** Carte de valeurs (contrat REST portfolio-service). */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ValueCard(
        Long id,
        String title,
        String description,
        String svgIcon,
        List<String> tags
) {
    public ValueCard {
        tags = tags == null
                ? List.of()
                : tags.stream().filter(Objects::nonNull).toList();
    }
}

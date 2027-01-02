package com.engineeringportfolio.gateway.bff.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;
import java.util.Objects;

/** Projet du portfolio (contrat REST portfolio-service). */
@JsonIgnoreProperties(ignoreUnknown = true)
public record Project(
        Long id,
        String slug,
        String title,
        String shortDescription,
        String description,
        List<String> technologies,
        String category,
        boolean featured,
        String imageUrl,
        String githubUrl,
        String demoUrl,
        String youtubeUrl,
        String architecture,
        String challenges
) {
    public Project {
        technologies = technologies == null
                ? List.of()
                : technologies.stream().filter(Objects::nonNull).toList();
    }
}

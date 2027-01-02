package com.engineeringportfolio.gateway.bff.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;
import java.util.Objects;

/**
 * Profil public du portfolio (contrat REST portfolio-service).
 *
 * <p>Les champs localisés ({@code title}, {@code description}) sont déjà traduits par le
 * service aval selon l'en-tête {@code Accept-Language} transmis par le BFF.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record Profile(
        String firstName,
        String lastName,
        String title,
        String description,
        List<String> techStack,
        String email,
        String phone,
        String location,
        String linkedin,
        String github
) {
    public Profile {
        techStack = techStack == null
                ? List.of()
                : techStack.stream().filter(Objects::nonNull).toList();
    }
}

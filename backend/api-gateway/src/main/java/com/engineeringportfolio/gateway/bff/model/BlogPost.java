package com.engineeringportfolio.gateway.bff.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;
import java.util.Objects;

/**
 * Article de blog (contrat REST blog-community-service).
 *
 * <p>Les champs {@code comments} et {@code commentCount} du schéma GraphQL ne figurent pas
 * dans ce modèle : ils sont résolus paresseusement via un DataLoader (anti-N+1).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record BlogPost(
        Long id,
        String slug,
        String title,
        String excerpt,
        String content,
        String author,
        String publishedAt,
        int readingTime,
        List<String> tags,
        String coverImage
) {
    public BlogPost {
        tags = tags == null
                ? List.of()
                : tags.stream().filter(Objects::nonNull).toList();
    }
}

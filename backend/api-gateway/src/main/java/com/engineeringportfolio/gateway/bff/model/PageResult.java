package com.engineeringportfolio.gateway.bff.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;
import java.util.Objects;

/**
 * Réponse paginée standard des microservices ({@code { items, total, page, size, totalPages }}).
 *
 * <p>Ce type alimente directement les connexions GraphQL {@code ProjectConnection} et
 * {@code BlogPostConnection} (mêmes noms de champs).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PageResult<T>(
        List<T> items,
        int total,
        int page,
        int size,
        int totalPages
) {
    public PageResult {
        items = items == null ? List.of() : items.stream().filter(Objects::nonNull).toList();
    }

    public static <T> PageResult<T> empty(int page, int size) {
        return new PageResult<>(List.of(), 0, page, size, 0);
    }
}

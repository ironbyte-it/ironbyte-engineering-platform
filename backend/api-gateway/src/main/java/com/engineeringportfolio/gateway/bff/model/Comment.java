package com.engineeringportfolio.gateway.bff.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;
import java.util.Objects;

/**
 * Commentaire d'un article de blog (contrat REST blog-community-service).
 *
 * <p>{@code postId} sert uniquement au regroupement côté BFF (DataLoader) et n'est pas
 * exposé dans le schéma GraphQL. {@code replies} permet les fils de discussion imbriqués.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record Comment(
        Long id,
        Long postId,
        String authorName,
        String content,
        String createdAt,
        List<Comment> replies
) {
    public Comment {
        replies = replies == null
                ? List.of()
                : replies.stream().filter(Objects::nonNull).toList();
    }
}

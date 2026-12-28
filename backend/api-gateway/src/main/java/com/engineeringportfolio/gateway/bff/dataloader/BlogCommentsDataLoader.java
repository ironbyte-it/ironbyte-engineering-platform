package com.engineeringportfolio.gateway.bff.dataloader;

import com.engineeringportfolio.gateway.bff.client.BlogBffClient;
import com.engineeringportfolio.gateway.bff.model.Comment;
import org.dataloader.BatchLoaderEnvironment;
import org.springframework.graphql.execution.BatchLoaderRegistry;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * DataLoader anti-N+1 pour {@code BlogPost.comments}.
 *
 * <p>Pour une requête demandant les commentaires de N articles, Spring GraphQL fournit
 * tous les identifiants d'articles à la fois : un seul appel HTTP
 * {@code GET /api/v1/blog/comments?postIds=...} est émis, puis les résultats sont
 * redistribués par article (liste vide si l'article n'a pas de commentaire).
 *
 * <p>Le {@code correlationId} de la requête est passé en contexte de clé
 * ({@code DataLoader.load(id, correlationId)}) afin d'être propagé à l'appel aval.
 */
@Component
public class BlogCommentsDataLoader {

    public static final String LOADER_NAME = "commentsByPostId";

    private final BlogBffClient blogClient;

    public BlogCommentsDataLoader(BatchLoaderRegistry registry, BlogBffClient blogClient) {
        this.blogClient = blogClient;
        registry.<Long, List<Comment>>forName(LOADER_NAME)
                .registerMappedBatchLoader((postIds, environment) -> {
                    String correlationId = extractCorrelationId(environment);
                    Set<Long> requestedIds = new LinkedHashSet<>(postIds);
                    return blogClient.findCommentsByPostIds(requestedIds, correlationId)
                            .map(byPost -> {
                                Map<Long, List<Comment>> result = new LinkedHashMap<>();
                                for (Long postId : requestedIds) {
                                    result.put(postId, byPost.getOrDefault(postId, List.of()));
                                }
                                return result;
                            });
                });
    }

    private static String extractCorrelationId(BatchLoaderEnvironment environment) {
        Map<Object, Object> contexts = environment.getKeyContexts();
        if (contexts != null) {
            for (Object value : contexts.values()) {
                if (value instanceof String correlationId && !correlationId.isBlank()) {
                    return correlationId;
                }
            }
        }
        return null;
    }
}

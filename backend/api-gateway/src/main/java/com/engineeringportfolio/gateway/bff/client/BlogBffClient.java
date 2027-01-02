package com.engineeringportfolio.gateway.bff.client;

import com.engineeringportfolio.gateway.bff.config.BffClientConfig;
import com.engineeringportfolio.gateway.bff.model.BlogPost;
import com.engineeringportfolio.gateway.bff.model.Comment;
import com.engineeringportfolio.gateway.bff.model.PageResult;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * Client REST du BFF vers {@code blog-community-service}.
 *
 * <p>Contrat attendu (service aval) :
 * <ul>
 *   <li>{@code GET /api/v1/blog/posts?tag=&page=&size=}</li>
 *   <li>{@code GET /api/v1/blog/posts/{slug}}</li>
 *   <li>{@code GET /api/v1/blog/comments?postIds=1,2,3} : commentaires de plusieurs
 *       articles en un seul appel (utilisé par le DataLoader anti-N+1)</li>
 * </ul>
 */
@Component
public class BlogBffClient {

    static final String SERVICE = "blog";

    private static final String POSTS_PATH = "/api/v1/blog/posts";
    private static final String COMMENTS_PATH = "/api/v1/blog/comments";

    private final WebClient webClient;

    public BlogBffClient(@Qualifier(BffClientConfig.BLOG_WEB_CLIENT) WebClient webClient) {
        this.webClient = webClient;
    }

    public Mono<PageResult<BlogPost>> findPosts(String tag,
                                                int page,
                                                int size,
                                                String locale,
                                                String correlationId) {
        return BffWebClientSupport.get(webClient, SERVICE,
                uri -> {
                    uri.path(POSTS_PATH)
                            .queryParam("page", page)
                            .queryParam("size", size);
                    if (tag != null && !tag.isBlank()) {
                        uri.queryParam("tag", tag);
                    }
                    return uri.build();
                },
                new ParameterizedTypeReference<PageResult<BlogPost>>() {
                },
                locale, correlationId, false);
    }

    /**
     * Retourne {@link Mono#empty()} si l'article n'existe pas (404 amont).
     */
    public Mono<BlogPost> findPostBySlug(String slug, String locale, String correlationId) {
        return BffWebClientSupport.get(webClient, SERVICE,
                uri -> uri.path(POSTS_PATH + "/{slug}").build(slug),
                new ParameterizedTypeReference<BlogPost>() {
                },
                locale, correlationId, true);
    }

    /**
     * Charge les commentaires de plusieurs articles en un seul appel HTTP et les
     * regroupe par identifiant d'article (clé toujours présente, liste vide si aucun
     * commentaire) pour alimenter le DataLoader.
     */
    public Mono<Map<Long, List<Comment>>> findCommentsByPostIds(Collection<Long> postIds,
                                                                String correlationId) {
        if (postIds == null || postIds.isEmpty()) {
            return Mono.just(Map.of());
        }
        String ids = postIds.stream()
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(TreeSet::new))
                .stream()
                .map(String::valueOf)
                .collect(Collectors.joining(","));
        if (ids.isEmpty()) {
            return Mono.just(Map.of());
        }

        return BffWebClientSupport.get(webClient, SERVICE,
                        uri -> uri.path(COMMENTS_PATH).queryParam("postIds", ids).build(),
                        new ParameterizedTypeReference<List<Comment>>() {
                        },
                        null, correlationId, false)
                .map(comments -> {
                    Map<Long, List<Comment>> grouped = new LinkedHashMap<>();
                    for (Comment comment : comments) {
                        if (comment != null && comment.postId() != null) {
                            grouped.computeIfAbsent(comment.postId(), key -> new java.util.ArrayList<>())
                                    .add(comment);
                        }
                    }
                    return grouped;
                });
    }
}

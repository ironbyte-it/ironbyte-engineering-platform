package com.engineeringportfolio.gateway.bff.resolver;

import com.engineeringportfolio.gateway.bff.client.BlogBffClient;
import com.engineeringportfolio.gateway.bff.model.BlogPost;
import com.engineeringportfolio.gateway.bff.model.PageResult;
import com.engineeringportfolio.gateway.bff.support.BffInputs;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.stereotype.Controller;
import reactor.core.publisher.Mono;

/**
 * Requêtes GraphQL du blog (liste paginée/filtrable et détail par slug).
 *
 * <p>Les commentaires ne sont pas chargés ici : ils sont résolus à la demande via le
 * DataLoader anti-N+1 ({@link BlogPostFieldResolver}).
 */
@Controller
public class BlogQuery {

    private static final int DEFAULT_POSTS_SIZE = 10;

    private final BlogBffClient blogClient;

    public BlogQuery(BlogBffClient blogClient) {
        this.blogClient = blogClient;
    }

    @QueryMapping
    public Mono<PageResult<BlogPost>> blogPosts(@Argument("tag") String tag,
                                                @Argument("page") Integer page,
                                                @Argument("size") Integer size,
                                                @Argument("locale") String locale,
                                                @ContextValue("correlationId") String correlationId) {
        String validTag = BffInputs.filter(tag, "tag");
        int validPage = BffInputs.page(page, 0);
        int validSize = BffInputs.size(size, DEFAULT_POSTS_SIZE);
        String validLocale = BffInputs.locale(locale);
        return blogClient.findPosts(validTag, validPage, validSize, validLocale, correlationId);
    }

    @QueryMapping
    public Mono<BlogPost> blogPost(@Argument("slug") String slug,
                                   @Argument("locale") String locale,
                                   @ContextValue("correlationId") String correlationId) {
        String validSlug = BffInputs.slug(slug);
        String validLocale = BffInputs.locale(locale);
        return blogClient.findPostBySlug(validSlug, validLocale, correlationId);
    }
}

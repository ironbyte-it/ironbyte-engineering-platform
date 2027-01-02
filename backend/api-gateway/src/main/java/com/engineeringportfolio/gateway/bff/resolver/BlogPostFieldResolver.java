package com.engineeringportfolio.gateway.bff.resolver;

import com.engineeringportfolio.gateway.bff.dataloader.BlogCommentsDataLoader;
import com.engineeringportfolio.gateway.bff.model.BlogPost;
import com.engineeringportfolio.gateway.bff.model.Comment;
import graphql.schema.DataFetchingEnvironment;
import org.dataloader.DataLoader;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.stereotype.Controller;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/**
 * Résolution des champs {@code BlogPost.comments} et {@code BlogPost.commentCount} via
 * le DataLoader {@code commentsByPostId}.
 *
 * <p>Pour N articles demandés dans une même requête, java-dataloader regroupe les clés
 * et déclenche un seul appel HTTP {@code GET /api/v1/blog/comments?postIds=...}. Les deux
 * champs partagent le même DataLoader et donc le même lot.
 */
@Controller
public class BlogPostFieldResolver {

    public BlogPostFieldResolver() {
    }

    @SchemaMapping(typeName = "BlogPost", field = "comments")
    public CompletionStage<List<Comment>> comments(BlogPost post,
                                                   @ContextValue("correlationId") String correlationId,
                                                   DataFetchingEnvironment environment) {
        if (post == null || post.id() == null) {
            return CompletableFuture.completedFuture(List.of());
        }
        DataLoader<Long, List<Comment>> loader = environment.getDataLoader(BlogCommentsDataLoader.LOADER_NAME);
        return loader.load(post.id(), correlationId);
    }

    @SchemaMapping(typeName = "BlogPost", field = "commentCount")
    public CompletionStage<Integer> commentCount(BlogPost post,
                                                 @ContextValue("correlationId") String correlationId,
                                                 DataFetchingEnvironment environment) {
        if (post == null || post.id() == null) {
            return CompletableFuture.completedFuture(0);
        }
        DataLoader<Long, List<Comment>> loader = environment.getDataLoader(BlogCommentsDataLoader.LOADER_NAME);
        return loader.load(post.id(), correlationId)
                .thenApply(comments -> comments == null ? 0 : comments.size());
    }
}

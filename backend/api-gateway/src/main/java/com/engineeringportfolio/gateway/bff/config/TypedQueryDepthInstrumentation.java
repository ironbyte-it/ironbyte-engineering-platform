package com.engineeringportfolio.gateway.bff.config;

import graphql.ErrorType;
import graphql.GraphQLError;
import graphql.GraphqlErrorBuilder;
import graphql.analysis.MaxQueryDepthInstrumentation;
import graphql.execution.AbortExecutionException;

import java.util.List;
import java.util.Map;

/**
 * Variante de {@link MaxQueryDepthInstrumentation} qui renvoie une erreur GraphQL typée
 * ({@code extensions.code = QUERY_TOO_DEEP}) au lieu d'un simple message.
 */
public class TypedQueryDepthInstrumentation extends MaxQueryDepthInstrumentation {

    public static final String ERROR_CODE = "QUERY_TOO_DEEP";

    public TypedQueryDepthInstrumentation(int maxDepth) {
        super(maxDepth);
    }

    @Override
    protected AbortExecutionException mkAbortException(int actual, int max) {
        GraphQLError error = GraphqlErrorBuilder.newError()
                .message("Query depth " + actual + " exceeds the maximum allowed depth of " + max)
                .errorType(ErrorType.ExecutionAborted)
                .extensions(Map.of(
                        "code", ERROR_CODE,
                        "actualDepth", actual,
                        "maxDepth", max))
                .build();
        return new AbortExecutionException(List.of(error));
    }
}

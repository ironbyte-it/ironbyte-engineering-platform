package com.engineeringportfolio.gateway.bff.config;

import graphql.ErrorType;
import graphql.GraphQLError;
import graphql.GraphqlErrorBuilder;
import graphql.analysis.MaxQueryComplexityInstrumentation;
import graphql.execution.AbortExecutionException;

import java.util.List;
import java.util.Map;

/**
 * Variante de {@link MaxQueryComplexityInstrumentation} qui renvoie une erreur GraphQL
 * typée ({@code extensions.code = QUERY_TOO_COMPLEX}).
 */
public class TypedQueryComplexityInstrumentation extends MaxQueryComplexityInstrumentation {

    public static final String ERROR_CODE = "QUERY_TOO_COMPLEX";

    public TypedQueryComplexityInstrumentation(int maxComplexity) {
        super(maxComplexity);
    }

    @Override
    protected AbortExecutionException mkAbortException(int actual, int max) {
        GraphQLError error = GraphqlErrorBuilder.newError()
                .message("Query complexity " + actual + " exceeds the maximum allowed complexity of " + max)
                .errorType(ErrorType.ExecutionAborted)
                .extensions(Map.of(
                        "code", ERROR_CODE,
                        "actualComplexity", actual,
                        "maxComplexity", max))
                .build();
        return new AbortExecutionException(List.of(error));
    }
}

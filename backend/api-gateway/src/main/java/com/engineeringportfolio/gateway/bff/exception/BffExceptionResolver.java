package com.engineeringportfolio.gateway.bff.exception;

import com.engineeringportfolio.gateway.bff.client.BffClientException;
import com.engineeringportfolio.gateway.bff.security.BffAccessDeniedException;
import com.engineeringportfolio.gateway.bff.support.InvalidGraphQlInputException;
import graphql.ErrorType;
import graphql.GraphQLError;
import graphql.GraphqlErrorBuilder;
import graphql.schema.DataFetchingEnvironment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.graphql.execution.DataFetcherExceptionResolverAdapter;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;

/**
 * Traduit les exceptions des resolvers BFF en erreurs GraphQL contrôlées.
 *
 * <p>Extensions exposées : {@code code} (toujours), {@code service} et {@code status}
 * pour les erreurs amont. Aucun message interne, aucune URL de service ni stack trace
 * n'est renvoyé au client ; les détails techniques sont journalisés côté serveur avec
 * la corrélation de la requête.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class BffExceptionResolver extends DataFetcherExceptionResolverAdapter {

    private static final Logger log = LoggerFactory.getLogger(BffExceptionResolver.class);

    @Override
    protected GraphQLError resolveToSingleError(Throwable ex, DataFetchingEnvironment environment) {
        Throwable cause = unwrap(ex);
        String correlationId = correlationId(environment);

        if (cause instanceof InvalidGraphQlInputException invalid) {
            return error(environment, ErrorType.ValidationError, invalid.getMessage(),
                    extensions("BAD_USER_INPUT"));
        }

        if (cause instanceof BffAccessDeniedException denied) {
            return error(environment, ErrorType.DataFetchingException, denied.getMessage(),
                    extensions("FORBIDDEN"));
        }

        if (cause instanceof BffClientException clientError) {
            Map<String, Object> extensions = extensions(clientError.code());
            extensions.put("service", clientError.service());
            extensions.put("status", clientError.kind() == BffClientException.Kind.UNAVAILABLE
                    ? 503
                    : clientError.upstreamStatus() > 0 ? clientError.upstreamStatus() : 503);
            if (clientError.kind() == BffClientException.Kind.UNAVAILABLE) {
                log.warn("BFF upstream unavailable service={} correlationId={}: {}",
                        clientError.service(), correlationId, clientError.getMessage());
            } else {
                log.warn("BFF upstream error service={} status={} correlationId={}: {}",
                        clientError.service(), clientError.upstreamStatus(), correlationId,
                        clientError.getMessage());
            }
            return error(environment, ErrorType.DataFetchingException, clientError.getMessage(), extensions);
        }

        log.error("Unexpected error in GraphQL resolver correlationId={}", correlationId, cause);
        return error(environment, ErrorType.DataFetchingException,
                "An unexpected error occurred", extensions("INTERNAL_ERROR"));
    }

    private static GraphQLError error(DataFetchingEnvironment environment,
                                      ErrorType errorType,
                                      String message,
                                      Map<String, Object> extensions) {
        return GraphqlErrorBuilder.newError(environment)
                .message(message)
                .errorType(errorType)
                .extensions(extensions)
                .build();
    }

    private static Map<String, Object> extensions(String code) {
        Map<String, Object> extensions = new LinkedHashMap<>();
        extensions.put("code", code);
        return extensions;
    }

    private static Throwable unwrap(Throwable throwable) {
        Throwable current = throwable;
        while ((current instanceof CompletionException || current instanceof ExecutionException)
                && current.getCause() != null) {
            current = current.getCause();
        }
        return current;
    }

    private static String correlationId(DataFetchingEnvironment environment) {
        try {
            Object value = environment.getGraphQlContext().get("correlationId");
            return value != null ? value.toString() : "unknown";
        } catch (RuntimeException ex) {
            return "unknown";
        }
    }
}

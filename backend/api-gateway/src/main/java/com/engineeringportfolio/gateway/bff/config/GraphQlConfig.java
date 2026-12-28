package com.engineeringportfolio.gateway.bff.config;

import com.engineeringportfolio.gateway.config.GatewayProperties;
import graphql.execution.instrumentation.ChainedInstrumentation;
import graphql.execution.instrumentation.Instrumentation;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

/**
 * Configuration de la protection GraphQL (défense en profondeur contre les requêtes
 * abusives / DoS applicatif) :
 * <ul>
 *   <li>profondeur maximale : {@code app.graphql.max-query-depth} (défaut 6) ;</li>
 *   <li>complexité maximale : {@code app.graphql.max-query-complexity} (défaut 150) ;</li>
 *   <li>introspection désactivée si {@code app.graphql.introspection-enabled=false}.</li>
 * </ul>
 *
 * <p>Les trois contrôles sont regroupés dans une {@link ChainedInstrumentation} unique
 * collectée automatiquement par Spring Boot pour construire le {@code GraphQlSource}.
 */
@Configuration
public class GraphQlConfig {

    private static final int DEFAULT_MAX_DEPTH = 6;
    private static final int DEFAULT_MAX_COMPLEXITY = 150;

    @Bean
    public Instrumentation bffGraphQlInstrumentation(GatewayProperties properties) {
        var graphql = properties.graphql();
        int maxDepth = graphql != null && graphql.maxQueryDepth() > 0
                ? graphql.maxQueryDepth()
                : DEFAULT_MAX_DEPTH;
        int maxComplexity = graphql != null && graphql.maxQueryComplexity() > 0
                ? graphql.maxQueryComplexity()
                : DEFAULT_MAX_COMPLEXITY;
        boolean introspectionEnabled = graphql != null && graphql.introspectionEnabled();

        return new ChainedInstrumentation(List.of(
                new TypedQueryDepthInstrumentation(maxDepth),
                new TypedQueryComplexityInstrumentation(maxComplexity),
                new IntrospectionGuardInstrumentation(introspectionEnabled)
        ));
    }
}

package com.engineeringportfolio.gateway.bff.security;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.graphql.server.WebGraphQlInterceptor;
import org.springframework.graphql.server.WebGraphQlRequest;
import org.springframework.graphql.server.WebGraphQlResponse;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Injecte le contexte de requête dans le contexte GraphQL :
 * <ul>
 *   <li>{@code correlationId} : repris de l'attribut {@code X-Correlation-ID} posé par
 *       {@code CorrelationIdFilter}, transmis aux services aval par les clients BFF ;</li>
 *   <li>{@code user} (optionnel) : identité issue du JWT déjà validé et vérifié contre
 *       la liste de révocation (attributs {@code jwt.userId}/{@code jwt.role}).</li>
 * </ul>
 *
 * <p>Aucune validation de jeton n'est refaite ici : {@code JwtValidationFilter} (−700) et
 * {@code TokenRevocationCheckFilter} (−600) s'exécutent avant l'endpoint GraphQL. Pour
 * {@code /graphql}, un jeton absent laisse passer en mode anonyme (requêtes publiques),
 * tandis qu'un jeton fourni mais invalide est rejeté en 401 avant d'atteindre GraphQL.
 */
@Component
@Order(20)
public class GraphQlContextInterceptor implements WebGraphQlInterceptor {

    public static final String CORRELATION_ID_HEADER = "X-Correlation-ID";
    public static final String CORRELATION_ID_KEY = "correlationId";
    public static final String USER_KEY = "user";

    private static final String JWT_USER_ID_ATTRIBUTE = "jwt.userId";
    private static final String JWT_ROLE_ATTRIBUTE = "jwt.role";

    @Override
    public Mono<WebGraphQlResponse> intercept(WebGraphQlRequest request, Chain chain) {
        Map<String, Object> attributes = request.getAttributes();

        String correlationId = request.getHeaders().getFirst(CORRELATION_ID_HEADER);
        if (correlationId == null || correlationId.isBlank()) {
            Object attribute = attributes.get(CORRELATION_ID_HEADER);
            correlationId = attribute instanceof String value && !value.isBlank() ? value : null;
        }
        if (correlationId == null) {
            correlationId = UUID.randomUUID().toString();
        }

        String userId = asNonBlankString(attributes.get(JWT_USER_ID_ATTRIBUTE));
        GraphQlUser user = userId != null
                ? new GraphQlUser(userId, asNonBlankString(attributes.get(JWT_ROLE_ATTRIBUTE)))
                : null;

        Map<String, Object> contextValues = new HashMap<>();
        contextValues.put(CORRELATION_ID_KEY, correlationId);
        if (user != null) {
            contextValues.put(USER_KEY, user);
        }
        request.configureExecutionInput((input, builder) -> builder.graphQLContext(contextValues).build());

        return chain.next(request);
    }

    private static String asNonBlankString(Object value) {
        if (value == null) {
            return null;
        }
        String text = value.toString().trim();
        return text.isEmpty() ? null : text;
    }
}

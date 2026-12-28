package com.engineeringportfolio.gateway.bff.resolver;

import com.engineeringportfolio.gateway.bff.client.AnalyticsBffClient;
import com.engineeringportfolio.gateway.bff.model.DashboardStats;
import com.engineeringportfolio.gateway.bff.security.BffAccessDeniedException;
import com.engineeringportfolio.gateway.bff.security.GraphQlUser;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.stereotype.Controller;
import reactor.core.publisher.Mono;

/**
 * Requête GraphQL du tableau de bord administrateur.
 *
 * <p>Contrôle d'accès explicite : seul un utilisateur authentifié portant le rôle
 * {@code admin} dans le JWT validé peut appeler {@code analytics-service}. Les autres
 * cas produisent une erreur GraphQL {@code FORBIDDEN} sans appel aval.
 */
@Controller
public class DashboardQuery {

    private final AnalyticsBffClient analyticsClient;

    public DashboardQuery(AnalyticsBffClient analyticsClient) {
        this.analyticsClient = analyticsClient;
    }

    @QueryMapping
    public Mono<DashboardStats> dashboardStats(
            @ContextValue(value = "user", required = false) GraphQlUser user,
            @ContextValue("correlationId") String correlationId) {
        if (user == null || !user.isAdmin()) {
            return Mono.error(new BffAccessDeniedException("Administrator role required"));
        }
        return analyticsClient.findDashboardStats(correlationId);
    }
}

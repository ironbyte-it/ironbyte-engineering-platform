package com.engineeringportfolio.gateway.bff.client;

import com.engineeringportfolio.gateway.bff.config.BffClientConfig;
import com.engineeringportfolio.gateway.bff.model.DashboardStats;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

/**
 * Client REST du BFF vers {@code analytics-service}.
 *
 * <p>Contrat attendu : {@code GET /api/v1/analytics/dashboard} (agrégat
 * {@code DashboardStats} réservé aux administrateurs). Le BFF vérifie le rôle avant
 * d'appeler ce endpoint ; le service aval doit également contrôler l'accès.
 */
@Component
public class AnalyticsBffClient {

    static final String SERVICE = "analytics";

    private static final String DASHBOARD_PATH = "/api/v1/analytics/dashboard";

    private final WebClient webClient;

    public AnalyticsBffClient(@Qualifier(BffClientConfig.ANALYTICS_WEB_CLIENT) WebClient webClient) {
        this.webClient = webClient;
    }

    public Mono<DashboardStats> findDashboardStats(String correlationId) {
        return BffWebClientSupport.get(webClient, SERVICE,
                uri -> uri.path(DASHBOARD_PATH).build(),
                new ParameterizedTypeReference<DashboardStats>() {
                },
                null, correlationId, false);
    }
}

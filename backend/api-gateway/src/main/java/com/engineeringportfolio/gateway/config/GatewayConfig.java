package com.engineeringportfolio.gateway.config;

import com.engineeringportfolio.gateway.config.GatewayProperties.GatewayRouteConfig;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Configuration des routes de l'API Gateway.
 *
 * <p>Chaque route forward vers le microservice cible sur la base du préfixe
 * {@code /api/v1/*}. Aucun secret ni logique métier n'est contenu ici.
 */
@Configuration
public class GatewayConfig {

    private final GatewayRouteConfig routes;

    public GatewayConfig(GatewayProperties properties) {
        this.routes = properties.gateway();
    }

    @Bean
    public RouteLocator apiGatewayRoutes(RouteLocatorBuilder builder) {
        return builder.routes()
                // Auth service
                .route("auth-route", r -> r.path("/api/v1/auth/**")
                        .uri(routes.auth()))
                // Portfolio service
                .route("portfolio-route", r -> r.path("/api/v1/portfolio/**")
                        .uri(routes.portfolio()))
                // Projects read API (frontend endpoint /api/v1/projects)
                .route("projects-route", r -> r.path("/api/v1/projects/**")
                        .uri(routes.portfolio()))
                // Blog & community service
                .route("blog-route", r -> r.path("/api/v1/blog/**")
                        .uri(routes.blog()))
                // Community/forum API (frontend endpoint /api/v1/community)
                .route("community-route", r -> r.path("/api/v1/community/**")
                        .uri(routes.blog()))
                // Media service
                .route("media-route", r -> r.path("/api/v1/media/**")
                        .uri(routes.media()))
                // Contact & notification service
                .route("contact-route", r -> r.path("/api/v1/contact/**")
                        .uri(routes.contact()))
                // Analytics service
                .route("analytics-route", r -> r.path("/api/v1/analytics/**")
                        .uri(routes.analytics()))
                // Note: /graphql is handled locally by Spring for GraphQL (BFF),
                // it is intentionally NOT declared as a gateway route.
                .build();
    }
}

package com.engineeringportfolio.gateway.bff.resolver;

import com.engineeringportfolio.gateway.bff.client.PortfolioBffClient;
import com.engineeringportfolio.gateway.bff.model.Project;
import com.engineeringportfolio.gateway.bff.support.BffInputs;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.stereotype.Controller;
import reactor.core.publisher.Mono;

/**
 * Requête GraphQL de détail d'un projet par son slug.
 *
 * <p>Un slug absent des services aval (404) produit {@code null} (champ nullable du
 * schéma), sans exposer d'erreur technique au client.
 */
@Controller
public class ProjectQuery {

    private final PortfolioBffClient portfolioClient;

    public ProjectQuery(PortfolioBffClient portfolioClient) {
        this.portfolioClient = portfolioClient;
    }

    @QueryMapping
    public Mono<Project> project(@Argument("slug") String slug,
                                 @Argument("locale") String locale,
                                 @ContextValue("correlationId") String correlationId) {
        String validSlug = BffInputs.slug(slug);
        String validLocale = BffInputs.locale(locale);
        return portfolioClient.findProjectBySlug(validSlug, validLocale, correlationId);
    }
}

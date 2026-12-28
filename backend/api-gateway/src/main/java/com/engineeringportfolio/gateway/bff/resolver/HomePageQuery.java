package com.engineeringportfolio.gateway.bff.resolver;

import com.engineeringportfolio.gateway.bff.client.BlogBffClient;
import com.engineeringportfolio.gateway.bff.client.PortfolioBffClient;
import com.engineeringportfolio.gateway.bff.model.BlogPost;
import com.engineeringportfolio.gateway.bff.model.HomePage;
import com.engineeringportfolio.gateway.bff.model.PageResult;
import com.engineeringportfolio.gateway.bff.model.Profile;
import com.engineeringportfolio.gateway.bff.model.Project;
import com.engineeringportfolio.gateway.bff.model.Skill;
import com.engineeringportfolio.gateway.bff.support.BffInputs;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.stereotype.Controller;
import reactor.core.publisher.Mono;

import java.util.List;

/**
 * Agrégation GraphQL de la page d'accueil.
 *
 * <p>Les quatre appels REST (profil, compétences, projets mis en avant, derniers
 * articles) sont exécutés en parallèle puis combinés. Aucune logique métier n'est
 * dupliquée : le BFF ne fait qu'orchestrer et assembler les réponses des services.
 */
@Controller
public class HomePageQuery {

    static final int FEATURED_PROJECTS_LIMIT = 6;
    static final int LATEST_POSTS_LIMIT = 3;

    private final PortfolioBffClient portfolioClient;
    private final BlogBffClient blogClient;

    public HomePageQuery(PortfolioBffClient portfolioClient, BlogBffClient blogClient) {
        this.portfolioClient = portfolioClient;
        this.blogClient = blogClient;
    }

    @QueryMapping
    public Mono<HomePage> homePage(@Argument("locale") String locale,
                                   @ContextValue("correlationId") String correlationId) {
        String normalizedLocale = BffInputs.locale(locale);

        Mono<Profile> profile = portfolioClient.findProfile(normalizedLocale, correlationId);
        Mono<List<Skill>> skills = portfolioClient.findSkills(correlationId);
        Mono<List<Project>> featuredProjects = portfolioClient
                .findProjects(null, true, 0, FEATURED_PROJECTS_LIMIT, normalizedLocale, correlationId)
                .map(PageResult::items);
        Mono<List<BlogPost>> latestPosts = blogClient
                .findPosts(null, 0, LATEST_POSTS_LIMIT, normalizedLocale, correlationId)
                .map(PageResult::items);

        return Mono.zip(profile, skills, featuredProjects, latestPosts)
                .map(results -> new HomePage(
                        results.getT1(),
                        results.getT2(),
                        results.getT3(),
                        results.getT4()
                ));
    }
}

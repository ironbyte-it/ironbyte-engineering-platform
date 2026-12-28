package com.engineeringportfolio.gateway.bff.client;

import com.engineeringportfolio.gateway.bff.config.BffClientConfig;
import com.engineeringportfolio.gateway.bff.model.Certification;
import com.engineeringportfolio.gateway.bff.model.Experience;
import com.engineeringportfolio.gateway.bff.model.Hobby;
import com.engineeringportfolio.gateway.bff.model.Language;
import com.engineeringportfolio.gateway.bff.model.PageResult;
import com.engineeringportfolio.gateway.bff.model.Profile;
import com.engineeringportfolio.gateway.bff.model.Project;
import com.engineeringportfolio.gateway.bff.model.Skill;
import com.engineeringportfolio.gateway.bff.model.SoftSkill;
import com.engineeringportfolio.gateway.bff.model.ValueCard;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.util.List;

/**
 * Client REST du BFF vers {@code portfolio-service}.
 *
 * <p>Contrat attendu (service aval) :
 * <ul>
 *   <li>{@code GET /api/v1/portfolio/profile}</li>
 *   <li>{@code GET /api/v1/portfolio/skills}, {@code /soft-skills}, {@code /languages},
 *       {@code /hobbies}, {@code /experiences}, {@code /certifications}, {@code /values}</li>
 *   <li>{@code GET /api/v1/projects?category=&featured=&page=&size=}</li>
 *   <li>{@code GET /api/v1/projects/{slug}}</li>
 * </ul>
 *
 * <p>Aucune logique métier : simple traduction HTTP → modèle GraphQL.
 */
@Component
public class PortfolioBffClient {

    static final String SERVICE = "portfolio";

    private static final String PROFILE_PATH = "/api/v1/portfolio/profile";
    private static final String SKILLS_PATH = "/api/v1/portfolio/skills";
    private static final String SOFT_SKILLS_PATH = "/api/v1/portfolio/soft-skills";
    private static final String LANGUAGES_PATH = "/api/v1/portfolio/languages";
    private static final String HOBBIES_PATH = "/api/v1/portfolio/hobbies";
    private static final String EXPERIENCES_PATH = "/api/v1/portfolio/experiences";
    private static final String CERTIFICATIONS_PATH = "/api/v1/portfolio/certifications";
    private static final String VALUES_PATH = "/api/v1/portfolio/values";
    private static final String PROJECTS_PATH = "/api/v1/projects";

    private final WebClient webClient;

    public PortfolioBffClient(@Qualifier(BffClientConfig.PORTFOLIO_WEB_CLIENT) WebClient webClient) {
        this.webClient = webClient;
    }

    public Mono<Profile> findProfile(String locale, String correlationId) {
        return BffWebClientSupport.get(webClient, SERVICE,
                uri -> uri.path(PROFILE_PATH).build(),
                new ParameterizedTypeReference<>() {
                },
                locale, correlationId, false);
    }

    public Mono<List<Skill>> findSkills(String correlationId) {
        return BffWebClientSupport.get(webClient, SERVICE,
                uri -> uri.path(SKILLS_PATH).build(),
                new ParameterizedTypeReference<List<Skill>>() {
                },
                null, correlationId, false);
    }

    public Mono<List<SoftSkill>> findSoftSkills(String locale, String correlationId) {
        return BffWebClientSupport.get(webClient, SERVICE,
                uri -> uri.path(SOFT_SKILLS_PATH).build(),
                new ParameterizedTypeReference<>() {
                },
                locale, correlationId, false);
    }

    public Mono<List<Language>> findLanguages(String locale, String correlationId) {
        return BffWebClientSupport.get(webClient, SERVICE,
                uri -> uri.path(LANGUAGES_PATH).build(),
                new ParameterizedTypeReference<>() {
                },
                locale, correlationId, false);
    }

    public Mono<List<Hobby>> findHobbies(String locale, String correlationId) {
        return BffWebClientSupport.get(webClient, SERVICE,
                uri -> uri.path(HOBBIES_PATH).build(),
                new ParameterizedTypeReference<>() {
                },
                locale, correlationId, false);
    }

    public Mono<List<Experience>> findExperiences(String locale, String correlationId) {
        return BffWebClientSupport.get(webClient, SERVICE,
                uri -> uri.path(EXPERIENCES_PATH).build(),
                new ParameterizedTypeReference<>() {
                },
                locale, correlationId, false);
    }

    public Mono<List<Certification>> findCertifications(String correlationId) {
        return BffWebClientSupport.get(webClient, SERVICE,
                uri -> uri.path(CERTIFICATIONS_PATH).build(),
                new ParameterizedTypeReference<List<Certification>>() {
                },
                null, correlationId, false);
    }

    public Mono<List<ValueCard>> findValues(String locale, String correlationId) {
        return BffWebClientSupport.get(webClient, SERVICE,
                uri -> uri.path(VALUES_PATH).build(),
                new ParameterizedTypeReference<>() {
                },
                locale, correlationId, false);
    }

    public Mono<PageResult<Project>> findProjects(String category,
                                                  Boolean featured,
                                                  int page,
                                                  int size,
                                                  String locale,
                                                  String correlationId) {
        return BffWebClientSupport.get(webClient, SERVICE,
                uri -> {
                    uri.path(PROJECTS_PATH)
                            .queryParam("page", page)
                            .queryParam("size", size);
                    if (category != null && !category.isBlank()) {
                        uri.queryParam("category", category);
                    }
                    if (featured != null) {
                        uri.queryParam("featured", featured);
                    }
                    return uri.build();
                },
                new ParameterizedTypeReference<PageResult<Project>>() {
                },
                locale, correlationId, false);
    }

    /**
     * Retourne {@link Mono#empty()} si le projet n'existe pas (404 amont).
     */
    public Mono<Project> findProjectBySlug(String slug, String locale, String correlationId) {
        return BffWebClientSupport.get(webClient, SERVICE,
                uri -> uri.path(PROJECTS_PATH + "/{slug}").build(slug),
                new ParameterizedTypeReference<Project>() {
                },
                locale, correlationId, true);
    }
}

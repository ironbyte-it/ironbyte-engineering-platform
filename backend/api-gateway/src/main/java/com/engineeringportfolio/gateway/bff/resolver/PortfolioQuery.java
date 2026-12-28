package com.engineeringportfolio.gateway.bff.resolver;

import com.engineeringportfolio.gateway.bff.client.PortfolioBffClient;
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
import com.engineeringportfolio.gateway.bff.support.BffInputs;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.stereotype.Controller;
import reactor.core.publisher.Mono;

import java.util.List;

/**
 * Requêtes GraphQL du domaine portfolio (profil, compétences, expériences, projets).
 *
 * <p>Chaque méthode valide ses entrées puis délègue directement au client REST de
 * {@code portfolio-service} en propageant la corrélation et la locale.
 */
@Controller
public class PortfolioQuery {

    private static final int DEFAULT_PROJECTS_SIZE = 12;

    private final PortfolioBffClient portfolioClient;

    public PortfolioQuery(PortfolioBffClient portfolioClient) {
        this.portfolioClient = portfolioClient;
    }

    @QueryMapping
    public Mono<Profile> profile(@Argument("locale") String locale,
                                 @ContextValue("correlationId") String correlationId) {
        return portfolioClient.findProfile(BffInputs.locale(locale), correlationId);
    }

    @QueryMapping
    public Mono<List<Skill>> skills(@ContextValue("correlationId") String correlationId) {
        return portfolioClient.findSkills(correlationId);
    }

    @QueryMapping
    public Mono<List<SoftSkill>> softSkills(@Argument("locale") String locale,
                                            @ContextValue("correlationId") String correlationId) {
        return portfolioClient.findSoftSkills(BffInputs.locale(locale), correlationId);
    }

    @QueryMapping
    public Mono<List<Language>> languages(@Argument("locale") String locale,
                                          @ContextValue("correlationId") String correlationId) {
        return portfolioClient.findLanguages(BffInputs.locale(locale), correlationId);
    }

    @QueryMapping
    public Mono<List<Hobby>> hobbies(@Argument("locale") String locale,
                                     @ContextValue("correlationId") String correlationId) {
        return portfolioClient.findHobbies(BffInputs.locale(locale), correlationId);
    }

    @QueryMapping
    public Mono<List<Experience>> experiences(@Argument("locale") String locale,
                                              @ContextValue("correlationId") String correlationId) {
        return portfolioClient.findExperiences(BffInputs.locale(locale), correlationId);
    }

    @QueryMapping
    public Mono<List<Certification>> certifications(@ContextValue("correlationId") String correlationId) {
        return portfolioClient.findCertifications(correlationId);
    }

    @QueryMapping
    public Mono<List<ValueCard>> values(@Argument("locale") String locale,
                                        @ContextValue("correlationId") String correlationId) {
        return portfolioClient.findValues(BffInputs.locale(locale), correlationId);
    }

    @QueryMapping
    public Mono<PageResult<Project>> projects(@Argument("category") String category,
                                              @Argument("featured") Boolean featured,
                                              @Argument("page") Integer page,
                                              @Argument("size") Integer size,
                                              @Argument("locale") String locale,
                                              @ContextValue("correlationId") String correlationId) {
        String validCategory = BffInputs.filter(category, "category");
        int validPage = BffInputs.page(page, 0);
        int validSize = BffInputs.size(size, DEFAULT_PROJECTS_SIZE);
        String validLocale = BffInputs.locale(locale);
        return portfolioClient.findProjects(
                validCategory, featured, validPage, validSize, validLocale, correlationId);
    }
}

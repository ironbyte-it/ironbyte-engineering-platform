package com.engineeringportfolio.gateway.bff;

import com.engineeringportfolio.gateway.bff.client.AnalyticsBffClient;
import com.engineeringportfolio.gateway.bff.client.BffClientException;
import com.engineeringportfolio.gateway.bff.client.BlogBffClient;
import com.engineeringportfolio.gateway.bff.client.PortfolioBffClient;
import com.engineeringportfolio.gateway.bff.model.BlogPost;
import com.engineeringportfolio.gateway.bff.model.Comment;
import com.engineeringportfolio.gateway.bff.model.DashboardStats;
import com.engineeringportfolio.gateway.bff.model.PageResult;
import com.engineeringportfolio.gateway.bff.model.Profile;
import com.engineeringportfolio.gateway.bff.model.Project;
import com.engineeringportfolio.gateway.bff.model.Skill;
import com.engineeringportfolio.gateway.security.client.JwksClient;
import com.fasterxml.jackson.databind.JsonNode;
import io.jsonwebtoken.Jwts;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cloud.gateway.route.Route;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@SpringBootTest(properties = {
        "app.graphql.introspection-enabled=false",
        "app.graphql.cache-enabled=false",
        "app.security.jwt.issuer=https://issuer.test",
        "app.security.jwt.audience=engineering-portfolio-api"
})
@AutoConfigureWebTestClient
@ActiveProfiles("test")
class GraphQlBffIntegrationTest {

    private static final String ISSUER = "https://issuer.test";
    private static final String AUDIENCE = "engineering-portfolio-api";

    private static KeyPair keyPair;

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private RouteLocator routeLocator;

    @MockitoBean
    private PortfolioBffClient portfolioClient;

    @MockitoBean
    private BlogBffClient blogClient;

    @MockitoBean
    private AnalyticsBffClient analyticsClient;

    @MockitoBean
    private JwksClient jwksClient;

    @MockitoBean
    private StringRedisTemplate redisTemplate;

    @BeforeAll
    static void generateKeys() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        keyPair = generator.generateKeyPair();
    }

    @BeforeEach
    void stubInfrastructure() {
        when(redisTemplate.execute(any(), anyList(), any(Object[].class))).thenReturn(1L);
        when(redisTemplate.hasKey(anyString())).thenReturn(false);
        when(jwksClient.getPublicKey("test-kid")).thenReturn(Mono.just(keyPair.getPublic()));
    }

    private JsonNode execute(String query, Map<String, Object> variables, String bearerToken, String correlationId) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("query", query);
        if (variables != null) {
            body.put("variables", variables);
        }
        WebTestClient.RequestBodySpec spec = webTestClient.post()
                .uri("/graphql")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Correlation-ID", correlationId);
        if (bearerToken != null) {
            spec = spec.header(HttpHeaders.AUTHORIZATION, "Bearer " + bearerToken);
        }
        byte[] raw = spec.bodyValue(body)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .returnResult()
                .getResponseBody();
        try {
            return new com.fasterxml.jackson.databind.ObjectMapper().readTree(raw);
        } catch (Exception ex) {
            throw new IllegalStateException("Invalid GraphQL JSON response", ex);
        }
    }

    private String token(String role) {
        Instant now = Instant.now();
        return Jwts.builder()
                .header().keyId("test-kid").and()
                .subject("user-99")
                .id(UUID.randomUUID().toString())
                .issuer(ISSUER)
                .audience().add(AUDIENCE).and()
                .issuedAt(Date.from(now.minus(1, ChronoUnit.MINUTES)))
                .expiration(Date.from(now.plus(1, ChronoUnit.HOURS)))
                .claim("role", role)
                .signWith(keyPair.getPrivate(), Jwts.SIG.RS256)
                .compact();
    }

    private static Profile profile() {
        return new Profile("Ada", "Lovelace", "Ingenieure logicielle", "Description",
                List.of("Java", "Spring"), "ada@example.com", "+33 6 00 00 00 00", "Paris",
                "https://linkedin.example/ada", "https://github.example/ada");
    }

    private static Project project(long id, String slug, String title, boolean featured) {
        return new Project(id, slug, title, "Short", "Long", List.of("Java", "AWS"), "Cloud",
                featured, "https://img.example/" + slug + ".png",
                "https://github.example/" + slug, "https://demo.example/" + slug, null,
                "Architecture", "Challenges");
    }

    private static BlogPost post(long id, String slug, String title) {
        return new BlogPost(id, slug, title, "Excerpt", "Content", "Ada",
                "2026-01-01T10:00:00Z", 5, List.of("Architecture"), "https://img.example/cover.png");
    }

    private static JsonNode errorCode(JsonNode body) {
        return body.path("errors").get(0).path("extensions").path("code");
    }

    @Test
    void routesExposeProjectsAndCommunityAndDoNotForwardGraphql() {
        List<Route> routes = routeLocator.getRoutes().collectList().block();
        assertThat(routes).isNotNull();
        Map<String, String> uriById = new LinkedHashMap<>();
        for (Route route : routes) {
            uriById.put(route.getId(), route.getUri().toString());
        }
        assertThat(uriById)
                .containsEntry("projects-route", "http://localhost:8082")
                .containsEntry("community-route", "http://localhost:8083")
                .doesNotContainKey("graphql-route");
    }

    @Test
    void homePageAggregatesServicesInParallelWithCorrelationAndLocale() {
        PageResult<Project> featured = new PageResult<>(List.of(project(10L, "cloud-platform", "Cloud Platform", true)), 1, 0, 6, 1);
        PageResult<BlogPost> latest = new PageResult<>(List.of(post(100L, "hexagonal-architecture", "Hexagonal Architecture")), 1, 0, 3, 1);
        when(portfolioClient.findProfile("en", "corr-home")).thenReturn(Mono.just(profile()));
        when(portfolioClient.findSkills("corr-home")).thenReturn(Mono.just(List.of(new Skill(1L, "Java", "Backend", 95))));
        when(portfolioClient.findProjects(isNull(), eq(true), eq(0), anyInt(), eq("en"), eq("corr-home")))
                .thenReturn(Mono.just(featured));
        when(blogClient.findPosts(isNull(), eq(0), anyInt(), eq("en"), eq("corr-home")))
                .thenReturn(Mono.just(latest));

        JsonNode body = execute("""
                {
                  homePage(locale: "en") {
                    profile { firstName lastName title techStack }
                    skills { id name category level }
                    featuredProjects { id slug title featured }
                    latestPosts { id slug title readingTime }
                  }
                }
                """, null, null, "corr-home");

        assertThat(body.path("errors").isMissingNode() || body.path("errors").isEmpty()).isTrue();
        JsonNode home = body.path("data").path("homePage");
        assertThat(home.path("profile").path("firstName").asText()).isEqualTo("Ada");
        assertThat(home.path("profile").path("techStack").get(1).asText()).isEqualTo("Spring");
        assertThat(home.path("skills").get(0).path("name").asText()).isEqualTo("Java");
        assertThat(home.path("featuredProjects").get(0).path("featured").asBoolean()).isTrue();
        assertThat(home.path("latestPosts").get(0).path("readingTime").asInt()).isEqualTo(5);

        verify(portfolioClient).findProfile("en", "corr-home");
        verify(portfolioClient).findSkills("corr-home");
        verify(portfolioClient).findProjects(isNull(), eq(true), eq(0), anyInt(), eq("en"), eq("corr-home"));
        verify(blogClient).findPosts(isNull(), eq(0), anyInt(), eq("en"), eq("corr-home"));
    }

    @Test
    void projectsQueryPassesFiltersAndReturnsConnection() {
        when(portfolioClient.findProjects("Cloud", true, 2, 12, "fr", "corr-proj"))
                .thenReturn(Mono.just(new PageResult<>(
                        List.of(project(10L, "cloud-platform", "Cloud Platform", true)), 13, 2, 12, 2)));

        JsonNode body = execute("""
                {
                  projects(category: "Cloud", featured: true, page: 2, size: 12) {
                    total page size totalPages
                    items { slug title featured technologies }
                  }
                }
                """, null, null, "corr-proj");

        JsonNode projects = body.path("data").path("projects");
        assertThat(projects.path("total").asInt()).isEqualTo(13);
        assertThat(projects.path("page").asInt()).isEqualTo(2);
        assertThat(projects.path("size").asInt()).isEqualTo(12);
        assertThat(projects.path("totalPages").asInt()).isEqualTo(2);
        assertThat(projects.path("items").get(0).path("slug").asText()).isEqualTo("cloud-platform");
        assertThat(projects.path("items").get(0).path("technologies").get(0).asText()).isEqualTo("Java");

        verify(portfolioClient).findProjects("Cloud", true, 2, 12, "fr", "corr-proj");
    }

    @Test
    void invalidPaginationAndLocaleAreRejectedBeforeCallingDownstream() {
        JsonNode sizeBody = execute("{ projects(size: 51) { total } }", null, null, "corr-invalid-1");
        assertThat(errorCode(sizeBody).asText()).isEqualTo("BAD_USER_INPUT");
        assertThat(sizeBody.path("errors").get(0).path("message").asText()).contains("size");

        JsonNode localeBody = execute("{ profile(locale: \"de\") { firstName } }", null, null, "corr-invalid-2");
        assertThat(errorCode(localeBody).asText()).isEqualTo("BAD_USER_INPUT");
        assertThat(localeBody.path("errors").get(0).path("message").asText()).contains("locale");

        verifyNoInteractions(portfolioClient);
    }

    @Test
    void projectReturnsNullWhenSlugDoesNotExist() {
        when(portfolioClient.findProjectBySlug("missing", "fr", "corr-missing")).thenReturn(Mono.empty());

        JsonNode body = execute("{ project(slug: \"missing\") { id slug } }", null, null, "corr-missing");

        assertThat(body.path("errors").isMissingNode() || body.path("errors").isEmpty()).isTrue();
        assertThat(body.path("data").path("project").isNull()).isTrue();
        verify(portfolioClient).findProjectBySlug("missing", "fr", "corr-missing");
    }

    @Test
    void invalidSlugIsRejectedBeforeCallingDownstream() {
        JsonNode body = execute("{ project(slug: \"../etc/passwd\") { id } }", null, null, "corr-slug");

        assertThat(errorCode(body).asText()).isEqualTo("BAD_USER_INPUT");
        verifyNoInteractions(portfolioClient);
    }

    @Test
    void blogPostsLoadCommentsThroughSingleBatchedDataLoaderCall() {
        BlogPost post1 = post(1L, "post-1", "Post 1");
        BlogPost post2 = post(2L, "post-2", "Post 2");
        BlogPost post3 = post(3L, "post-3", "Post 3");
        when(blogClient.findPosts(isNull(), eq(0), eq(10), eq("fr"), eq("corr-batch")))
                .thenReturn(Mono.just(new PageResult<>(List.of(post1, post2, post3), 3, 0, 10, 1)));
        when(blogClient.findCommentsByPostIds(anyCollection(), eq("corr-batch"))).thenAnswer(invocation -> {
            Collection<Long> ids = invocation.getArgument(0);
            Map<Long, List<Comment>> byPost = new LinkedHashMap<>();
            for (Long id : ids) {
                if (id == 2L) {
                    byPost.put(id, List.of());
                } else {
                    byPost.put(id, List.of(new Comment(
                            id * 10, id, "Auteur " + id, "Commentaire " + id,
                            "2026-01-02T10:00:00Z",
                            List.of(new Comment(id * 10 + 1, id, "Repondeur", "Merci", "2026-01-02T11:00:00Z", List.of())))));
                }
            }
            return Mono.just(byPost);
        });

        JsonNode body = execute("""
                {
                  blogPosts {
                    total
                    items {
                      id slug
                      comments { id authorName content replies { id authorName } }
                      commentCount
                    }
                  }
                }
                """, null, null, "corr-batch");

        assertThat(body.path("errors").isMissingNode() || body.path("errors").isEmpty()).isTrue();
        JsonNode items = body.path("data").path("blogPosts").path("items");
        assertThat(items).hasSize(3);
        assertThat(items.get(0).path("comments").get(0).path("authorName").asText()).isEqualTo("Auteur 1");
        assertThat(items.get(0).path("comments").get(0).path("replies").get(0).path("authorName").asText())
                .isEqualTo("Repondeur");
        assertThat(items.get(0).path("commentCount").asInt()).isEqualTo(1);
        assertThat(items.get(1).path("comments").isArray()).isTrue();
        assertThat(items.get(1).path("comments")).isEmpty();
        assertThat(items.get(1).path("commentCount").asInt()).isZero();
        assertThat(items.get(2).path("commentCount").asInt()).isEqualTo(1);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<Long>> idsCaptor = ArgumentCaptor.forClass(Collection.class);
        verify(blogClient, times(1)).findCommentsByPostIds(idsCaptor.capture(), eq("corr-batch"));
        assertThat(idsCaptor.getValue()).containsExactlyInAnyOrder(1L, 2L, 3L);
    }

    @Test
    void blogPostReturnsNullWhenSlugDoesNotExist() {
        when(blogClient.findPostBySlug("missing", "en", "corr-post")).thenReturn(Mono.empty());

        JsonNode body = execute("{ blogPost(slug: \"missing\", locale: \"en\") { id slug } }", null, null, "corr-post");

        assertThat(body.path("errors").isMissingNode() || body.path("errors").isEmpty()).isTrue();
        assertThat(body.path("data").path("blogPost").isNull()).isTrue();
        verify(blogClient).findPostBySlug("missing", "en", "corr-post");
    }

    @Test
    void upstreamUnavailableIsMappedToTypedErrorWithoutInternalDetails() {
        when(portfolioClient.findProfile(eq("fr"), eq("corr-up")))
                .thenReturn(Mono.error(BffClientException.unavailable("portfolio",
                        new RuntimeException("connect http://10.0.0.5:8082 refused"))));

        JsonNode body = execute("{ profile { firstName } }", null, null, "corr-up");

        JsonNode error = body.path("errors").get(0);
        assertThat(error.path("extensions").path("code").asText()).isEqualTo("UPSTREAM_UNAVAILABLE");
        assertThat(error.path("extensions").path("service").asText()).isEqualTo("portfolio");
        assertThat(error.path("extensions").path("status").asInt()).isEqualTo(503);
        assertThat(body.toString())
                .doesNotContain("10.0.0.5")
                .doesNotContain("RuntimeException")
                .doesNotContain("java.")
                .doesNotContain("refused");
        assertThat(body.path("data").isNull() || body.path("data").path("profile").isNull()).isTrue();
    }

    @Test
    void unexpectedResolverErrorIsMaskedAsInternalError() {
        when(portfolioClient.findSkills("corr-int"))
                .thenReturn(Mono.error(new IllegalStateException("secret jdbc url http://internal-db:5432")));

        JsonNode body = execute("{ skills { id name } }", null, null, "corr-int");

        JsonNode error = body.path("errors").get(0);
        assertThat(error.path("extensions").path("code").asText()).isEqualTo("INTERNAL_ERROR");
        assertThat(error.path("message").asText()).isEqualTo("An unexpected error occurred");
        assertThat(body.toString()).doesNotContain("secret").doesNotContain("internal-db").doesNotContain("jdbc");
    }

    @Test
    void queryExceedingMaximumDepthIsAbortedBeforeResolution() {
        JsonNode body = execute("""
                {
                  homePage {
                    latestPosts {
                      comments {
                        replies {
                          replies {
                            replies {
                              replies { id }
                            }
                          }
                        }
                      }
                    }
                  }
                }
                """, null, null, "corr-depth");

        assertThat(errorCode(body).asText()).isEqualTo("QUERY_TOO_DEEP");
        assertThat(body.path("errors").get(0).path("message").asText()).contains("depth");
        verifyNoInteractions(portfolioClient, blogClient);
    }

    @Test
    void queryExceedingMaximumComplexityIsAbortedBeforeResolution() {
        String fields = "id slug title shortDescription description technologies category featured "
                + "imageUrl githubUrl demoUrl youtubeUrl architecture challenges";
        StringBuilder query = new StringBuilder("query TooComplex { ");
        for (int i = 0; i < 12; i++) {
            query.append("p").append(i).append(": projects { items { ").append(fields).append(" } } ");
        }
        query.append("}");

        JsonNode body = execute(query.toString(), null, null, "corr-complex");

        assertThat(errorCode(body).asText()).isEqualTo("QUERY_TOO_COMPLEX");
        assertThat(body.path("errors").get(0).path("message").asText()).contains("complexity");
        verifyNoInteractions(portfolioClient);
    }

    @Test
    void introspectionIsBlockedWhenDisabledButTypenameIsAllowed() {
        JsonNode schemaBody = execute("{ __schema { types { name } } }", null, null, "corr-intro-1");
        assertThat(errorCode(schemaBody).asText()).isEqualTo("INTROSPECTION_DISABLED");
        assertThat(schemaBody.path("errors").get(0).path("message").asText()).contains("introspection is disabled");

        JsonNode typeBody = execute("{ __type(name: \"Query\") { name } }", null, null, "corr-intro-2");
        assertThat(errorCode(typeBody).asText()).isEqualTo("INTROSPECTION_DISABLED");

        JsonNode typenameBody = execute("{ __typename }", null, null, "corr-intro-3");
        assertThat(typenameBody.path("data").path("__typename").asText()).isEqualTo("Query");
    }

    @Test
    void dashboardStatsRequiresAdminRole() {
        JsonNode anonymous = execute("{ dashboardStats { totalProjects } }", null, null, "corr-dash-0");
        assertThat(errorCode(anonymous).asText()).isEqualTo("FORBIDDEN");

        JsonNode user = execute("{ dashboardStats { totalProjects } }", null, token("user"), "corr-dash-1");
        assertThat(errorCode(user).asText()).isEqualTo("FORBIDDEN");

        verifyNoInteractions(analyticsClient);
    }

    @Test
    void dashboardStatsReturnsAnalyticsDataForAdminToken() {
        when(analyticsClient.findDashboardStats("corr-dash-admin"))
                .thenReturn(Mono.just(new DashboardStats(8, 12, 30, 4, 25, 900, "2026-01-10T08:00:00Z")));

        JsonNode body = execute("""
                {
                  dashboardStats {
                    totalProjects totalPosts totalMessages unreadMessages
                    totalComments totalVisits generatedAt
                  }
                }
                """, null, token("admin"), "corr-dash-admin");

        assertThat(body.path("errors").isMissingNode() || body.path("errors").isEmpty()).isTrue();
        JsonNode stats = body.path("data").path("dashboardStats");
        assertThat(stats.path("totalProjects").asInt()).isEqualTo(8);
        assertThat(stats.path("totalPosts").asInt()).isEqualTo(12);
        assertThat(stats.path("unreadMessages").asInt()).isEqualTo(4);
        assertThat(stats.path("totalComments").asInt()).isEqualTo(25);
        assertThat(stats.path("generatedAt").asText()).isEqualTo("2026-01-10T08:00:00Z");

        verify(analyticsClient).findDashboardStats("corr-dash-admin");
    }

    @Test
    void graphqlRejectsInvalidBearerTokenWith401BeforeExecution() {
        webTestClient.post()
                .uri("/graphql")
                .contentType(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.AUTHORIZATION, "Bearer not-a-jwt")
                .bodyValue(Map.of("query", "{ __typename }"))
                .exchange()
                .expectStatus().isUnauthorized()
                .expectBody()
                .jsonPath("$.code").isEqualTo("INVALID_TOKEN");
    }

    @Test
    void protectedRestRouteStillRequiresToken() {
        webTestClient.get()
                .uri("/api/v1/portfolio/profile")
                .exchange()
                .expectStatus().isUnauthorized()
                .expectBody()
                .jsonPath("$.code").isEqualTo("MISSING_TOKEN");
    }

    @Test
    void healthProbesArePublicAndReportUp() {
        webTestClient.get()
                .uri("/health/live")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.status").isEqualTo("UP");

        webTestClient.get()
                .uri("/health/ready")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.status").isEqualTo("UP");

        verifyNoInteractions(jwksClient);
    }
}

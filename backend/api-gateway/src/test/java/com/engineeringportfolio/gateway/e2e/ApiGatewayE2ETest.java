package com.engineeringportfolio.gateway.e2e;

import com.engineeringportfolio.gateway.security.client.JwksClient;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.jsonwebtoken.Jwts;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * Tests de bout en bout du gateway : vrai serveur Netty (port aléatoire), vrais filtres
 * ({@code CorrelationIdFilter}, {@code SecurityHeadersFilter}, {@code RateLimitFilter},
 * {@code JwtValidationFilter}, {@code TokenRevocationCheckFilter}, Spring Security CORS),
 * vrais clients BFF WebClient et vrai routage Spring Cloud Gateway vers un serveur aval
 * HTTP de test. Seuls Redis et le JWKS distant sont simulés.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "app.graphql.introspection-enabled=false",
                "app.graphql.cache-enabled=false",
                "app.cors.allowed-origins=https://portfolio.example.com,https://admin.example.com",
                "app.security.jwt.issuer=https://issuer.test",
                "app.security.jwt.audience=engineering-portfolio-api",
                "management.endpoint.health.show-details=never",
                "management.health.redis.enabled=false"
        }
)
@ActiveProfiles("test")
class ApiGatewayE2ETest {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final String ISSUER = "https://issuer.test";
    private static final String AUDIENCE = "engineering-portfolio-api";
    private static final String KID = "e2e-kid";
    private static final String ALLOWED_ORIGIN = "https://portfolio.example.com";

    private static final HttpServer DOWNSTREAM;
    private static final int DOWNSTREAM_PORT;
    private static final Map<String, AtomicInteger> HITS = new ConcurrentHashMap<>();
    private static final Map<String, Headers> LAST_REQUEST_HEADERS = new ConcurrentHashMap<>();
    private static KeyPair keyPair;

    private static final String PROFILE_JSON = """
            {"firstName":"Ada","lastName":"Lovelace","title":"Ingenieure",
             "description":"Construit des systemes fiables","techStack":["Java","Spring"],
             "email":"ada@example.com","location":"Paris",
             "linkedin":"https://linkedin.example/ada","github":"https://github.example/ada"}
            """;

    private static final String SKILLS_JSON = """
            [{"id":1,"name":"Java","category":"Backend","level":95}]
            """;

    private static final String PROJECTS_JSON = """
            {"items":[{"id":10,"slug":"cloud-platform","title":"Cloud Platform",
             "shortDescription":"Court","description":"Long","technologies":["Java","AWS"],
             "category":"Cloud","featured":true,"imageUrl":"https://img.example/cloud.png",
             "githubUrl":"https://github.example/cloud","demoUrl":"https://demo.example/cloud"}],
             "total":1,"page":0,"size":6,"totalPages":1}
            """;

    private static final String POSTS_JSON = """
            {"items":[
              {"id":1,"slug":"hexagonal-architecture","title":"Hexagonal","excerpt":"Extrait",
               "content":"Contenu","author":"Ada","publishedAt":"2026-01-01T10:00:00Z",
               "readingTime":5,"tags":["Architecture"],"coverImage":"https://img.example/cover.png"},
              {"id":2,"slug":"spring-webflux","title":"WebFlux","excerpt":"Extrait 2",
               "content":"Contenu 2","author":"Ada","publishedAt":"2026-01-03T10:00:00Z",
               "readingTime":7,"tags":["Reactive"],"coverImage":"https://img.example/cover2.png"}
             ],"total":2,"page":0,"size":10,"totalPages":1}
            """;

    private static final String COMMENT_POST_1 = """
            {"id":11,"postId":1,"authorName":"Alice","content":"Premier","createdAt":"2026-01-02T10:00:00Z",
             "replies":[{"id":12,"postId":1,"authorName":"Bob","content":"Reponse","createdAt":"2026-01-02T11:00:00Z"}]}
            """;

    private static final String COMMENT_POST_2 = """
            {"id":21,"postId":2,"authorName":"Carol","content":"Deuxieme","createdAt":"2026-01-02T12:00:00Z"}
            """;

    private static final String DASHBOARD_JSON = """
            {"totalProjects":8,"totalPosts":12,"totalMessages":30,"unreadMessages":4,
             "totalComments":25,"totalVisits":900,"generatedAt":"2026-01-10T08:00:00Z"}
            """;

    static {
        try {
            DOWNSTREAM = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            DOWNSTREAM.setExecutor(Executors.newCachedThreadPool());
            DOWNSTREAM.createContext("/", ApiGatewayE2ETest::handleDownstream);
            DOWNSTREAM.start();
            DOWNSTREAM_PORT = DOWNSTREAM.getAddress().getPort();
        } catch (IOException ex) {
            throw new ExceptionInInitializerError(ex);
        }
    }

    @DynamicPropertySource
    static void downstreamUrls(DynamicPropertyRegistry registry) {
        String baseUrl = "http://127.0.0.1:" + DOWNSTREAM_PORT;
        registry.add("app.gateway.auth", () -> baseUrl);
        registry.add("app.gateway.portfolio", () -> baseUrl);
        registry.add("app.gateway.blog", () -> baseUrl);
        registry.add("app.gateway.media", () -> baseUrl);
        registry.add("app.gateway.contact", () -> baseUrl);
        registry.add("app.gateway.analytics", () -> baseUrl);
    }

    @LocalServerPort
    private int port;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private JwksClient jwksClient;

    @MockitoBean
    private StringRedisTemplate redisTemplate;

    private WebTestClient client;

    @BeforeAll
    static void generateKeys() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        keyPair = generator.generateKeyPair();
    }

    @AfterAll
    static void stopDownstream() {
        DOWNSTREAM.stop(0);
    }

    @BeforeEach
    void setUp() {
        HITS.clear();
        LAST_REQUEST_HEADERS.clear();
        when(redisTemplate.execute(any(), anyList(), any(Object[].class))).thenReturn(1L);
        when(redisTemplate.hasKey(anyString())).thenReturn(false);
        when(jwksClient.getPublicKey(KID)).thenReturn(Mono.just(keyPair.getPublic()));
        client = WebTestClient.bindToServer()
                .baseUrl("http://127.0.0.1:" + port)
                .responseTimeout(Duration.ofSeconds(15))
                .build();
    }

    // ------------------------------------------------------------------ downstream stub

    private static void handleDownstream(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        Headers headers = exchange.getRequestHeaders();
        LAST_REQUEST_HEADERS.put(path, headers);
        String correlationId = headers.getFirst("X-Correlation-ID");
        if (correlationId != null) {
            HITS.computeIfAbsent(path + "|" + correlationId, key -> new AtomicInteger())
                    .incrementAndGet();
        }

        switch (path) {
            case "/api/v1/portfolio/profile" -> sendJson(exchange, 200, PROFILE_JSON);
            case "/api/v1/portfolio/skills" -> sendJson(exchange, 200, SKILLS_JSON);
            case "/api/v1/projects" -> sendJson(exchange, 200, PROJECTS_JSON);
            case "/api/v1/blog/posts" -> sendJson(exchange, 200, POSTS_JSON);
            case "/api/v1/blog/comments" -> sendJson(exchange, 200, commentsJson(exchange.getRequestURI().getRawQuery()));
            case "/api/v1/analytics/dashboard" -> sendJson(exchange, 200, DASHBOARD_JSON);
            default -> sendJson(exchange, 404, "{\"error\":\"not found\"}");
        }
    }

    private static String commentsJson(String rawQuery) {
        Set<String> requested = new HashSet<>();
        if (rawQuery != null) {
            for (String pair : rawQuery.split("&")) {
                String[] kv = pair.split("=", 2);
                if (kv.length == 2 && "postIds".equals(URLDecoder.decode(kv[0], StandardCharsets.UTF_8))) {
                    requested.addAll(Arrays.asList(
                            URLDecoder.decode(kv[1], StandardCharsets.UTF_8).split(",")));
                }
            }
        }
        StringBuilder json = new StringBuilder("[");
        if (requested.contains("1")) {
            json.append(COMMENT_POST_1);
        }
        if (requested.contains("2")) {
            if (json.length() > 1) {
                json.append(',');
            }
            json.append(COMMENT_POST_2);
        }
        return json.append(']').toString();
    }

    private static void sendJson(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream output = exchange.getResponseBody()) {
            output.write(bytes);
        }
    }

    // ------------------------------------------------------------------ helpers

    private String token(String role) {
        Instant now = Instant.now();
        return Jwts.builder()
                .header().keyId(KID).and()
                .subject("user-e2e")
                .id(UUID.randomUUID().toString())
                .issuer(ISSUER)
                .audience().add(AUDIENCE).and()
                .issuedAt(Date.from(now.minus(1, ChronoUnit.MINUTES)))
                .expiration(Date.from(now.plus(1, ChronoUnit.HOURS)))
                .claim("role", role)
                .signWith(keyPair.getPrivate(), Jwts.SIG.RS256)
                .compact();
    }

    private JsonNode graphql(String query, String bearerToken, String correlationId) {
        WebTestClient.RequestBodySpec spec = client.post()
                .uri("/graphql")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Correlation-ID", correlationId);
        if (bearerToken != null) {
            spec = spec.header(HttpHeaders.AUTHORIZATION, "Bearer " + bearerToken);
        }
        byte[] raw = spec.bodyValue(Map.of("query", query))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .returnResult()
                .getResponseBody();
        try {
            return objectMapper.readTree(raw);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    private static void assertNoErrors(JsonNode body) {
        assertThat(body.path("errors").isMissingNode() || body.path("errors").isEmpty())
                .as("GraphQL response should not contain errors: %s", body)
                .isTrue();
    }

    private static int hits(String path, String correlationId) {
        AtomicInteger count = HITS.get(path + "|" + correlationId);
        return count == null ? 0 : count.get();
    }

    // ------------------------------------------------------------------ tests

    @Test
    void healthProbesArePublicWithSecurityHeadersAndCorrelationIdEcho() {
        client.get().uri("/health/live")
                .header("X-Correlation-ID", "e2e-health")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("X-Correlation-ID", "e2e-health")
                .expectHeader().valueEquals("X-Frame-Options", "DENY")
                .expectHeader().valueEquals("X-Content-Type-Options", "nosniff")
                .expectHeader().valueEquals("Referrer-Policy", "no-referrer")
                .expectHeader().exists("Content-Security-Policy")
                .expectHeader().exists("Permissions-Policy")
                .expectBody().jsonPath("$.status").isEqualTo("UP");

        client.get().uri("/health/ready")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().value("X-Correlation-ID",
                        value -> assertThat(value).matches("^[0-9a-f-]{36}$"))
                .expectBody().jsonPath("$.status").isEqualTo("UP");
    }

    @Test
    void corsPreflightOnProtectedRouteAndGraphqlUsesExactOriginWithCredentials() {
        client.options().uri("/api/v1/projects")
                .header(HttpHeaders.ORIGIN, ALLOWED_ORIGIN)
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "Authorization, X-Correlation-ID")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, ALLOWED_ORIGIN)
                .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true");

        client.options().uri("/graphql")
                .header(HttpHeaders.ORIGIN, ALLOWED_ORIGIN)
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "Content-Type, Authorization")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, ALLOWED_ORIGIN);

        client.options().uri("/api/v1/projects")
                .header(HttpHeaders.ORIGIN, "https://evil.example")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                .exchange()
                .expectStatus().isForbidden();
    }

    @Test
    void homePageGraphQlAggregatesRealDownstreamServicesWithCorrelationAndLocale() {
        JsonNode body = graphql("""
                {
                  homePage(locale: "en") {
                    profile { firstName lastName techStack }
                    skills { name level }
                    featuredProjects { slug featured technologies }
                    latestPosts { slug readingTime }
                  }
                }
                """, null, "e2e-home");

        assertNoErrors(body);
        JsonNode home = body.path("data").path("homePage");
        assertThat(home.path("profile").path("firstName").asText()).isEqualTo("Ada");
        assertThat(home.path("profile").path("techStack").get(1).asText()).isEqualTo("Spring");
        assertThat(home.path("skills").get(0).path("name").asText()).isEqualTo("Java");
        assertThat(home.path("featuredProjects").get(0).path("slug").asText()).isEqualTo("cloud-platform");
        assertThat(home.path("featuredProjects").get(0).path("featured").asBoolean()).isTrue();
        assertThat(home.path("latestPosts")).hasSize(2);
        assertThat(home.path("latestPosts").get(0).path("slug").asText()).isEqualTo("hexagonal-architecture");
        assertThat(home.path("latestPosts").get(0).path("readingTime").asInt()).isEqualTo(5);

        assertThat(LAST_REQUEST_HEADERS.get("/api/v1/portfolio/profile").getFirst("X-Correlation-ID"))
                .isEqualTo("e2e-home");
        assertThat(LAST_REQUEST_HEADERS.get("/api/v1/portfolio/profile").getFirst("Accept-Language"))
                .isEqualTo("en");
        assertThat(LAST_REQUEST_HEADERS.get("/api/v1/projects").getFirst("X-Correlation-ID"))
                .isEqualTo("e2e-home");
        assertThat(LAST_REQUEST_HEADERS.get("/api/v1/blog/posts").getFirst("X-Correlation-ID"))
                .isEqualTo("e2e-home");
        assertThat(hits("/api/v1/portfolio/profile", "e2e-home")).isEqualTo(1);
        assertThat(hits("/api/v1/portfolio/skills", "e2e-home")).isEqualTo(1);
        assertThat(hits("/api/v1/projects", "e2e-home")).isEqualTo(1);
        assertThat(hits("/api/v1/blog/posts", "e2e-home")).isEqualTo(1);
    }

    @Test
    void blogPostsResolveCommentsThroughSingleBatchedDownstreamCall() {
        JsonNode body = graphql("""
                {
                  blogPosts {
                    total
                    items {
                      id slug commentCount
                      comments { id authorName content replies { authorName } }
                    }
                  }
                }
                """, null, "e2e-comments");

        assertNoErrors(body);
        JsonNode items = body.path("data").path("blogPosts").path("items");
        assertThat(items).hasSize(2);
        assertThat(items.get(0).path("commentCount").asInt()).isEqualTo(1);
        assertThat(items.get(0).path("comments").get(0).path("authorName").asText()).isEqualTo("Alice");
        assertThat(items.get(0).path("comments").get(0).path("replies").get(0).path("authorName").asText())
                .isEqualTo("Bob");
        assertThat(items.get(1).path("commentCount").asInt()).isEqualTo(1);
        assertThat(items.get(1).path("comments").get(0).path("authorName").asText()).isEqualTo("Carol");
        assertThat(hits("/api/v1/blog/comments", "e2e-comments"))
                .as("comments DataLoader must batch all posts in one downstream call")
                .isEqualTo(1);
    }

    @Test
    void dashboardStatsIsAdminOnlyAndUsesAnalyticsDownstream() {
        JsonNode anonymous = graphql("{ dashboardStats { totalProjects } }", null, "e2e-dash-anon");
        assertThat(anonymous.path("errors").get(0).path("extensions").path("code").asText())
                .isEqualTo("FORBIDDEN");

        JsonNode user = graphql("{ dashboardStats { totalProjects } }", token("user"), "e2e-dash-user");
        assertThat(user.path("errors").get(0).path("extensions").path("code").asText())
                .isEqualTo("FORBIDDEN");
        assertThat(hits("/api/v1/analytics/dashboard", "e2e-dash-anon")).isZero();
        assertThat(hits("/api/v1/analytics/dashboard", "e2e-dash-user")).isZero();

        JsonNode admin = graphql("""
                { dashboardStats { totalProjects totalPosts unreadMessages totalVisits generatedAt } }
                """, token("admin"), "e2e-dash-admin");
        assertNoErrors(admin);
        JsonNode stats = admin.path("data").path("dashboardStats");
        assertThat(stats.path("totalProjects").asInt()).isEqualTo(8);
        assertThat(stats.path("totalPosts").asInt()).isEqualTo(12);
        assertThat(stats.path("unreadMessages").asInt()).isEqualTo(4);
        assertThat(stats.path("totalVisits").asInt()).isEqualTo(900);
        assertThat(stats.path("generatedAt").asText()).isEqualTo("2026-01-10T08:00:00Z");
        assertThat(hits("/api/v1/analytics/dashboard", "e2e-dash-admin")).isEqualTo(1);
    }

    @Test
    void restRoutesProxyToDownstreamOnlyWithValidJwt() {
        client.get().uri("/api/v1/projects")
                .exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().valueEquals("X-Frame-Options", "DENY")
                .expectBody().jsonPath("$.code").isEqualTo("MISSING_TOKEN");

        client.get().uri("/api/v1/projects")
                .header(HttpHeaders.AUTHORIZATION, "Bearer not-a-jwt")
                .exchange()
                .expectStatus().isUnauthorized()
                .expectBody().jsonPath("$.code").isEqualTo("INVALID_TOKEN");
        assertThat(hits("/api/v1/projects", "e2e-rest")).isZero();

        client.get().uri("/api/v1/projects")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token("user"))
                .header("X-Correlation-ID", "e2e-rest")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.total").isEqualTo(1)
                .jsonPath("$.items[0].slug").isEqualTo("cloud-platform");

        assertThat(LAST_REQUEST_HEADERS.get("/api/v1/projects").getFirst("X-Correlation-ID"))
                .isEqualTo("e2e-rest");
        assertThat(hits("/api/v1/projects", "e2e-rest")).isEqualTo(1);
    }

    @Test
    void invalidJwtOnGraphqlIsRejectedBeforeExecution() {
        client.post().uri("/graphql")
                .contentType(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.AUTHORIZATION, "Bearer not-a-jwt")
                .bodyValue(Map.of("query", "{ __typename }"))
                .exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().valueEquals("X-Content-Type-Options", "nosniff")
                .expectBody().jsonPath("$.code").isEqualTo("INVALID_TOKEN");
    }

    @Test
    void introspectionIsBlockedButTypenameIsAllowed() {
        JsonNode blocked = graphql("{ __schema { types { name } } }", null, "e2e-introspection");
        assertThat(blocked.path("errors").get(0).path("extensions").path("code").asText())
                .isEqualTo("INTROSPECTION_DISABLED");

        JsonNode allowed = graphql("{ __typename }", null, "e2e-typename");
        assertNoErrors(allowed);
        assertThat(allowed.path("data").path("__typename").asText()).isEqualTo("Query");
    }

    @Test
    void rateLimitedRequestReturnsProblemJsonWithRetryAfterAndSecurityHeaders() {
        when(redisTemplate.execute(any(), anyList(), any(Object[].class))).thenReturn(101L);

        client.post().uri("/graphql")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Correlation-ID", "e2e-rate-limit")
                .bodyValue(Map.of("query", "{ __typename }"))
                .exchange()
                .expectStatus().isEqualTo(429)
                .expectHeader().valueEquals(HttpHeaders.RETRY_AFTER, "60")
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
                .expectHeader().valueEquals("X-Correlation-ID", "e2e-rate-limit")
                .expectHeader().valueEquals("X-Frame-Options", "DENY")
                .expectBody()
                .jsonPath("$.code").isEqualTo("RATE_LIMIT_EXCEEDED")
                .jsonPath("$.status").isEqualTo(429);
    }

    @Test
    void actuatorHealthIsPublicButOtherActuatorEndpointsRequireAuthentication() {
        client.get().uri("/actuator/health")
                .exchange()
                .expectStatus().isOk()
                .expectBody().jsonPath("$.status").isEqualTo("UP");

        client.get().uri("/actuator/metrics")
                .exchange()
                .expectStatus().isUnauthorized()
                .expectBody().jsonPath("$.code").isEqualTo("MISSING_TOKEN");

        client.get().uri("/actuator/metrics")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token("user"))
                .exchange()
                .expectStatus().isOk()
                .expectBody().jsonPath("$.names").isArray();
    }
}

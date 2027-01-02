package com.engineeringportfolio.gateway.bff.client;

import com.engineeringportfolio.gateway.bff.model.BlogPost;
import com.engineeringportfolio.gateway.bff.model.Comment;
import com.engineeringportfolio.gateway.bff.model.DashboardStats;
import com.engineeringportfolio.gateway.bff.model.PageResult;
import com.engineeringportfolio.gateway.bff.model.Profile;
import com.engineeringportfolio.gateway.bff.model.Project;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import reactor.core.publisher.Mono;

import java.net.ConnectException;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BffClientsTest {

    private static final String BASE_URL = "http://portfolio-service";

    private static WebClient client(ExchangeFunction exchangeFunction) {
        return WebClient.builder()
                .baseUrl(BASE_URL)
                .exchangeFunction(exchangeFunction)
                .build();
    }

    private static WebClient jsonClient(HttpStatus status, String body) {
        return client(request -> Mono.just(ClientResponse.create(status)
                .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .body(body)
                .build()));
    }

    private static ClientResponse jsonResponse(HttpStatus status, String body) {
        return ClientResponse.create(status)
                .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .body(body)
                .build();
    }

    @Test
    void portfolioClientCallsProfileEndpointWithCorrelationAndLocale() {
        AtomicReference<ClientRequest> captured = new AtomicReference<>();
        WebClient webClient = client(request -> {
            captured.set(request);
            return Mono.just(jsonResponse(HttpStatus.OK, """
                    {"firstName":"Ada","lastName":"Lovelace","title":"Ingenieure",
                     "description":"Builds reliable systems","techStack":["Java", "Spring"],
                     "email":"ada@example.com"}
                    """));
        });
        PortfolioBffClient portfolioClient = new PortfolioBffClient(webClient);

        Profile profile = portfolioClient.findProfile("en", "corr-123").block();

        assertThat(profile).isNotNull();
        assertThat(profile.firstName()).isEqualTo("Ada");
        assertThat(profile.techStack()).containsExactly("Java", "Spring");

        ClientRequest request = captured.get();
        assertThat(request.method()).isEqualTo(HttpMethod.GET);
        assertThat(request.url().toString()).isEqualTo("http://portfolio-service/api/v1/portfolio/profile");
        assertThat(request.headers().getFirst(HttpHeaders.ACCEPT_LANGUAGE)).isEqualTo("en");
        assertThat(request.headers().getFirst("X-Correlation-ID")).isEqualTo("corr-123");
        assertThat(request.headers().getFirst(HttpHeaders.ACCEPT)).isEqualTo(MediaType.APPLICATION_JSON_VALUE);
    }

    @Test
    void portfolioClientProjectsBuildQueryParametersAndPagination() {
        AtomicReference<ClientRequest> captured = new AtomicReference<>();
        WebClient webClient = client(request -> {
            captured.set(request);
            return Mono.just(jsonResponse(HttpStatus.OK, """
                    {"items":[{"id":7,"slug":"cloud-platform","title":"Cloud Platform",
                     "technologies":["AWS"],"category":"Cloud","featured":true}],
                     "total":1,"page":2,"size":12,"totalPages":1}
                    """));
        });
        PortfolioBffClient portfolioClient = new PortfolioBffClient(webClient);

        PageResult<Project> page = portfolioClient
                .findProjects("Cloud", true, 2, 12, "fr", "corr-9")
                .block();

        assertThat(page).isNotNull();
        assertThat(page.total()).isEqualTo(1);
        assertThat(page.items()).hasSize(1);
        Project project = page.items().get(0);
        assertThat(project.slug()).isEqualTo("cloud-platform");
        assertThat(project.featured()).isTrue();
        assertThat(project.technologies()).containsExactly("AWS");

        ClientRequest request = captured.get();
        assertThat(request.url().getPath()).isEqualTo("/api/v1/projects");
        String query = request.url().getQuery();
        assertThat(query).contains("page=2", "size=12", "category=Cloud", "featured=true");
        assertThat(request.headers().getFirst(HttpHeaders.ACCEPT_LANGUAGE)).isEqualTo("fr");
        assertThat(request.headers().getFirst("X-Correlation-ID")).isEqualTo("corr-9");
    }

    @Test
    void portfolioClientSingleLookupReturnsEmptyOnNotFound() {
        PortfolioBffClient portfolioClient = new PortfolioBffClient(jsonClient(HttpStatus.NOT_FOUND, "{}"));

        Project project = portfolioClient.findProjectBySlug("missing", "fr", "corr-1").block();

        assertThat(project).isNull();
    }

    @Test
    void portfolioClientNotFoundOnRequiredResourceThrowsTypedException() {
        PortfolioBffClient portfolioClient = new PortfolioBffClient(jsonClient(HttpStatus.NOT_FOUND, "{}"));

        assertThatThrownBy(() -> portfolioClient.findProfile("fr", "corr-1").block())
                .isInstanceOf(BffClientException.class)
                .satisfies(ex -> {
                    BffClientException bff = (BffClientException) ex;
                    assertThat(bff.kind()).isEqualTo(BffClientException.Kind.NOT_FOUND);
                    assertThat(bff.code()).isEqualTo("NOT_FOUND");
                    assertThat(bff.service()).isEqualTo("portfolio");
                    assertThat(bff.upstreamStatus()).isEqualTo(404);
                });
    }

    @Test
    void upstreamServerErrorIsTranslatedToUnavailable() {
        PortfolioBffClient portfolioClient = new PortfolioBffClient(jsonClient(HttpStatus.INTERNAL_SERVER_ERROR, "oops"));

        assertThatThrownBy(() -> portfolioClient.findSkills("corr-1").block())
                .isInstanceOf(BffClientException.class)
                .satisfies(ex -> {
                    BffClientException bff = (BffClientException) ex;
                    assertThat(bff.kind()).isEqualTo(BffClientException.Kind.UNAVAILABLE);
                    assertThat(bff.code()).isEqualTo("UPSTREAM_UNAVAILABLE");
                    assertThat(bff.service()).isEqualTo("portfolio");
                });
    }

    @Test
    void upstreamClientErrorIsTranslatedToErrorWithStatus() {
        PortfolioBffClient portfolioClient = new PortfolioBffClient(jsonClient(HttpStatus.BAD_REQUEST, "{\"error\":\"bad\"}"));

        assertThatThrownBy(() -> portfolioClient.findSkills("corr-1").block())
                .isInstanceOf(BffClientException.class)
                .satisfies(ex -> {
                    BffClientException bff = (BffClientException) ex;
                    assertThat(bff.kind()).isEqualTo(BffClientException.Kind.ERROR);
                    assertThat(bff.code()).isEqualTo("UPSTREAM_ERROR");
                    assertThat(bff.upstreamStatus()).isEqualTo(400);
                });
    }

    @Test
    void connectionFailureIsTranslatedToUnavailable() {
        WebClient webClient = client(request -> Mono.error(new WebClientRequestException(
                new ConnectException("Connection refused"),
                HttpMethod.GET,
                URI.create(BASE_URL + "/api/v1/portfolio/skills"),
                new HttpHeaders())));
        PortfolioBffClient portfolioClient = new PortfolioBffClient(webClient);

        assertThatThrownBy(() -> portfolioClient.findSkills("corr-1").block())
                .isInstanceOf(BffClientException.class)
                .satisfies(ex -> {
                    BffClientException bff = (BffClientException) ex;
                    assertThat(bff.kind()).isEqualTo(BffClientException.Kind.UNAVAILABLE);
                    assertThat(bff.code()).isEqualTo("UPSTREAM_UNAVAILABLE");
                });
    }

    @Test
    void invalidJsonBodyIsTranslatedToUpstreamError() {
        PortfolioBffClient portfolioClient = new PortfolioBffClient(jsonClient(HttpStatus.OK, "{not-json"));

        assertThatThrownBy(() -> portfolioClient.findSkills("corr-1").block())
                .isInstanceOf(BffClientException.class)
                .satisfies(ex -> {
                    BffClientException bff = (BffClientException) ex;
                    assertThat(bff.kind()).isEqualTo(BffClientException.Kind.ERROR);
                    assertThat(bff.code()).isEqualTo("UPSTREAM_ERROR");
                });
    }

    @Test
    void blogClientPostsAndSinglePostUseExpectedPaths() {
        AtomicReference<ClientRequest> captured = new AtomicReference<>();
        WebClient webClient = client(request -> {
            captured.set(request);
            return Mono.just(jsonResponse(HttpStatus.OK, """
                    {"id":3,"slug":"hexagonal-architecture","title":"Hexagonal",
                     "excerpt":"Short","content":"Body","author":"Ada",
                     "publishedAt":"2026-01-01T10:00:00Z","readingTime":5,
                     "tags":["Architecture"],"coverImage":"https://img.example/cover.png"}
                    """));
        });
        BlogBffClient blogClient = new BlogBffClient(webClient);

        BlogPost post = blogClient.findPostBySlug("hexagonal-architecture", "en", "corr-b").block();

        assertThat(post).isNotNull();
        assertThat(post.id()).isEqualTo(3L);
        assertThat(post.readingTime()).isEqualTo(5);
        assertThat(post.tags()).containsExactly("Architecture");
        assertThat(captured.get().url().toString())
                .isEqualTo("http://portfolio-service/api/v1/blog/posts/hexagonal-architecture");
        assertThat(captured.get().headers().getFirst(HttpHeaders.ACCEPT_LANGUAGE)).isEqualTo("en");
        assertThat(captured.get().headers().getFirst("X-Correlation-ID")).isEqualTo("corr-b");
    }

    @Test
    void blogClientPostsListPassesTagAndPagination() {
        AtomicReference<ClientRequest> captured = new AtomicReference<>();
        WebClient webClient = client(request -> {
            captured.set(request);
            return Mono.just(jsonResponse(HttpStatus.OK, """
                    {"items":[],"total":0,"page":1,"size":5,"totalPages":0}
                    """));
        });
        BlogBffClient blogClient = new BlogBffClient(webClient);

        PageResult<BlogPost> page = blogClient.findPosts("Architecture", 1, 5, "fr", "corr-p").block();

        assertThat(page).isNotNull();
        assertThat(page.page()).isEqualTo(1);
        assertThat(page.items()).isEmpty();
        ClientRequest request = captured.get();
        assertThat(request.url().getPath()).isEqualTo("/api/v1/blog/posts");
        assertThat(request.url().getQuery()).contains("page=1", "size=5", "tag=Architecture");
    }

    @Test
    void blogClientLoadsCommentsForManyPostsInOneCallAndGroupsThem() {
        AtomicReference<ClientRequest> captured = new AtomicReference<>();
        AtomicInteger calls = new AtomicInteger();
        WebClient webClient = client(request -> {
            captured.set(request);
            calls.incrementAndGet();
            return Mono.just(jsonResponse(HttpStatus.OK, """
                    [
                      {"id":10,"postId":1,"authorName":"Alice","content":"First","createdAt":"2026-01-01T10:00:00Z",
                       "replies":[{"id":11,"postId":1,"authorName":"Bob","content":"Reply","createdAt":"2026-01-01T11:00:00Z"}]},
                      {"id":20,"postId":2,"authorName":"Carol","content":"Second","createdAt":"2026-01-02T10:00:00Z"}
                    ]
                    """));
        });
        BlogBffClient blogClient = new BlogBffClient(webClient);

        Map<Long, List<Comment>> byPost = blogClient
                .findCommentsByPostIds(List.of(2L, 1L, 2L), "corr-c")
                .block();

        assertThat(calls).hasValue(1);
        assertThat(byPost).containsOnlyKeys(1L, 2L);
        assertThat(byPost.get(1L)).hasSize(1);
        assertThat(byPost.get(1L).get(0).authorName()).isEqualTo("Alice");
        assertThat(byPost.get(1L).get(0).replies()).hasSize(1);
        assertThat(byPost.get(2L)).hasSize(1);
        assertThat(byPost.get(2L).get(0).content()).isEqualTo("Second");

        ClientRequest request = captured.get();
        assertThat(request.url().getPath()).isEqualTo("/api/v1/blog/comments");
        assertThat(request.url().getQuery()).isEqualTo("postIds=1,2");
        assertThat(request.headers().getFirst("X-Correlation-ID")).isEqualTo("corr-c");
    }

    @Test
    void blogClientSkipsHttpCallWhenNoPostIds() {
        AtomicInteger calls = new AtomicInteger();
        WebClient webClient = client(request -> {
            calls.incrementAndGet();
            return Mono.just(jsonResponse(HttpStatus.OK, "[]"));
        });
        BlogBffClient blogClient = new BlogBffClient(webClient);

        assertThat(blogClient.findCommentsByPostIds(List.of(), "corr").block()).isEmpty();
        assertThat(blogClient.findCommentsByPostIds(null, "corr").block()).isEmpty();
        assertThat(calls).hasValue(0);
    }

    @Test
    void analyticsClientCallsDashboardEndpoint() {
        AtomicReference<ClientRequest> captured = new AtomicReference<>();
        WebClient webClient = client(request -> {
            captured.set(request);
            return Mono.just(jsonResponse(HttpStatus.OK, """
                    {"totalProjects":8,"totalPosts":12,"totalMessages":30,"unreadMessages":4,
                     "totalComments":25,"totalVisits":900,"generatedAt":"2026-01-10T08:00:00Z"}
                    """));
        });
        AnalyticsBffClient analyticsClient = new AnalyticsBffClient(webClient);

        DashboardStats stats = analyticsClient.findDashboardStats("corr-d").block();

        assertThat(stats).isNotNull();
        assertThat(stats.totalProjects()).isEqualTo(8);
        assertThat(stats.unreadMessages()).isEqualTo(4);
        assertThat(captured.get().url().toString())
                .isEqualTo("http://portfolio-service/api/v1/analytics/dashboard");
        assertThat(captured.get().headers().getFirst("X-Correlation-ID")).isEqualTo("corr-d");
    }
}

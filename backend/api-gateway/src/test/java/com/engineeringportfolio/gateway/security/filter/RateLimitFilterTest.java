package com.engineeringportfolio.gateway.security.filter;

import com.engineeringportfolio.gateway.config.GatewayProperties;
import com.engineeringportfolio.gateway.security.ClientIpResolver;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@SuppressWarnings("unchecked")
class RateLimitFilterTest {

    private static final String CLIENT_IP = "203.0.113.5";
    private static final String PATH_LOGIN = "/api/v1/auth/login";
    private static final String PATH_REGISTER = "/api/v1/auth/register";
    private static final String PATH_REFRESH = "/api/v1/auth/refresh";

    private StringRedisTemplate redis;
    private Map<String, Long> counters;
    private ClientIpResolver ipResolver;
    private ObjectMapper objectMapper;
    private Environment environment;

    @BeforeEach
    void setUp() {
        counters = new ConcurrentHashMap<>();
        redis = mock(StringRedisTemplate.class);
        when(redis.execute(any(), any(List.class), any(Object[].class))).thenAnswer(invocation -> {
            List<String> keys = invocation.getArgument(1);
            return counters.merge(keys.get(0), 1L, Long::sum);
        });

        ipResolver = mock(ClientIpResolver.class);
        when(ipResolver.resolve(any())).thenReturn(CLIENT_IP);

        objectMapper = new ObjectMapper();
        environment = mock(Environment.class);
        // Par défaut : mode strict (pas de fallback local)
        when(environment.acceptsProfiles(any(Profiles.class))).thenReturn(false);
    }

    @Test
    void allowsRequestsUpToLoginLimitAndRejectsNextWith429Problem() {
        RateLimitFilter filter = filter(3, 10, 30, 100);

        for (int i = 0; i < 3; i++) {
            ResponseResult result = send(filter, HttpMethod.POST, PATH_LOGIN);
            assertThat(result.chainCalled()).isTrue();
            assertThat(result.status().value()).isEqualTo(200);
        }

        ResponseResult rejected = send(filter, HttpMethod.POST, PATH_LOGIN);

        assertThat(rejected.chainCalled()).isFalse();
        assertThat(rejected.status().value()).isEqualTo(429);
        assertThat(rejected.headers().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("60");
        assertThat(rejected.headers().getContentType()).isNotNull();
        assertThat(rejected.headers().getContentType().isCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)).isTrue();
        assertThat(rejected.body())
                .contains("\"status\":429")
                .contains("\"code\":\"RATE_LIMIT_EXCEEDED\"")
                .contains("\"instance\":\"/api/v1/auth/login\"")
                .contains("Limit: 3 requests per minute");
        assertThat(counters).containsEntry("auth:rl:login:" + CLIENT_IP, 4L);
    }

    @Test
    void appliesWindowOf60SecondsToRedisScript() {
        RateLimitFilter filter = filter(20, 10, 30, 100);

        send(filter, HttpMethod.POST, PATH_LOGIN);

        verify(redis).execute(any(), eq(List.of("auth:rl:login:" + CLIENT_IP)), eq("60"));
    }

    @Test
    void isolatesBucketsAndAppliesConfiguredLimits() {
        RateLimitFilter filter = filter(1, 2, 3, 4);

        assertThat(send(filter, HttpMethod.POST, PATH_LOGIN).chainCalled()).isTrue();
        assertThat(send(filter, HttpMethod.POST, PATH_LOGIN).status().value()).isEqualTo(429);

        // Le bucket login épuisé n'affecte pas le bucket register
        assertThat(send(filter, HttpMethod.POST, PATH_REGISTER).chainCalled()).isTrue();
        assertThat(send(filter, HttpMethod.POST, PATH_REGISTER).chainCalled()).isTrue();
        assertThat(send(filter, HttpMethod.POST, PATH_REGISTER).status().value()).isEqualTo(429);

        for (int i = 0; i < 3; i++) {
            assertThat(send(filter, HttpMethod.POST, PATH_REFRESH).chainCalled()).isTrue();
        }
        assertThat(send(filter, HttpMethod.POST, PATH_REFRESH).status().value()).isEqualTo(429);

        for (int i = 0; i < 4; i++) {
            assertThat(send(filter, HttpMethod.GET, "/api/v1/portfolio/projects").chainCalled()).isTrue();
        }
        ResponseResult defaultRejected = send(filter, HttpMethod.GET, "/api/v1/portfolio/projects");
        assertThat(defaultRejected.chainCalled()).isFalse();
        assertThat(defaultRejected.status().value()).isEqualTo(429);
        assertThat(defaultRejected.body()).contains("Limit: 4 requests per minute");

        assertThat(counters.keySet()).containsExactlyInAnyOrder(
                "auth:rl:login:" + CLIENT_IP,
                "auth:rl:register:" + CLIENT_IP,
                "auth:rl:refresh:" + CLIENT_IP,
                "auth:rl:default:" + CLIENT_IP);
    }

    @Test
    void differentClientIpsHaveIndependentCounters() {
        when(ipResolver.resolve(any())).thenAnswer(invocation -> {
            ServerHttpRequest request = invocation.getArgument(0);
            return request.getRemoteAddress().getAddress().getHostAddress();
        });
        RateLimitFilter filter = filter(1, 10, 30, 100);

        assertThat(send(filter, HttpMethod.POST, PATH_LOGIN, "203.0.113.5", null).chainCalled()).isTrue();
        assertThat(send(filter, HttpMethod.POST, PATH_LOGIN, "203.0.113.5", null).status().value()).isEqualTo(429);
        assertThat(send(filter, HttpMethod.POST, PATH_LOGIN, "203.0.113.6", null).chainCalled()).isTrue();

        assertThat(counters.keySet()).containsExactlyInAnyOrder(
                "auth:rl:login:203.0.113.5",
                "auth:rl:login:203.0.113.6");
    }

    @Test
    void usesTrustedProxyClientIpAndIgnoresSpoofedHeaderFromUntrustedSource() {
        ClientIpResolver realResolver = new ClientIpResolver(new GatewayProperties(
                null,
                new GatewayProperties.SecurityConfig(
                        "http://localhost:8081/api/v1/auth/.well-known/jwks.json",
                        null,
                        new GatewayProperties.SecurityConfig.RateLimitConfig(
                                1, 10, 30, 100, true, List.of("127.0.0.1"))
                ),
                null,
                null
        ));
        RateLimitFilter filter = new RateLimitFilter(
                redis, realResolver, properties(1, 10, 30, 100), objectMapper, environment);

        // Requête via le proxy de confiance : l'IP client provient de X-Forwarded-For
        assertThat(send(filter, HttpMethod.POST, PATH_LOGIN, "127.0.0.1", CLIENT_IP).chainCalled()).isTrue();
        // Même client -> quota dépassé
        assertThat(send(filter, HttpMethod.POST, PATH_LOGIN, "127.0.0.1", CLIENT_IP).status().value()).isEqualTo(429);
        // Autre client derrière le proxy -> autorisé
        assertThat(send(filter, HttpMethod.POST, PATH_LOGIN, "127.0.0.1", "203.0.113.9").chainCalled()).isTrue();
        // Client direct (non proxy) qui usurpe l'IP saturée via XFF -> clé basée sur remoteAddr, autorisé
        assertThat(send(filter, HttpMethod.POST, PATH_LOGIN, "198.51.100.77", CLIENT_IP).chainCalled()).isTrue();

        assertThat(counters.keySet()).containsExactlyInAnyOrder(
                "auth:rl:login:" + CLIENT_IP,
                "auth:rl:login:203.0.113.9",
                "auth:rl:login:198.51.100.77");
        assertThat(counters).containsEntry("auth:rl:login:" + CLIENT_IP, 2L);
    }

    @Test
    void failsClosedWith503WhenRedisIsUnavailableInStrictMode() {
        when(redis.execute(any(), any(List.class), any(Object[].class)))
                .thenThrow(new RuntimeException("Redis down"));
        RateLimitFilter filter = filter(20, 10, 30, 100);

        ResponseResult result = send(filter, HttpMethod.POST, PATH_LOGIN);

        assertThat(result.chainCalled()).isFalse();
        assertThat(result.status().value()).isEqualTo(503);
        assertThat(result.headers().getFirst(HttpHeaders.RETRY_AFTER)).isNull();
        assertThat(result.headers().getContentType()).isNotNull();
        assertThat(result.headers().getContentType().isCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)).isTrue();
        assertThat(result.body()).contains("\"code\":\"RATE_LIMIT_STORE_UNAVAILABLE\"");
    }

    @Test
    void usesLocalFallbackWhenRedisIsUnavailableInLocalProfile() {
        when(environment.acceptsProfiles(any(Profiles.class))).thenReturn(true);
        when(redis.execute(any(), any(List.class), any(Object[].class)))
                .thenThrow(new RuntimeException("Redis down"));
        RateLimitFilter filter = filter(2, 10, 30, 100);

        assertThat(send(filter, HttpMethod.POST, PATH_LOGIN).chainCalled()).isTrue();
        assertThat(send(filter, HttpMethod.POST, PATH_LOGIN).chainCalled()).isTrue();
        ResponseResult rejected = send(filter, HttpMethod.POST, PATH_LOGIN);

        assertThat(rejected.chainCalled()).isFalse();
        assertThat(rejected.status().value()).isEqualTo(429);
        assertThat(rejected.headers().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("60");
    }

    @Test
    void skipsPreflightRequestsAndHealthProbesWithoutConsumingQuota() {
        RateLimitFilter filter = filter(1, 1, 1, 1);

        for (int i = 0; i < 3; i++) {
            assertThat(send(filter, HttpMethod.OPTIONS, PATH_LOGIN).chainCalled()).isTrue();
            assertThat(send(filter, HttpMethod.GET, "/actuator/health").chainCalled()).isTrue();
            assertThat(send(filter, HttpMethod.GET, "/actuator/health/liveness").chainCalled()).isTrue();
            assertThat(send(filter, HttpMethod.GET, "/health/live").chainCalled()).isTrue();
            assertThat(send(filter, HttpMethod.GET, "/health/ready").chainCalled()).isTrue();
        }

        assertThat(counters).isEmpty();
        verifyNoInteractions(redis);
    }

    @Test
    void normalizesTrailingAndDuplicateSlashesToPreventBucketBypass() {
        RateLimitFilter filter = filter(1, 10, 30, 100);

        assertThat(send(filter, HttpMethod.POST, "/api/v1/auth/login/").chainCalled()).isTrue();
        ResponseResult rejected = send(filter, HttpMethod.POST, "//api/v1/auth/login");

        assertThat(rejected.chainCalled()).isFalse();
        assertThat(rejected.status().value()).isEqualTo(429);
        assertThat(counters).containsOnly(Map.entry("auth:rl:login:" + CLIENT_IP, 2L));
    }

    @Test
    void limitZeroOrNegativeDisablesRateLimitingForBucket() {
        RateLimitFilter filter = filter(0, 10, 30, 0);

        for (int i = 0; i < 5; i++) {
            assertThat(send(filter, HttpMethod.POST, PATH_LOGIN).chainCalled()).isTrue();
            assertThat(send(filter, HttpMethod.GET, "/api/v1/portfolio/projects").chainCalled()).isTrue();
        }

        assertThat(counters).isEmpty();
        verifyNoInteractions(redis);
    }

    private GatewayProperties properties(int login, int register, int refresh, int defaultLimit) {
        return new GatewayProperties(
                null,
                new GatewayProperties.SecurityConfig(
                        "http://localhost:8081/api/v1/auth/.well-known/jwks.json",
                        null,
                        new GatewayProperties.SecurityConfig.RateLimitConfig(
                                login, register, refresh, defaultLimit, false, List.of("127.0.0.1"))
                ),
                new GatewayProperties.CorsConfig(List.of("http://localhost:4200")),
                new GatewayProperties.GraphQlConfig(6, 150, true, false, 60)
        );
    }

    private RateLimitFilter filter(int login, int register, int refresh, int defaultLimit) {
        return new RateLimitFilter(redis, ipResolver, properties(login, register, refresh, defaultLimit),
                objectMapper, environment);
    }

    private ResponseResult send(RateLimitFilter filter, HttpMethod method, String path) {
        return send(filter, method, path, CLIENT_IP, null);
    }

    private ResponseResult send(RateLimitFilter filter,
                                HttpMethod method,
                                String path,
                                String remoteIp,
                                String xff) {
        try {
            var builder = MockServerHttpRequest
                    .method(method, URI.create("http://localhost" + path))
                    .remoteAddress(new InetSocketAddress(InetAddress.getByName(remoteIp), 12345));
            if (xff != null) {
                builder.header("X-Forwarded-For", xff);
            }
            MockServerHttpRequest request = builder.build();
            MockServerWebExchange exchange = MockServerWebExchange.from(request);

            AtomicBoolean chainCalled = new AtomicBoolean(false);
            WebFilterChain chain = ex -> {
                chainCalled.set(true);
                ex.getResponse().setStatusCode(HttpStatus.OK);
                return Mono.empty();
            };

            filter.filter(exchange, chain).block(Duration.ofSeconds(5));

            HttpStatusCode status = exchange.getResponse().getStatusCode();
            String body = "";
            if (!chainCalled.get()) {
                String written = exchange.getResponse().getBodyAsString().block(Duration.ofSeconds(5));
                body = written != null ? written : "";
            }
            return new ResponseResult(status, chainCalled.get(), exchange.getResponse().getHeaders(), body);
        } catch (Exception ex) {
            throw new IllegalStateException("Unable to execute test request", ex);
        }
    }

    private record ResponseResult(HttpStatusCode status, boolean chainCalled, HttpHeaders headers, String body) {}
}

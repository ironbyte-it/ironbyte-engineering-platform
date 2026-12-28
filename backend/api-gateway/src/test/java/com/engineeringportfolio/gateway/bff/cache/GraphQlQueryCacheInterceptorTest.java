package com.engineeringportfolio.gateway.bff.cache;

import com.engineeringportfolio.gateway.config.GatewayProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import graphql.ExecutionInput;
import graphql.ExecutionResult;
import graphql.ExecutionResultImpl;
import graphql.GraphqlErrorBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.graphql.server.WebGraphQlInterceptor;
import org.springframework.graphql.server.WebGraphQlRequest;
import org.springframework.graphql.server.WebGraphQlResponse;
import org.springframework.graphql.support.DefaultExecutionGraphQlResponse;
import org.springframework.http.HttpHeaders;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class GraphQlQueryCacheInterceptorTest {

    private static final String QUERY = "{ profile { firstName } }";

    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> valueOperations;
    private ObjectMapper objectMapper;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        redisTemplate = mock(StringRedisTemplate.class);
        valueOperations = mock(ValueOperations.class);
        objectMapper = new ObjectMapper();
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
    }

    private GraphQlQueryCacheInterceptor interceptor(boolean cacheEnabled) {
        GatewayProperties properties = new GatewayProperties(
                null, null, null,
                new GatewayProperties.GraphQlConfig(6, 150, false, cacheEnabled, 60));
        return new GraphQlQueryCacheInterceptor(redisTemplate, objectMapper, properties);
    }

    private WebGraphQlRequest request(String document, String operationName, Map<String, Object> variables, HttpHeaders headers) {
        WebGraphQlRequest request = mock(WebGraphQlRequest.class);
        when(request.getDocument()).thenReturn(document);
        when(request.getOperationName()).thenReturn(operationName);
        when(request.getVariables()).thenReturn(variables);
        when(request.getHeaders()).thenReturn(headers);
        when(request.toExecutionInput()).thenReturn(ExecutionInput.newExecutionInput().query(document).build());
        return request;
    }

    private WebGraphQlRequest request() {
        return request(QUERY, null, Map.of(), new HttpHeaders());
    }

    private static WebGraphQlResponse response(Map<String, Object> data) {
        ExecutionResult result = ExecutionResultImpl.newExecutionResult().data(data).build();
        return new WebGraphQlResponse(new DefaultExecutionGraphQlResponse(
                ExecutionInput.newExecutionInput().query(QUERY).build(), result));
    }

    private static WebGraphQlResponse errorResponse() {
        ExecutionResult result = ExecutionResultImpl.newExecutionResult()
                .addError(GraphqlErrorBuilder.newError().message("boom").build())
                .build();
        return new WebGraphQlResponse(new DefaultExecutionGraphQlResponse(
                ExecutionInput.newExecutionInput().query(QUERY).build(), result));
    }

    private static WebGraphQlInterceptor.Chain chainReturning(WebGraphQlResponse response, AtomicInteger calls) {
        return request -> {
            calls.incrementAndGet();
            return Mono.just(response);
        };
    }

    @Test
    void cacheMissExecutesChainAndStoresResponseWithTtl() {
        when(valueOperations.get(anyString())).thenReturn(null);
        WebGraphQlResponse executed = response(Map.of("profile", Map.of("firstName", "Live")));
        AtomicInteger calls = new AtomicInteger(0);
        WebGraphQlRequest request = request();

        WebGraphQlResponse result = interceptor(true)
                .intercept(request, chainReturning(executed, calls))
                .block();

        assertThat(calls.get()).isEqualTo(1);
        assertThat(result).isSameAs(executed);

        ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> jsonCaptor = ArgumentCaptor.forClass(String.class);
        verify(valueOperations).set(keyCaptor.capture(), jsonCaptor.capture(), eq(Duration.ofSeconds(60)));

        assertThat(keyCaptor.getValue())
                .startsWith(GraphQlQueryCacheInterceptor.KEY_PREFIX)
                .hasSize(GraphQlQueryCacheInterceptor.KEY_PREFIX.length() + 64);
        assertThat(jsonCaptor.getValue()).contains("Live").contains("firstName");
    }

    @Test
    @SuppressWarnings("unchecked")
    void cacheHitReturnsCachedResponseWithoutExecutingChain() {
        String cachedJson = "{\"data\":{\"profile\":{\"firstName\":\"Cached\"}}}";
        when(valueOperations.get(anyString())).thenReturn(cachedJson);
        AtomicInteger calls = new AtomicInteger(0);
        WebGraphQlRequest request = request();

        WebGraphQlResponse result = interceptor(true)
                .intercept(request, chainReturning(response(Map.of()), calls))
                .block();

        assertThat(calls.get()).isZero();
        assertThat(result).isNotNull();
        Map<String, Object> data = result.getExecutionResult().getData();
        Map<String, Object> profile = (Map<String, Object>) data.get("profile");
        assertThat(profile).containsEntry("firstName", "Cached");
        verify(valueOperations, never()).set(anyString(), anyString(), any(Duration.class));
    }

    @Test
    void requestWithAuthorizationHeaderBypassesCacheEntirely() {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth("some-token");
        WebGraphQlRequest request = request(QUERY, null, Map.of(), headers);
        WebGraphQlResponse executed = response(Map.of("profile", Map.of("firstName", "Private")));
        AtomicInteger calls = new AtomicInteger(0);

        WebGraphQlResponse result = interceptor(true)
                .intercept(request, chainReturning(executed, calls))
                .block();

        assertThat(result).isSameAs(executed);
        assertThat(calls.get()).isEqualTo(1);
        verifyNoInteractions(valueOperations);
    }

    @Test
    void mutationsAreNeverCached() {
        WebGraphQlRequest request = request("mutation { login { token } }", null, Map.of(), new HttpHeaders());
        WebGraphQlResponse executed = response(Map.of("login", Map.of("token", "x")));
        AtomicInteger calls = new AtomicInteger(0);

        WebGraphQlResponse result = interceptor(true)
                .intercept(request, chainReturning(executed, calls))
                .block();

        assertThat(result).isSameAs(executed);
        assertThat(calls.get()).isEqualTo(1);
        verifyNoInteractions(redisTemplate);
    }

    @Test
    void responsesWithErrorsAreNotCached() {
        when(valueOperations.get(anyString())).thenReturn(null);
        WebGraphQlResponse executed = errorResponse();
        AtomicInteger calls = new AtomicInteger(0);

        WebGraphQlResponse result = interceptor(true)
                .intercept(request(), chainReturning(executed, calls))
                .block();

        assertThat(result).isSameAs(executed);
        assertThat(calls.get()).isEqualTo(1);
        verify(valueOperations, never()).set(anyString(), anyString(), any(Duration.class));
    }

    @Test
    void redisReadFailureFailsOpenAndExecutesChain() {
        when(valueOperations.get(anyString())).thenThrow(new RuntimeException("redis down"));
        WebGraphQlResponse executed = response(Map.of("profile", Map.of("firstName", "Live")));
        AtomicInteger calls = new AtomicInteger(0);

        WebGraphQlResponse result = interceptor(true)
                .intercept(request(), chainReturning(executed, calls))
                .block();

        assertThat(result).isSameAs(executed);
        assertThat(calls.get()).isEqualTo(1);
    }

    @Test
    void redisWriteFailureFailsOpenAndStillReturnsResponse() {
        when(valueOperations.get(anyString())).thenReturn(null);
        doThrow(new RuntimeException("redis down"))
                .when(valueOperations).set(anyString(), anyString(), any(Duration.class));
        WebGraphQlResponse executed = response(Map.of("profile", Map.of("firstName", "Live")));
        AtomicInteger calls = new AtomicInteger(0);

        WebGraphQlResponse result = interceptor(true)
                .intercept(request(), chainReturning(executed, calls))
                .block();

        assertThat(result).isSameAs(executed);
        assertThat(calls.get()).isEqualTo(1);
    }

    @Test
    void corruptedCacheEntryIsIgnoredAndChainIsExecuted() {
        when(valueOperations.get(anyString())).thenReturn("not-json");
        WebGraphQlResponse executed = response(Map.of("profile", Map.of("firstName", "Live")));
        AtomicInteger calls = new AtomicInteger(0);

        WebGraphQlResponse result = interceptor(true)
                .intercept(request(), chainReturning(executed, calls))
                .block();

        assertThat(result).isSameAs(executed);
        assertThat(calls.get()).isEqualTo(1);
    }

    @Test
    void disabledCacheNeverTouchesRedis() {
        WebGraphQlResponse executed = response(Map.of("profile", Map.of("firstName", "Live")));
        AtomicInteger calls = new AtomicInteger(0);

        WebGraphQlResponse result = interceptor(false)
                .intercept(request(), chainReturning(executed, calls))
                .block();

        assertThat(result).isSameAs(executed);
        assertThat(calls.get()).isEqualTo(1);
        verifyNoInteractions(redisTemplate);
    }

    @Test
    @SuppressWarnings("unchecked")
    void cacheKeyChangesWithVariablesAndDocument() {
        when(valueOperations.get(anyString())).thenReturn(null);
        WebGraphQlResponse executed = response(Map.of("profile", Map.of("firstName", "Live")));
        GraphQlQueryCacheInterceptor interceptor = interceptor(true);
        AtomicInteger calls = new AtomicInteger(0);

        WebGraphQlRequest french = request("{ profile(locale: $locale) { firstName } }", null,
                Map.of("locale", "fr"), new HttpHeaders());
        WebGraphQlRequest english = request("{ profile(locale: $locale) { firstName } }", null,
                Map.of("locale", "en"), new HttpHeaders());

        interceptor.intercept(french, chainReturning(executed, calls)).block();
        interceptor.intercept(english, chainReturning(executed, calls)).block();

        ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
        verify(valueOperations, times(2)).set(keyCaptor.capture(), anyString(), any(Duration.class));
        assertThat(keyCaptor.getAllValues()).hasSize(2);
        assertThat(keyCaptor.getAllValues().get(0)).isNotEqualTo(keyCaptor.getAllValues().get(1));
    }
}


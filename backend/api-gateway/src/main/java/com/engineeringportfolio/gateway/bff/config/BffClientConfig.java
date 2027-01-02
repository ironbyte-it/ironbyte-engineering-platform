package com.engineeringportfolio.gateway.bff.config;

import com.engineeringportfolio.gateway.config.GatewayProperties;
import io.netty.channel.ChannelOption;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.netty.http.client.HttpClient;

import java.net.URI;
import java.time.Duration;

/**
 * Configuration des clients HTTP du BFF GraphQL vers les microservices.
 *
 * <p>Chaque service possède son propre {@link WebClient} avec une base URL issue de
 * {@code app.gateway.*}, des timeouts courts (connect 2 s, réponse 5 s) et une limite
 * mémoire de 2 Mio pour éviter les réponses abusives. Aucun secret n'est configuré ici :
 * le BFF n'émet que des lectures publiques et l'identité est contrôlée en amont.
 */
@Configuration
public class BffClientConfig {

    public static final String PORTFOLIO_WEB_CLIENT = "portfolioBffWebClient";
    public static final String BLOG_WEB_CLIENT = "blogBffWebClient";
    public static final String ANALYTICS_WEB_CLIENT = "analyticsBffWebClient";

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(2);
    private static final Duration RESPONSE_TIMEOUT = Duration.ofSeconds(5);
    private static final int MAX_IN_MEMORY_SIZE = 2 * 1024 * 1024;

    @Bean(PORTFOLIO_WEB_CLIENT)
    public WebClient portfolioBffWebClient(WebClient.Builder builder, GatewayProperties properties) {
        return build(builder, properties.gateway().portfolio(), "portfolio");
    }

    @Bean(BLOG_WEB_CLIENT)
    public WebClient blogBffWebClient(WebClient.Builder builder, GatewayProperties properties) {
        return build(builder, properties.gateway().blog(), "blog");
    }

    @Bean(ANALYTICS_WEB_CLIENT)
    public WebClient analyticsBffWebClient(WebClient.Builder builder, GatewayProperties properties) {
        return build(builder, properties.gateway().analytics(), "analytics");
    }

    private WebClient build(WebClient.Builder builder, String baseUrl, String service) {
        String normalizedBaseUrl = normalizeBaseUrl(baseUrl, service);
        HttpClient httpClient = HttpClient.create()
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, (int) CONNECT_TIMEOUT.toMillis())
                .responseTimeout(RESPONSE_TIMEOUT);

        return builder.clone()
                .baseUrl(normalizedBaseUrl)
                .clientConnector(new ReactorClientHttpConnector(httpClient))
                .codecs(codecs -> codecs.defaultCodecs().maxInMemorySize(MAX_IN_MEMORY_SIZE))
                .build();
    }

    private static String normalizeBaseUrl(String baseUrl, String service) {
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalStateException("Base URL for " + service + " service is not configured");
        }
        URI uri;
        try {
            uri = URI.create(baseUrl.trim());
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException("Invalid base URL for " + service + " service", ex);
        }
        String scheme = uri.getScheme();
        if (scheme == null
                || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))
                || uri.getHost() == null
                || uri.getUserInfo() != null) {
            throw new IllegalStateException("Base URL for " + service + " service must be an absolute http(s) URL without credentials");
        }
        String normalized = uri.toString();
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized;
    }
}

package com.engineeringportfolio.gateway.bff.client;

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.core.codec.CodecException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import reactor.core.publisher.Mono;
import reactor.netty.http.client.PrematureCloseException;

import java.net.URI;
import java.util.List;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;

/**
 * Mutualise l'appel HTTP, la propagation des en-têtes et la traduction d'erreurs
 * des clients BFF (WebClient).
 *
 * <p>En-têtes propagés aux services aval :
 * <ul>
 *   <li>{@code X-Correlation-ID} : traçabilité bout en bout ;</li>
 *   <li>{@code Accept-Language} : locale déjà validée ({@code fr}/{@code en}) ;</li>
 *   <li>{@code Accept: application/json}.</li>
 * </ul>
 *
 * <p>Aucun jeton utilisateur n'est propagé aux services publics : les resolvers
 * n'exposent que des lectures publiques, et les endpoints admin restent protégés côté
 * service (le gateway n'est jamais la seule barrière de sécurité).
 */
final class BffWebClientSupport {

    static final String CORRELATION_ID_HEADER = "X-Correlation-ID";

    private BffWebClientSupport() {
    }

    static <T> Mono<T> get(WebClient client,
                           String service,
                           Function<org.springframework.web.util.UriBuilder, URI> uriFunction,
                           ParameterizedTypeReference<T> responseType,
                           String locale,
                           String correlationId,
                           boolean notFoundAsEmpty) {
        return client.get()
                .uri(uriFunction)
                .headers(headers -> applyHeaders(headers, locale, correlationId))
                .exchangeToMono(response -> decode(response, service, responseType, notFoundAsEmpty))
                .onErrorMap(ex -> translate(ex, service));
    }

    private static void applyHeaders(HttpHeaders headers, String locale, String correlationId) {
        headers.setAccept(List.of(MediaType.APPLICATION_JSON));
        if (locale != null && !locale.isBlank()) {
            headers.set(HttpHeaders.ACCEPT_LANGUAGE, locale);
        }
        if (correlationId != null && !correlationId.isBlank()) {
            headers.set(CORRELATION_ID_HEADER, correlationId);
        }
    }

    private static <T> Mono<T> decode(ClientResponse response,
                                      String service,
                                      ParameterizedTypeReference<T> responseType,
                                      boolean notFoundAsEmpty) {
        HttpStatusCode status = response.statusCode();
        if (status.is2xxSuccessful()) {
            return response.bodyToMono(responseType)
                    .switchIfEmpty(Mono.error(BffClientException.upstreamError(service, status.value())));
        }
        return response.releaseBody()
                .then(Mono.defer(() -> {
                    if (status.value() == 404) {
                        if (notFoundAsEmpty) {
                            return Mono.empty();
                        }
                        return Mono.error(BffClientException.notFound(service));
                    }
                    if (status.is5xxServerError()) {
                        return Mono.error(BffClientException.unavailable(service, null));
                    }
                    return Mono.error(BffClientException.upstreamError(service, status.value()));
                }));
    }

    private static BffClientException translate(Throwable ex, String service) {
        if (ex instanceof BffClientException bff) {
            return bff;
        }
        if (ex instanceof WebClientRequestException
                || ex instanceof TimeoutException
                || ex instanceof PrematureCloseException) {
            return BffClientException.unavailable(service, ex);
        }
        if (ex instanceof CodecException) {
            return BffClientException.upstreamError(service, 0);
        }
        return BffClientException.upstreamError(service, 0);
    }
}

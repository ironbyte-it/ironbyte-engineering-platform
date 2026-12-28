package com.engineeringportfolio.gateway.bff.client;

/**
 * Erreur normalisée lors d'un appel du BFF vers un microservice aval.
 *
 * <p>Le message est volontairement générique : aucun corps de réponse ni URL interne
 * n'est exposé au client GraphQL. Le resolver d'exceptions traduit cette erreur en
 * extension {@code code} contrôlée ({@code NOT_FOUND}, {@code UPSTREAM_UNAVAILABLE},
 * {@code UPSTREAM_ERROR}).
 */
public class BffClientException extends RuntimeException {

    public enum Kind {
        NOT_FOUND,
        UNAVAILABLE,
        ERROR
    }

    private final String service;
    private final Kind kind;
    private final int upstreamStatus;

    private BffClientException(String service,
                               Kind kind,
                               int upstreamStatus,
                               String message,
                               Throwable cause) {
        super(message, cause);
        this.service = service;
        this.kind = kind;
        this.upstreamStatus = upstreamStatus;
    }

    public static BffClientException notFound(String service) {
        return new BffClientException(service, Kind.NOT_FOUND, 404,
                "Resource not found in " + service + " service", null);
    }

    public static BffClientException unavailable(String service, Throwable cause) {
        return new BffClientException(service, Kind.UNAVAILABLE, 0,
                service + " service is temporarily unavailable", cause);
    }

    public static BffClientException upstreamError(String service, int upstreamStatus) {
        return new BffClientException(service, Kind.ERROR, upstreamStatus,
                "Unexpected response from " + service + " service", null);
    }

    public String service() {
        return service;
    }

    public Kind kind() {
        return kind;
    }

    /**
     * Code HTTP amont éventuel ({@code 0} si aucun statut HTTP n'a été reçu).
     */
    public int upstreamStatus() {
        return upstreamStatus;
    }

    /**
     * Code d'erreur GraphQL exposé au client.
     */
    public String code() {
        return switch (kind) {
            case NOT_FOUND -> "NOT_FOUND";
            case UNAVAILABLE -> "UPSTREAM_UNAVAILABLE";
            case ERROR -> "UPSTREAM_ERROR";
        };
    }
}

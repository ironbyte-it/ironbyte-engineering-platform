package com.engineeringportfolio.gateway.bff.support;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Validation des entrées GraphQL utilisées pour construire des appels REST aval.
 *
 * <p>Objectifs : empêcher toute injection dans les chemins/en-têtes HTTP aval
 * (CRLF, traversée de chemin), borner la pagination et normaliser la locale.
 */
public final class BffInputs {

    public static final int MAX_PAGE_SIZE = 50;
    public static final int MAX_PAGE_INDEX = 10_000;

    private static final String DEFAULT_LOCALE = "fr";
    private static final Set<String> SUPPORTED_LOCALES = Set.of("fr", "en");

    private static final Pattern SLUG_PATTERN = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9_-]{0,99}$");
    private static final Pattern FILTER_PATTERN = Pattern.compile("^[\\p{L}\\p{N}][\\p{L}\\p{N} _.'&+#()-]{0,49}$");

    private BffInputs() {
    }

    /**
     * Normalise la locale en minuscules et n'accepte que {@code fr} ou {@code en}.
     * Une valeur absente ou vide retombe sur {@code fr}.
     */
    public static String locale(String raw) {
        if (raw == null || raw.isBlank()) {
            return DEFAULT_LOCALE;
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        if (!SUPPORTED_LOCALES.contains(normalized)) {
            throw new InvalidGraphQlInputException("Unsupported locale. Supported values: fr, en");
        }
        return normalized;
    }

    public static String slug(String raw) {
        if (raw == null || !SLUG_PATTERN.matcher(raw).matches()) {
            throw new InvalidGraphQlInputException("Invalid slug format");
        }
        return raw;
    }

    /**
     * Valide un filtre optionnel (catégorie de projet, tag d'article). Une valeur absente
     * ou vide est retournée comme {@code null} (pas de filtre).
     */
    public static String filter(String raw, String fieldName) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        if (!FILTER_PATTERN.matcher(trimmed).matches()) {
            throw new InvalidGraphQlInputException("Invalid " + fieldName + " filter");
        }
        return trimmed;
    }

    public static int page(Integer page, int defaultValue) {
        int value = page == null ? defaultValue : page;
        if (value < 0 || value > MAX_PAGE_INDEX) {
            throw new InvalidGraphQlInputException("page must be between 0 and " + MAX_PAGE_INDEX);
        }
        return value;
    }

    public static int size(Integer size, int defaultValue) {
        int value = size == null ? defaultValue : size;
        if (value < 1 || value > MAX_PAGE_SIZE) {
            throw new InvalidGraphQlInputException("size must be between 1 and " + MAX_PAGE_SIZE);
        }
        return value;
    }
}

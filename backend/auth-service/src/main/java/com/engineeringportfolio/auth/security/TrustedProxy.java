package com.engineeringportfolio.auth.security;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;

/**
 * A validated trusted-proxy CIDR block. Parsing is strict and fail-closed: any malformed
 * entry rejects the whole configuration at startup instead of being silently ignored.
 */
public record TrustedProxy(byte[] network, int prefixLength) {

    private static final int MAX_ENTRY_LENGTH = 64;
    private static final String ALLOWED_IP_LITERAL = "^[0-9a-fA-F:.]+$";

    public static List<TrustedProxy> parseAll(List<String> entries) {
        if (entries == null || entries.isEmpty()) {
            return List.of();
        }
        List<TrustedProxy> parsed = new ArrayList<>(entries.size());
        for (String entry : entries) {
            parsed.add(parse(entry));
        }
        return List.copyOf(parsed);
    }

    public static TrustedProxy parse(String rawEntry) {
        if (rawEntry == null) {
            throw new IllegalArgumentException("Trusted proxy entry must not be null");
        }
        String entry = rawEntry.trim();
        if (entry.isEmpty() || entry.length() > MAX_ENTRY_LENGTH) {
            throw new IllegalArgumentException("Invalid trusted proxy entry: " + rawEntry);
        }
        String[] parts = entry.split("/", -1);
        if (parts.length > 2) {
            throw new IllegalArgumentException("Invalid trusted proxy CIDR: " + rawEntry);
        }
        String addressPart = parts[0].trim();
        if (!addressPart.matches(ALLOWED_IP_LITERAL) || (!addressPart.contains(".") && !addressPart.contains(":"))) {
            throw new IllegalArgumentException("Trusted proxy must be an IP literal or CIDR: " + rawEntry);
        }
        InetAddress address;
        try {
            address = InetAddress.getByName(addressPart);
        } catch (Exception ex) {
            throw new IllegalArgumentException("Invalid trusted proxy address: " + rawEntry, ex);
        }
        byte[] network = address.getAddress();
        int maxPrefix = network.length * 8;
        int prefix;
        if (parts.length == 2) {
            try {
                prefix = Integer.parseInt(parts[1].trim());
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException("Invalid trusted proxy prefix: " + rawEntry, ex);
            }
        } else {
            prefix = maxPrefix;
        }
        if (prefix <= 0 || prefix > maxPrefix) {
            throw new IllegalArgumentException(
                    "Trusted proxy prefix must be between 1 and " + maxPrefix + ": " + rawEntry);
        }
        return new TrustedProxy(network, prefix);
    }

    public boolean matches(String ip) {
        try {
            InetAddress candidate = InetAddress.getByName(ip);
            byte[] cand = candidate.getAddress();
            if (cand.length != network.length) {
                return false;
            }
            int fullBytes = prefixLength / 8;
            int remainingBits = prefixLength % 8;
            for (int i = 0; i < fullBytes; i++) {
                if (cand[i] != network[i]) {
                    return false;
                }
            }
            if (remainingBits > 0) {
                int mask = (0xFF << (8 - remainingBits)) & 0xFF;
                return (cand[fullBytes] & mask) == (network[fullBytes] & mask);
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}

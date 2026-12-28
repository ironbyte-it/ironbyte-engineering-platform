package com.engineeringportfolio.gateway.security;

import com.engineeringportfolio.gateway.config.GatewayProperties;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;

/**
 * Résout l'IP réelle du client en tenant compte des proxys de confiance.
 *
 * <p>Si {@code app.security.rate-limit.trust-forwarded-headers} est {@code false} (défaut),
 * on utilise directement {@code remoteAddr}. Si {@code true}, on analyse l'en-tête
 * {@code X-Forwarded-For} uniquement lorsque {@code remoteAddr} appartient à l'un des
 * {@code app.security.rate-limit.trusted-proxies} (IP ou CIDR), afin d'éviter le spoofing
 * d'IP par un client malveillant.
 *
 * <p>Lorsque plusieurs sauts existent, les entrées sont parcourues de droite à gauche :
 * les proxys de confiance sont ignorés et la première IP non fiable rencontrée est
 * l'IP réelle du client (le client ne peut pas usurper les entrées ajoutées par les proxys).
 */
@Component
public class ClientIpResolver {

    private static final int MAX_XFF_LENGTH = 1024;
    private static final int MAX_XFF_ENTRIES = 10;
    private static final String UNKNOWN_IP = "unknown";
    private static final List<String> DEFAULT_TRUSTED_PROXIES = List.of("127.0.0.1", "::1");

    private final boolean trustForwardedHeaders;
    private final List<CidrBlock> trustedProxies;

    public ClientIpResolver(GatewayProperties properties) {
        GatewayProperties.SecurityConfig security = properties != null ? properties.security() : null;
        GatewayProperties.SecurityConfig.RateLimitConfig rateLimit = security != null ? security.rateLimit() : null;

        this.trustForwardedHeaders = rateLimit != null && rateLimit.trustForwardedHeaders();
        List<String> configuredProxies = rateLimit != null ? rateLimit.trustedProxies() : null;
        this.trustedProxies = parseCidrs(configuredProxies != null ? configuredProxies : DEFAULT_TRUSTED_PROXIES);
    }

    public String resolve(ServerHttpRequest request) {
        InetSocketAddress remoteAddress = request.getRemoteAddress();
        String remoteAddr = null;
        if (remoteAddress != null && remoteAddress.getAddress() != null) {
            remoteAddr = normalizeIp(remoteAddress.getAddress().getHostAddress());
        }

        if (!trustForwardedHeaders || remoteAddr == null || !isTrustedProxy(remoteAddr)) {
            return remoteAddr != null ? remoteAddr : UNKNOWN_IP;
        }

        List<String> headerValues = request.getHeaders().get("X-Forwarded-For");
        if (headerValues == null || headerValues.isEmpty()) {
            return remoteAddr;
        }

        List<String> ips = parseXff(headerValues);
        if (ips == null) {
            // En-tête trop volumineux ou trop d'entrées : on ignore XFF par sécurité
            return remoteAddr;
        }

        // Parcours de droite à gauche en sautant les proxies de confiance
        for (int i = ips.size() - 1; i >= 0; i--) {
            String ip = ips.get(i);
            if (!isTrustedProxy(ip)) {
                return ip;
            }
        }
        return !ips.isEmpty() ? ips.get(0) : remoteAddr;
    }

    private List<String> parseXff(List<String> headerValues) {
        List<String> ips = new ArrayList<>();
        int totalLength = 0;
        for (String header : headerValues) {
            if (header == null) {
                continue;
            }
            totalLength += header.length();
            if (totalLength > MAX_XFF_LENGTH) {
                return null;
            }
            for (String part : header.split(",")) {
                if (ips.size() >= MAX_XFF_ENTRIES) {
                    return null;
                }
                String normalized = normalizeIp(part);
                if (normalized != null) {
                    ips.add(normalized);
                }
            }
        }
        return ips;
    }

    private boolean isTrustedProxy(String ip) {
        for (CidrBlock block : trustedProxies) {
            if (block.matches(ip)) {
                return true;
            }
        }
        return false;
    }

    private List<CidrBlock> parseCidrs(List<String> raw) {
        List<CidrBlock> list = new ArrayList<>();
        if (raw == null) {
            return list;
        }
        for (String entry : raw) {
            if (entry == null) {
                continue;
            }
            for (String token : entry.split(",")) {
                String trimmed = token.trim();
                if (trimmed.isEmpty()) {
                    continue;
                }
                try {
                    list.add(CidrBlock.parse(trimmed));
                } catch (Exception ignored) {
                    // Entrée invalide ignorée (fail-safe : le proxy ne sera pas considéré comme fiable)
                }
            }
        }
        return list;
    }

    private String normalizeIp(String candidate) {
        if (candidate == null) {
            return null;
        }
        String ip = candidate.trim();
        if (ip.isEmpty() || ip.length() > 45) {
            return null;
        }
        // N'accepte que des littéraux IPv4/IPv6 (jamais de hostname résolu par DNS)
        if (!ip.matches("^[0-9a-fA-F:.\\[\\]]+$")) {
            return null;
        }
        if (ip.startsWith("[") && ip.endsWith("]")) {
            ip = ip.substring(1, ip.length() - 1);
            if (ip.isEmpty()) {
                return null;
            }
        }
        try {
            return InetAddress.getByName(ip).getHostAddress();
        } catch (Exception e) {
            return null;
        }
    }

    private record CidrBlock(byte[] network, int prefixLength) {
        static CidrBlock parse(String cidr) throws Exception {
            String[] parts = cidr.split("/");
            InetAddress address = InetAddress.getByName(parts[0].trim());
            int maxPrefix = address.getAddress().length * 8;
            int prefix = parts.length > 1 ? Integer.parseInt(parts[1].trim()) : maxPrefix;
            if (prefix < 0 || prefix > maxPrefix) {
                throw new IllegalArgumentException("Invalid CIDR prefix length: " + prefix);
            }
            return new CidrBlock(address.getAddress(), prefix);
        }

        boolean matches(String ip) {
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
                    int mask = 0xFF << (8 - remainingBits);
                    return (cand[fullBytes] & mask) == (network[fullBytes] & mask);
                }
                return true;
            } catch (Exception e) {
                return false;
            }
        }
    }
}

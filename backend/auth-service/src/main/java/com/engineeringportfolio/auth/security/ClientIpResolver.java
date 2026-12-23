package com.engineeringportfolio.auth.security;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.env.Environment;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;

public class ClientIpResolver {

    private static final int MAX_XFF_LENGTH = 1024;
    private static final int MAX_XFF_ENTRIES = 10;

    private final boolean trustForwardedHeaders;
    private final List<CidrBlock> trustedProxies;

    public ClientIpResolver(Environment environment) {
        this.trustForwardedHeaders = Boolean.parseBoolean(
                environment.getProperty("app.rate-limit.trust-forwarded-headers", "false")
        );
        String raw = environment.getProperty("app.rate-limit.trusted-proxies", "127.0.0.1,::1");
        this.trustedProxies = parseCidrs(raw);
    }

    public String resolve(HttpServletRequest request) {
        String remoteAddr = normalizeIp(request.getRemoteAddr());
        if (!trustForwardedHeaders || remoteAddr == null || !isTrustedProxy(remoteAddr)) {
            return remoteAddr != null ? remoteAddr : "unknown";
        }

        String xff = request.getHeader("X-Forwarded-For");
        if (xff == null || xff.isBlank() || xff.length() > MAX_XFF_LENGTH) {
            return remoteAddr;
        }

        String[] parts = xff.split(",");
        if (parts.length > MAX_XFF_ENTRIES) {
            return remoteAddr;
        }

        List<String> ips = new ArrayList<>();
        for (String part : parts) {
            String ip = normalizeIp(part.trim());
            if (ip != null) {
                ips.add(ip);
            }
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

    private boolean isTrustedProxy(String ip) {
        for (CidrBlock block : trustedProxies) {
            if (block.matches(ip)) {
                return true;
            }
        }
        return false;
    }

    private List<CidrBlock> parseCidrs(String raw) {
        List<CidrBlock> list = new ArrayList<>();
        if (raw == null) {
            return list;
        }
        for (String token : raw.split(",")) {
            String trimmed = token.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            try {
                list.add(CidrBlock.parse(trimmed));
            } catch (Exception ignored) {
                // ignore invalid entries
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
        if (!ip.matches("^[0-9a-fA-F:.\\[\\]]+$")) {
            return null;
        }
        if (ip.startsWith("[") && ip.endsWith("]")) {
            ip = ip.substring(1, ip.length() - 1);
        }
        if (ip.indexOf(':') > 0 && ip.indexOf(':') == ip.lastIndexOf(':') && ip.contains(".")) {
            ip = ip.substring(0, ip.indexOf(':'));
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
            int prefix = parts.length > 1
                    ? Integer.parseInt(parts[1].trim())
                    : address.getAddress().length * 8;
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
package com.engineeringportfolio.auth.security;

import com.engineeringportfolio.auth.config.RateLimitProperties;
import jakarta.servlet.http.HttpServletRequest;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;

public class ClientIpResolver {

    private static final int MAX_XFF_LENGTH = 1024;
    private static final int MAX_XFF_ENTRIES = 10;

    private final boolean trustForwardedHeaders;
    private final List<TrustedProxy> trustedProxies;

    public ClientIpResolver(RateLimitProperties properties) {
        this.trustForwardedHeaders = properties.trustForwardedHeaders();
        this.trustedProxies = TrustedProxy.parseAll(properties.trustedProxies());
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
        for (TrustedProxy block : trustedProxies) {
            if (block.matches(ip)) {
                return true;
            }
        }
        return false;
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
}

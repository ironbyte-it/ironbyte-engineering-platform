package com.engineeringportfolio.gateway.security;

import com.engineeringportfolio.gateway.config.GatewayProperties;
import org.junit.jupiter.api.Test;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ClientIpResolverTest {

    private static final String TRUSTED_PROXY = "127.0.0.1";
    private static final String CLIENT_IP = "203.0.113.5";

    private static ClientIpResolver resolver(boolean trustForwardedHeaders, List<String> trustedProxies) {
        GatewayProperties properties = new GatewayProperties(
                null,
                new GatewayProperties.SecurityConfig(
                        "http://localhost:8081/api/v1/auth/.well-known/jwks.json",
                        null,
                        new GatewayProperties.SecurityConfig.RateLimitConfig(
                                20, 10, 30, 100, trustForwardedHeaders, trustedProxies)
                ),
                null,
                null
        );
        return new ClientIpResolver(properties);
    }

    private static ServerHttpRequest request(String remoteIp, String... xffHeaders) throws Exception {
        if (remoteIp == null) {
            MockServerHttpRequest.BaseBuilder<?> builder = MockServerHttpRequest.get("http://localhost/api");
            for (String header : xffHeaders) {
                builder.header("X-Forwarded-For", header);
            }
            return builder.build();
        }
        MockServerHttpRequest.BaseBuilder<?> builder = MockServerHttpRequest.get("http://localhost/api")
                .remoteAddress(new InetSocketAddress(InetAddress.getByName(remoteIp), 12345));
        for (String header : xffHeaders) {
            builder.header("X-Forwarded-For", header);
        }
        return builder.build();
    }

    @Test
    void returnsRemoteAddrWhenForwardedHeadersNotTrusted() throws Exception {
        ClientIpResolver resolver = resolver(false, List.of(TRUSTED_PROXY, "::1"));

        assertThat(resolver.resolve(request(CLIENT_IP, "10.0.0.1"))).isEqualTo(CLIENT_IP);
    }

    @Test
    void ignoresXffFromUntrustedRemoteEvenWhenForwardedHeadersAreTrusted() throws Exception {
        ClientIpResolver resolver = resolver(true, List.of(TRUSTED_PROXY, "::1"));

        // Le client tente d'usurper 1.2.3.4 mais sa connexion ne vient pas d'un proxy de confiance
        assertThat(resolver.resolve(request(CLIENT_IP, "1.2.3.4"))).isEqualTo(CLIENT_IP);
    }

    @Test
    void usesXffWhenRemoteAddrIsTrustedProxy() throws Exception {
        ClientIpResolver resolver = resolver(true, List.of(TRUSTED_PROXY, "::1"));

        assertThat(resolver.resolve(request(TRUSTED_PROXY, CLIENT_IP))).isEqualTo(CLIENT_IP);
    }

    @Test
    void skipsTrustedProxiesRightToLeftAndDefeatsSpoofedLeftEntry() throws Exception {
        ClientIpResolver resolver = resolver(true, List.of(TRUSTED_PROXY, "10.0.0.0/8"));

        // XFF : entrée usurpée par le client (1.2.3.4), vraie IP client, puis proxy interne
        String result = resolver.resolve(request(TRUSTED_PROXY, "1.2.3.4, 203.0.113.5, 10.0.0.2"));

        assertThat(result).isEqualTo("203.0.113.5");
    }

    @Test
    void handlesMultipleXffHeaderLines() throws Exception {
        ClientIpResolver resolver = resolver(true, List.of(TRUSTED_PROXY));

        // Client usurpe 1.2.3.4 dans un premier header ; le proxy ajoute la vraie IP dans un second
        String result = resolver.resolve(request(TRUSTED_PROXY, "1.2.3.4", "203.0.113.5"));

        assertThat(result).isEqualTo("203.0.113.5");
    }

    @Test
    void fallsBackToRemoteAddrWhenXffIsTooLong() throws Exception {
        ClientIpResolver resolver = resolver(true, List.of(TRUSTED_PROXY));
        StringBuilder huge = new StringBuilder();
        while (huge.length() <= 1100) {
            huge.append("203.0.113.5,");
        }

        assertThat(resolver.resolve(request(TRUSTED_PROXY, huge.toString()))).isEqualTo(TRUSTED_PROXY);
    }

    @Test
    void fallsBackToRemoteAddrWhenTooManyXffEntries() throws Exception {
        ClientIpResolver resolver = resolver(true, List.of(TRUSTED_PROXY));
        String[] entries = new String[11];
        Arrays.fill(entries, "203.0.113.5");

        assertThat(resolver.resolve(request(TRUSTED_PROXY, String.join(",", entries))))
                .isEqualTo(TRUSTED_PROXY);
    }

    @Test
    void fallsBackToRemoteAddrWhenXffContainsNoValidIp() throws Exception {
        ClientIpResolver resolver = resolver(true, List.of(TRUSTED_PROXY));

        assertThat(resolver.resolve(request(TRUSTED_PROXY, "evil.example.com, <script>"))).isEqualTo(TRUSTED_PROXY);
    }

    @Test
    void returnsRemoteAddrWhenNoXffHeader() throws Exception {
        ClientIpResolver resolver = resolver(true, List.of(TRUSTED_PROXY));

        assertThat(resolver.resolve(request(TRUSTED_PROXY))).isEqualTo(TRUSTED_PROXY);
    }

    @Test
    void returnsUnknownWhenRemoteAddrIsNull() {
        ClientIpResolver resolver = resolver(false, List.of(TRUSTED_PROXY));
        ServerHttpRequest request = MockServerHttpRequest.get("http://localhost/api").build();

        assertThat(resolver.resolve(request)).isEqualTo("unknown");
    }

    @Test
    void ignoresInvalidTrustedProxyEntriesAndStillMatchesValidCidr() throws Exception {
        ClientIpResolver resolver = resolver(true, List.of("not-an-ip", "10.0.0.0/99", "10.0.0.0/8"));

        // 10.1.2.3 correspond au CIDR valide 10.0.0.0/8 -> XFF est analysé
        assertThat(resolver.resolve(request("10.1.2.3", CLIENT_IP))).isEqualTo(CLIENT_IP);
        // 203.0.113.5 n'est pas un proxy de confiance -> XFF ignoré
        assertThat(resolver.resolve(request(CLIENT_IP, "1.2.3.4"))).isEqualTo(CLIENT_IP);
    }

    @Test
    void supportsIpv6LoopbackAsTrustedProxy() throws Exception {
        ClientIpResolver resolver = resolver(true, List.of("::1"));
        String expected = InetAddress.getByName("2001:db8::1").getHostAddress();

        assertThat(resolver.resolve(request("::1", "2001:db8::1"))).isEqualTo(expected);
    }
}

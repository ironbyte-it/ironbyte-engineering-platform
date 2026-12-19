package com.engineeringportfolio.auth.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

@Configuration
public class OpenApiConfig {

    public static final String BEARER_AUTH_SCHEME = "bearerAuth";

    @Bean
    public OpenAPI authServiceOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("IronByte — Auth Service API")
                        .version("v1")
                        .description("""
                                Microservice d'authentification et d'autorisation (Java 21 / Spring Boot 3.5).
                                - Signature JWT asymétrique **RS256** + endpoint JWKS (`/.well-known/jwks.json`)
                                - Rotation des Refresh Tokens (cookie `HttpOnly` + détection de réutilisation)
                                - Révocation immédiate des Access Tokens via Redis (`/logout`)
                                - Format d'erreur unifié **RFC 7807**
                                """)
                        .contact(new Contact()
                                .name("IronByte Engineering Platform")
                                .url("https://github.com/ironbyte-it/ironbyte-engineering-platform")))
                .servers(List.of(
                        new Server().url("http://localhost:8081").description("Auth Service (Direct Local)"),
                        new Server().url("http://localhost:8080").description("API Gateway (Future Target)")
                ))
                .components(new Components()
                        .addSecuritySchemes(BEARER_AUTH_SCHEME, new SecurityScheme()
                                .name(BEARER_AUTH_SCHEME)
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT")
                                .description("Entrez le JWT accessToken retourné par /login ou /register")));
    }
}

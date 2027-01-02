package com.engineeringportfolio.gateway;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/**
 * Vérifie que le contexte Spring complet démarre : beans de filtres, résolveur d'IP,
 * configuration de sécurité, propriétés typées et clients (sans connexion Redis requise au démarrage).
 */
@SpringBootTest
@ActiveProfiles("test")
class GatewayApplicationTests {

    @Test
    void contextLoads() {
        // Le chargement du contexte suffit : un échec de bean fait échouer le test
    }
}

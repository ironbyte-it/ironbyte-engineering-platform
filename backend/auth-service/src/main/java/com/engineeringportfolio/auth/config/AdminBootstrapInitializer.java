package com.engineeringportfolio.auth.config;

import com.engineeringportfolio.auth.entity.Role;
import com.engineeringportfolio.auth.entity.User;
import com.engineeringportfolio.auth.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class AdminBootstrapInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrapInitializer.class);

    private final AuthProperties properties;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public AdminBootstrapInitializer(
            AuthProperties properties,
            UserRepository userRepository,
            PasswordEncoder passwordEncoder
    ) {
        this.properties = properties;
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        AuthProperties.BootstrapAdmin cfg = properties.bootstrapAdmin();
        if (cfg == null || !cfg.enabled()) {
            return;
        }
        if (cfg.email() == null || cfg.email().isBlank() || cfg.password() == null || cfg.password().isBlank()) {
            log.warn("Bootstrap admin enabled, but email/password env vars are missing; skipping.");
            return;
        }
        if (userRepository.existsByRole(Role.ADMIN)) {
            return;
        }

        String normalizedEmail = cfg.email().trim().toLowerCase();
        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            return;
        }

        User admin = new User();
        admin.setUsername(cfg.username() != null && !cfg.username().isBlank() ? cfg.username().trim() : "Portfolio Admin");
        admin.setEmail(normalizedEmail);
        admin.setPasswordHash(passwordEncoder.encode(cfg.password()));
        admin.setRole(Role.ADMIN);
        admin.setEnabled(true);

        userRepository.save(admin);
        log.info("Bootstrapped initial ADMIN account for email={}", normalizedEmail);
    }
}

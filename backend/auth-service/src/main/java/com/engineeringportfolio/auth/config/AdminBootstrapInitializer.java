package com.engineeringportfolio.auth.config;

import com.engineeringportfolio.auth.entity.Role;
import com.engineeringportfolio.auth.entity.User;
import com.engineeringportfolio.auth.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.util.Base64;

@Component
public class AdminBootstrapInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrapInitializer.class);
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthProperties properties;
    private final Environment environment;

    public AdminBootstrapInitializer(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            AuthProperties properties,
            Environment environment
    ) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.properties = properties;
        this.environment = environment;
    }

    @Override
    public void run(ApplicationArguments args) {
        AuthProperties.BootstrapAdmin admin = properties.bootstrapAdmin();
        if (admin == null || !admin.enabled()) {
            return;
        }
        if (admin.email() == null || admin.email().isBlank()) {
            log.warn("Bootstrap admin enabled but APP_BOOTSTRAP_ADMIN_EMAIL is empty; skipping.");
            return;
        }
        if (userRepository.existsByEmailIgnoreCase(admin.email().trim().toLowerCase())) {
            return;
        }

        String password = admin.password();
        if (password == null || password.isBlank()) {
            if (environment.acceptsProfiles(Profiles.of("prod"))) {
                throw new IllegalStateException("Bootstrap admin password is required in production");
            }
            password = generateRandomPassword();
            log.warn("APP_BOOTSTRAP_ADMIN_PASSWORD not set. Generated local bootstrap admin password for {}: {} (shown once; set the env var to override)",
                    admin.email(), password);
        }

        User user = new User();
        user.setUsername(admin.username() != null && !admin.username().isBlank() ? admin.username() : "Admin");
        user.setEmail(admin.email().trim().toLowerCase());
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setRole(Role.ADMIN);
        user.setEnabled(true);
        userRepository.save(user);
        log.info("Bootstrap admin created email={}", user.getEmail());
    }

    private String generateRandomPassword() {
        byte[] bytes = new byte[24];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
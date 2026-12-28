package com.engineeringportfolio.auth.config;

import com.engineeringportfolio.auth.entity.Role;
import com.engineeringportfolio.auth.entity.User;
import com.engineeringportfolio.auth.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.ApplicationArguments;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminBootstrapInitializerTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private AuthProperties properties;

    @Mock
    private Environment environment;

    @InjectMocks
    private AdminBootstrapInitializer initializer;

    @Test
    void skipsWhenBootstrapAdminDisabled() {
        when(properties.bootstrapAdmin()).thenReturn(
                new AuthProperties.BootstrapAdmin(false, "Admin", "admin@test.com", "password")
        );

        initializer.run(null);

        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void skipsWhenEmailMissing() {
        when(properties.bootstrapAdmin()).thenReturn(
                new AuthProperties.BootstrapAdmin(true, "Admin", "", "password")
        );

        initializer.run(null);

        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void skipsWhenAdminAlreadyExists() {
        when(properties.bootstrapAdmin()).thenReturn(
                new AuthProperties.BootstrapAdmin(true, "Admin", "admin@test.com", "password")
        );
        when(userRepository.existsByEmailIgnoreCase("admin@test.com")).thenReturn(true);

        initializer.run(null);

        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void prodRequiresPassword() {
        when(properties.bootstrapAdmin()).thenReturn(
                new AuthProperties.BootstrapAdmin(true, "Admin", "admin@test.com", null)
        );
        when(environment.acceptsProfiles(Profiles.of("prod"))).thenReturn(true);

        assertThatThrownBy(() -> initializer.run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("password is required in production");
    }

    @Test
    void localGeneratesRandomPassword() {
        when(properties.bootstrapAdmin()).thenReturn(
                new AuthProperties.BootstrapAdmin(true, "Admin", "admin@test.com", null)
        );
        when(environment.acceptsProfiles(Profiles.of("prod"))).thenReturn(false);
        when(userRepository.existsByEmailIgnoreCase("admin@test.com")).thenReturn(false);
        when(passwordEncoder.encode(any(String.class))).thenReturn("hashed-password");

        ApplicationArguments args = mock(ApplicationArguments.class);
        initializer.run(args);

        verify(userRepository).save(any(User.class));
    }
}

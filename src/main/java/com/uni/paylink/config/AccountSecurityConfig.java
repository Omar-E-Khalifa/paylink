package com.uni.paylink.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Password hashing and method-level authorization for the Sprint 1 modules.
 *
 * <p>BCrypt is the only place a password is turned into a hash; the plain password is never stored
 * or logged. {@code @EnableMethodSecurity} activates the {@code @PreAuthorize} checks on the
 * admin endpoints (NFR-08). Token issuing/validation is the security owner's Sprint 1 task.
 */
@Configuration
@EnableMethodSecurity
public class AccountSecurityConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}

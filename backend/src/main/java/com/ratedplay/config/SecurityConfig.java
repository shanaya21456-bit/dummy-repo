package com.ratedplay.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Stateless JWT resource server. Tokens come from the auth service (phone / Apple / Google sign-in);
 * the subject is the player id. Admin endpoints need the {@code admin} scope.
 */
@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    SecurityFilterChain api(HttpSecurity http, com.ratedplay.auth.AuthService auth, Environment env)
            throws Exception {
        String jwtSecret = env.getProperty("ratedplay.auth.jwt-secret", "");
        return http
                .csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers("/actuator/health/**", "/actuator/prometheus").permitAll()
                        // Authenticated by the provider's HMAC signature, not a JWT.
                        .requestMatchers(HttpMethod.POST, "/v1/payments/webhook").permitAll()
                        .requestMatchers("/v1/auth/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/v1/rating-verifications/**").permitAll()
                        .requestMatchers("/v1/admin/**").hasAuthority("SCOPE_admin")
                        .requestMatchers("/v1/**").authenticated()
                        .anyRequest().denyAll())
                .oauth2ResourceServer(o -> {
                    if (jwtSecret != null && !jwtSecret.isBlank()) {
                        // Tokens we issued ourselves via phone OTP (HS256).
                        o.jwt(jwt -> jwt.decoder(org.springframework.security.oauth2.jwt.NimbusJwtDecoder
                                .withSecretKey(auth.signingKey())
                                .macAlgorithm(org.springframework.security.oauth2.jose.jws.MacAlgorithm.HS256)
                                .build()));
                    } else {
                        o.jwt(Customizer.withDefaults());
                    }
                })
                .build();
    }
}

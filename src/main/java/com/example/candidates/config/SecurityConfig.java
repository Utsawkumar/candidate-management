package com.example.candidates.config;

import com.example.candidates.exception.ProblemDetailWriter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.ArrayList;
import java.util.List;

@Configuration
@EnableConfigurationProperties({AppSecurityProperties.class, AppRateLimitProperties.class})
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            ProblemDetailWriter problemDetailWriter,
            @Value("${app.openapi.public:false}") boolean openApiPublic) throws Exception {
        return http
                .csrf(AbstractHttpConfigurer::disable)
                .cors(Customizer.withDefaults())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .headers(headers -> headers
                        .contentTypeOptions(Customizer.withDefaults())
                        .frameOptions(frame -> frame.deny())
                        .referrerPolicy(referrer -> referrer
                                .policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER))
                        .cacheControl(Customizer.withDefaults())
                        .permissionsPolicyHeader(policy -> policy
                                .policy("geolocation=(), microphone=(), camera=()"))
                        .contentSecurityPolicy(csp -> csp
                                .policyDirectives(openApiPublic
                                        ? "default-src 'self'; img-src 'self' data:; style-src 'self' 'unsafe-inline'; script-src 'self' 'unsafe-inline'; frame-ancestors 'none'"
                                        : "default-src 'none'; frame-ancestors 'none'")))
                .authorizeHttpRequests(auth -> {
                    auth.requestMatchers("/actuator/health", "/actuator/health/**").permitAll();
                    auth.requestMatchers("/actuator/**").hasRole("ADMIN");
                    if (openApiPublic) {
                        auth.requestMatchers("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**").permitAll();
                    } else {
                        auth.requestMatchers("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**").hasRole("ADMIN");
                    }
                    auth.requestMatchers(HttpMethod.GET, "/api/v1/candidates", "/api/v1/candidates/**")
                            .hasAnyRole("READER", "ADMIN");
                    auth.requestMatchers(HttpMethod.POST, "/api/v1/candidates").hasRole("ADMIN");
                    auth.requestMatchers(HttpMethod.PUT, "/api/v1/candidates/**").hasRole("ADMIN");
                    auth.requestMatchers(HttpMethod.DELETE, "/api/v1/candidates/**").hasRole("ADMIN");
                    auth.anyRequest().authenticated();
                })
                .httpBasic(basic -> basic.authenticationEntryPoint((request, response, authException) -> {
                    response.setHeader("WWW-Authenticate", "Basic realm=\"Candidate Management API\"");
                    problemDetailWriter.write(request, response, HttpStatus.UNAUTHORIZED,
                            "Authentication is required to access this resource.");
                }))
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint((request, response, authException) -> {
                            response.setHeader("WWW-Authenticate", "Basic realm=\"Candidate Management API\"");
                            problemDetailWriter.write(request, response, HttpStatus.UNAUTHORIZED,
                                    "Authentication is required to access this resource.");
                        })
                        .accessDeniedHandler((request, response, accessDeniedException) ->
                                problemDetailWriter.write(request, response, HttpStatus.FORBIDDEN,
                                        "You do not have permission to perform this action.")))
                .build();
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource(
            @Value("${app.cors.allowed-origins:}") List<String> allowedOrigins) {
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        List<String> validOrigins = allowedOrigins == null ? List.of() : allowedOrigins.stream()
                .filter(origin -> origin != null && !origin.isBlank())
                .toList();
        if (!validOrigins.isEmpty()) {
            CorsConfiguration config = new CorsConfiguration();
            config.setAllowedOrigins(validOrigins);
            config.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
            config.setAllowedHeaders(List.of("Authorization", "Content-Type", "If-Match", "X-Request-Id"));
            config.setExposedHeaders(List.of("ETag", "X-Request-Id", "X-RateLimit-Remaining", "Retry-After"));
            config.setMaxAge(3600L);
            source.registerCorsConfiguration("/api/**", config);
        }
        return source;
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(10);
    }

    @Bean
    UserDetailsService userDetailsService(PasswordEncoder encoder, AppSecurityProperties properties) {
        List<UserDetails> users = new ArrayList<>();
        users.add(User.withUsername(properties.getUsername())
                .password(encodeIfNeeded(encoder, properties.getPassword()))
                .roles("ADMIN", "READER", "USER")
                .build());
        if (properties.hasReaderAccount()) {
            users.add(User.withUsername(properties.getReaderUsername())
                    .password(encodeIfNeeded(encoder, properties.getReaderPassword()))
                    .roles("READER")
                    .build());
        }
        return new InMemoryUserDetailsManager(users);
    }

    private String encodeIfNeeded(PasswordEncoder encoder, String rawOrHashed) {
        if (rawOrHashed.startsWith("$2a$") || rawOrHashed.startsWith("$2b$") || rawOrHashed.startsWith("$2y$")) {
            return rawOrHashed;
        }
        return encoder.encode(rawOrHashed);
    }
}

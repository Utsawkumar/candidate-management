package com.example.candidates.config;

import jakarta.annotation.PostConstruct;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Set;

/**
 * Externalized security configuration properties with fail-fast credential checks for production.
 */
@ConfigurationProperties(prefix = "app.security")
public class AppSecurityProperties {

    private static final Set<String> DISALLOWED_WEAK_PASSWORDS = Set.of(
            "admin", "password", "changeme", "secret",
            "local-dev-only-change-me", "local-reader-only-change-me"
    );

    private String username;
    private String password;
    private String readerUsername;
    private String readerPassword;
    private boolean requireStrongCredentials = true;

    @PostConstruct
    public void validate() {
        if (username == null || username.isBlank() || password == null || password.isBlank()) {
            throw new IllegalStateException("app.security.username and app.security.password must be configured.");
        }
        if (requireStrongCredentials) {
            if (password.length() < 12 || DISALLOWED_WEAK_PASSWORDS.contains(password.toLowerCase())) {
                throw new IllegalStateException(
                        "Weak or default app.security.password is not permitted when require-strong-credentials=true.");
            }
            if (hasReaderAccount() && (readerPassword.length() < 12
                    || DISALLOWED_WEAK_PASSWORDS.contains(readerPassword.toLowerCase()))) {
                throw new IllegalStateException(
                        "Weak or default app.security.reader-password is not permitted when require-strong-credentials=true.");
            }
        }
    }

    public boolean hasReaderAccount() {
        return readerUsername != null && !readerUsername.isBlank()
                && readerPassword != null && !readerPassword.isBlank();
    }

    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }
    public String getReaderUsername() { return readerUsername; }
    public void setReaderUsername(String readerUsername) { this.readerUsername = readerUsername; }
    public String getReaderPassword() { return readerPassword; }
    public void setReaderPassword(String readerPassword) { this.readerPassword = readerPassword; }
    public boolean isRequireStrongCredentials() { return requireStrongCredentials; }
    public void setRequireStrongCredentials(boolean requireStrongCredentials) {
        this.requireStrongCredentials = requireStrongCredentials;
    }
}

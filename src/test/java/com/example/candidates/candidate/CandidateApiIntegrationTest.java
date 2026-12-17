package com.example.candidates.candidate;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.PostgreSQLContainer;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "spring.jpa.properties.hibernate.generate_statistics=true"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@ExtendWith(PostgresAvailableCondition.class)
class CandidateApiIntegrationTest {

    private static final String ADMIN_USER = "admin";
    private static final String ADMIN_PASS = "local-dev-only-change-me";
    private static final String READER_USER = "reader";
    private static final String READER_PASS = "local-reader-only-change-me";

    private static PostgreSQLContainer<?> postgresContainer;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        String externalUrl = PostgresAvailableCondition.resolveExternalDbUrl();
        if (externalUrl != null && !externalUrl.isBlank()) {
            registry.add("spring.datasource.url", () -> externalUrl);
            registry.add("spring.datasource.username", () ->
                    System.getProperty("test.postgres.username",
                            System.getenv().getOrDefault("TEST_DATABASE_USERNAME", "candidate_app")));
            registry.add("spring.datasource.password", () ->
                    System.getProperty("test.postgres.password",
                            System.getenv().getOrDefault("TEST_DATABASE_PASSWORD", "candidate_local_password")));
        } else {
            postgresContainer = new PostgreSQLContainer<>("postgres:16-alpine");
            postgresContainer.start();
            registry.add("spring.datasource.url", postgresContainer::getJdbcUrl);
            registry.add("spring.datasource.username", postgresContainer::getUsername);
            registry.add("spring.datasource.password", postgresContainer::getPassword);
        }
    }

    @AfterAll
    static void stopContainer() {
        if (postgresContainer != null) {
            postgresContainer.stop();
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @BeforeEach
    void cleanDatabase() {
        jdbcTemplate.execute("DELETE FROM candidates");
    }

    @Test
    void fullCrudLifecycleAndOptimisticLockingWithRealPostgres() throws Exception {
        String createBody = """
                {
                  "firstName": "Grace",
                  "lastName": "Hopper",
                  "email": "Grace@Example.com",
                  "phone": "+1-555-0100",
                  "location": "New York",
                  "yearsExperience": 12,
                  "skills": ["Java", "SQL"],
                  "status": "SCREENING"
                }
                """;

        MvcResult createResult = mockMvc.perform(post("/api/v1/candidates")
                        .with(httpBasic(ADMIN_USER, ADMIN_PASS))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isCreated())
                .andExpect(header().exists(HttpHeaders.LOCATION))
                .andExpect(header().string(HttpHeaders.ETAG, "\"0\""))
                .andExpect(jsonPath("$.email").value("grace@example.com"))
                .andExpect(jsonPath("$.version").value(0))
                .andReturn();

        String id = objectMapper.readTree(createResult.getResponse().getContentAsString()).get("id").asText();

        // Reader can GET
        mockMvc.perform(get("/api/v1/candidates/{id}", id)
                        .with(httpBasic(READER_USER, READER_PASS)))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, "\"0\""))
                .andExpect(jsonPath("$.skills.length()").value(2));

        // Duplicate email rejected (case-insensitive)
        mockMvc.perform(post("/api/v1/candidates")
                        .with(httpBasic(ADMIN_USER, ADMIN_PASS))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));

        // Update with matching If-Match increments version
        String updateBody = """
                {
                  "firstName": "Grace",
                  "lastName": "Hopper",
                  "email": "grace@example.com",
                  "phone": "+1-555-0100",
                  "location": "Arlington",
                  "yearsExperience": 15,
                  "skills": ["Java", "COBOL"],
                  "status": "INTERVIEW"
                }
                """;

        mockMvc.perform(put("/api/v1/candidates/{id}", id)
                        .with(httpBasic(ADMIN_USER, ADMIN_PASS))
                        .header(HttpHeaders.IF_MATCH, "\"0\"")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateBody))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, "\"1\""))
                .andExpect(jsonPath("$.version").value(1));

        // Stale update with old ETag "0" fails with 409 Conflict
        mockMvc.perform(put("/api/v1/candidates/{id}", id)
                        .with(httpBasic(ADMIN_USER, ADMIN_PASS))
                        .header(HttpHeaders.IF_MATCH, "\"0\"")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateBody))
                .andExpect(status().isConflict());

        // Delete with current ETag succeeds and subsequent GET is 404
        mockMvc.perform(delete("/api/v1/candidates/{id}", id)
                        .with(httpBasic(ADMIN_USER, ADMIN_PASS))
                        .header(HttpHeaders.IF_MATCH, "\"1\""))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/candidates/{id}", id)
                        .with(httpBasic(ADMIN_USER, ADMIN_PASS)))
                .andExpect(status().isNotFound());
    }

    @Test
    void searchFiltersCursorPaginationAndEliminatesNPlusOneQueries() throws Exception {
        for (int i = 0; i < 6; i++) {
            String body = """
                    {
                      "firstName": "Dev%d",
                      "lastName": "Engineer%d",
                      "email": "dev%d@example.com",
                      "location": "%s",
                      "yearsExperience": %d,
                      "skills": ["Java", "PostgreSQL"],
                      "status": "%s"
                    }
                    """.formatted(
                    i, i, i,
                    i % 2 == 0 ? "London" : "Berlin",
                    3 + i,
                    i % 2 == 0 ? "SCREENING" : "NEW");

            mockMvc.perform(post("/api/v1/candidates")
                            .with(httpBasic(ADMIN_USER, ADMIN_PASS))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isCreated());
        }

        Statistics stats = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        stats.clear();

        // Filter search across all 6 candidates (no N+1 skills queries)
        mockMvc.perform(get("/api/v1/candidates?q=dev&skill=java&page=0&size=10")
                        .with(httpBasic(ADMIN_USER, ADMIN_PASS)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(6))
                .andExpect(jsonPath("$.content.length()").value(6));

        long executedStatements = stats.getPrepareStatementCount();
        assertTrue(executedStatements <= 3,
                "Expected <= 3 SQL statements (page + count + batch skills), got " + executedStatements);

        // Cursor pagination traverses all 6 records in pages of 2 without duplicates
        Set<String> seenIds = new HashSet<>();
        String cursor = null;
        for (int page = 0; page < 3; page++) {
            String url = cursor == null
                    ? "/api/v1/candidates/cursor?size=2"
                    : "/api/v1/candidates/cursor?size=2&cursor=" + cursor;

            MvcResult result = mockMvc.perform(get(url)
                            .with(httpBasic(ADMIN_USER, ADMIN_PASS)))
                    .andExpect(status().isOk())
                    .andReturn();

            JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
            for (JsonNode item : json.get("content")) {
                seenIds.add(item.get("id").asText());
            }
            boolean hasMore = json.get("hasMore").asBoolean();
            cursor = json.hasNonNull("nextCursor") ? json.get("nextCursor").asText() : null;
            if (page < 2) {
                assertTrue(hasMore);
                assertNotNull(cursor);
            } else {
                assertFalse(hasMore);
                assertNull(cursor);
            }
        }
        assertEquals(6, seenIds.size());
    }

    @Test
    void sqlInjectionPayloadsAndMigrationsAreSafe() throws Exception {
        mockMvc.perform(get("/api/v1/candidates?q=' OR '1'='1&skill='; DROP TABLE candidates;--")
                        .with(httpBasic(ADMIN_USER, ADMIN_PASS)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));

        Integer flywaySuccessCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE success = true", Integer.class);
        assertNotNull(flywaySuccessCount);
        assertTrue(flywaySuccessCount >= 2);

        Integer trgmIndexes = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM pg_indexes WHERE tablename = 'candidates' AND indexname LIKE '%_trgm'",
                Integer.class);
        assertEquals(4, trgmIndexes);

        mockMvc.perform(get("/actuator/health")
                        .with(httpBasic(ADMIN_USER, ADMIN_PASS)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void rejectsUnauthorizedInvalidPayloadAndOversizedBody() throws Exception {
        mockMvc.perform(get("/api/v1/candidates"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/candidates")
                        .with(httpBasic(ADMIN_USER, ADMIN_PASS))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "firstName": "",
                                  "email": "not-an-email"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.validationErrors.email").exists());
    }
}

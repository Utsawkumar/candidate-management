package com.example.candidates.controller;

import com.example.candidates.config.SecurityConfig;
import com.example.candidates.dto.CandidateResponse;
import com.example.candidates.dto.PagedResponse;
import com.example.candidates.entity.CandidateStatus;
import com.example.candidates.exception.ConflictException;
import com.example.candidates.exception.GlobalExceptionHandler;
import com.example.candidates.exception.ProblemDetailWriter;
import com.example.candidates.exception.ResourceNotFoundException;
import com.example.candidates.filter.CorrelationIdFilter;
import com.example.candidates.filter.RateLimitFilter;
import com.example.candidates.filter.RequestSizeLimitFilter;
import com.example.candidates.service.CandidateService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(CandidateController.class)
@ActiveProfiles("test")
@Import({
        SecurityConfig.class,
        ProblemDetailWriter.class,
        GlobalExceptionHandler.class,
        CorrelationIdFilter.class,
        RateLimitFilter.class,
        RequestSizeLimitFilter.class
})
class CandidateControllerSecurityWebMvcTest {

    private static final String ADMIN_USER = "admin";
    private static final String ADMIN_PASS = "local-dev-only-change-me";
    private static final String READER_USER = "reader";
    private static final String READER_PASS = "local-reader-only-change-me";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CandidateService candidateService;

    @Test
    void unauthenticatedApiRequestReturnsRfc9457UnauthorizedWithSecurityHeaders() throws Exception {
        mockMvc.perform(get("/api/v1/candidates"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().exists(CorrelationIdFilter.REQUEST_ID_HEADER))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.title").value("Unauthorized"))
                .andExpect(jsonPath("$.correlationId").isNotEmpty());
    }

    @Test
    void invalidCredentialsReturnUnauthorized() throws Exception {
        mockMvc.perform(get("/api/v1/candidates")
                        .with(httpBasic(ADMIN_USER, "wrong-password")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void readerRoleCanReadButCannotModify() throws Exception {
        when(candidateService.search(any(), any(), any(), any(), any(), any(), anyInt(), anyInt(), anyString(), anyString()))
                .thenReturn(new PagedResponse<>(List.of(), 0, 20, 0, 0, true, true, null));

        mockMvc.perform(get("/api/v1/candidates")
                        .with(httpBasic(READER_USER, READER_PASS)))
                .andExpect(status().isOk());

        String validBody = """
                {
                  "firstName": "Ada",
                  "lastName": "Lovelace",
                  "email": "ada@example.com",
                  "yearsExperience": 5,
                  "status": "NEW"
                }
                """;

        mockMvc.perform(post("/api/v1/candidates")
                        .with(httpBasic(READER_USER, READER_PASS))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validBody))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(403));

        mockMvc.perform(delete("/api/v1/candidates/{id}", UUID.randomUUID())
                        .with(httpBasic(READER_USER, READER_PASS)))
                .andExpect(status().isForbidden());
    }

    @Test
    void sanitizesMalformedCorrelationIdHeaderAgainstLogInjection() throws Exception {
        when(candidateService.search(any(), any(), any(), any(), any(), any(), anyInt(), anyInt(), anyString(), anyString()))
                .thenReturn(new PagedResponse<>(List.of(), 0, 20, 0, 0, true, true, null));

        String malicious = "bad\r\nid\ninjection";
        mockMvc.perform(get("/api/v1/candidates")
                        .header(CorrelationIdFilter.REQUEST_ID_HEADER, malicious)
                        .with(httpBasic(ADMIN_USER, ADMIN_PASS)))
                .andExpect(status().isOk())
                .andExpect(header().string(CorrelationIdFilter.REQUEST_ID_HEADER, not(malicious)));
    }

    @Test
    void invalidUuidAndInvalidEnumReturn400Not500() throws Exception {
        mockMvc.perform(get("/api/v1/candidates/not-a-uuid")
                        .with(httpBasic(ADMIN_USER, ADMIN_PASS)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.validationErrors.id").exists());

        mockMvc.perform(get("/api/v1/candidates?status=INVALID_STATUS")
                        .with(httpBasic(ADMIN_USER, ADMIN_PASS)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.validationErrors.status").exists());
    }

    @Test
    void constraintViolationsExposeParameterValidationErrors() throws Exception {
        mockMvc.perform(get("/api/v1/candidates?page=-1&size=500")
                        .with(httpBasic(ADMIN_USER, ADMIN_PASS)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.validationErrors").isMap());

        String longQuery = "a".repeat(121);
        mockMvc.perform(get("/api/v1/candidates?q=" + longQuery)
                        .with(httpBasic(ADMIN_USER, ADMIN_PASS)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.validationErrors.q").exists());
    }

    @Test
    void sqlInjectionQueryStringsArePassedSafelyAsParameters() throws Exception {
        when(candidateService.search(any(), any(), any(), any(), any(), any(), anyInt(), anyInt(), anyString(), anyString()))
                .thenReturn(new PagedResponse<>(List.of(), 0, 20, 0, 0, true, true, null));

        mockMvc.perform(get("/api/v1/candidates")
                        .param("q", "' OR '1'='1")
                        .param("skill", "'; DROP TABLE candidates;--")
                        .with(httpBasic(ADMIN_USER, ADMIN_PASS)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void oversizedBodyIsRejectedWith413() throws Exception {
        String hugePayload = "{\"firstName\":\"" + "a".repeat(70_000) + "\"}";
        mockMvc.perform(post("/api/v1/candidates")
                        .with(httpBasic(ADMIN_USER, ADMIN_PASS))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(hugePayload))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(413));
    }

    @Test
    void returnsEtagOnGetAndForwardsIfMatchOnUpdate() throws Exception {
        UUID id = UUID.randomUUID();
        CandidateResponse response = new CandidateResponse(
                id, 3L, "Grace", "Hopper", "grace@example.com", null, "NYC",
                12, List.of("java"), CandidateStatus.SCREENING, Instant.now(), Instant.now());

        when(candidateService.get(id)).thenReturn(response);
        when(candidateService.update(eq(id), any(), eq(3L))).thenReturn(
                new CandidateResponse(id, 4L, "Grace", "Hopper", "grace@example.com", null, "NYC",
                        13, List.of("java"), CandidateStatus.INTERVIEW, Instant.now(), Instant.now()));

        mockMvc.perform(get("/api/v1/candidates/{id}", id)
                        .with(httpBasic(ADMIN_USER, ADMIN_PASS)))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, "\"3\""))
                .andExpect(jsonPath("$.version").value(3));

        mockMvc.perform(put("/api/v1/candidates/{id}", id)
                        .with(httpBasic(ADMIN_USER, ADMIN_PASS))
                        .header(HttpHeaders.IF_MATCH, "\"3\"")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "firstName": "Grace",
                                  "lastName": "Hopper",
                                  "email": "grace@example.com",
                                  "yearsExperience": 13,
                                  "status": "INTERVIEW"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, "\"4\""));
    }

    @Test
    void mapsNotFoundConflictAndUnexpectedErrorsSafely() throws Exception {
        UUID id = UUID.randomUUID();
        when(candidateService.get(id)).thenThrow(new ResourceNotFoundException("Candidate not found: " + id));
        mockMvc.perform(get("/api/v1/candidates/{id}", id)
                        .with(httpBasic(ADMIN_USER, ADMIN_PASS)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));

        doThrow(new ConflictException("Version mismatch")).when(candidateService).delete(id, 1L);
        mockMvc.perform(delete("/api/v1/candidates/{id}", id)
                        .header(HttpHeaders.IF_MATCH, "\"1\"")
                        .with(httpBasic(ADMIN_USER, ADMIN_PASS)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));

        UUID boomId = UUID.randomUUID();
        when(candidateService.get(boomId)).thenThrow(new RuntimeException("jdbc:postgresql://secret-internal-host"));
        mockMvc.perform(get("/api/v1/candidates/{id}", boomId)
                        .with(httpBasic(ADMIN_USER, ADMIN_PASS)))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.detail").value("An unexpected error occurred."));
    }
}

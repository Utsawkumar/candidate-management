package com.example.candidates.filter;

import com.example.candidates.config.AppRateLimitProperties;
import com.example.candidates.config.AppSecurityProperties;
import com.example.candidates.exception.PayloadTooLargeException;
import com.example.candidates.exception.ProblemDetailWriter;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class SecurityAndFilterUnitTest {

    private final ProblemDetailWriter problemDetailWriter = new ProblemDetailWriter(
            new ObjectMapper().registerModule(new JavaTimeModule()));

    @Test
    void appSecurityPropertiesRejectsWeakPasswordsInStrictMode() {
        AppSecurityProperties props = new AppSecurityProperties();
        props.setUsername("admin");
        props.setPassword("admin");
        props.setRequireStrongCredentials(true);

        assertThrows(IllegalStateException.class, props::validate);

        props.setPassword("local-dev-only-change-me");
        assertThrows(IllegalStateException.class, props::validate);

        props.setPassword("S3cur3!Pr0dP@ssw0rd#2026");
        assertDoesNotThrow(props::validate);
    }

    @Test
    void rateLimitFilterEnforcesBurstAndReturns429() throws Exception {
        AppRateLimitProperties props = new AppRateLimitProperties();
        props.setEnabled(true);
        props.setBurstCapacity(2);
        props.setRequestsPerMinute(60);
        props.setMaxTrackedClients(5);

        RateLimitFilter filter = new RateLimitFilter(props, problemDetailWriter);

        for (int i = 0; i < 2; i++) {
            MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/v1/candidates");
            req.setRemoteAddr("10.0.0.1");
            MockHttpServletResponse res = new MockHttpServletResponse();
            filter.doFilter(req, res, new MockFilterChain());
            assertEquals(200, res.getStatus());
        }

        MockHttpServletRequest blockedReq = new MockHttpServletRequest("GET", "/api/v1/candidates");
        blockedReq.setRemoteAddr("10.0.0.1");
        MockHttpServletResponse blockedRes = new MockHttpServletResponse();
        filter.doFilter(blockedReq, blockedRes, new MockFilterChain());

        assertEquals(429, blockedRes.getStatus());
        assertNotNull(blockedRes.getHeader("Retry-After"));
        assertTrue(blockedRes.getContentAsString().contains("Rate limit exceeded"));
    }

    @Test
    void requestSizeLimitFilterRejectsLargeContentLengthAndChunkedStream() throws Exception {
        RequestSizeLimitFilter filter = new RequestSizeLimitFilter(64, problemDetailWriter);

        MockHttpServletRequest largeReq = new MockHttpServletRequest("POST", "/api/v1/candidates");
        largeReq.setContent(new byte[128]);
        MockHttpServletResponse largeRes = new MockHttpServletResponse();
        filter.doFilter(largeReq, largeRes, new MockFilterChain());
        assertEquals(413, largeRes.getStatus());

        MockHttpServletRequest chunkedReq = new MockHttpServletRequest("POST", "/api/v1/candidates") {
            @Override
            public long getContentLengthLong() {
                return -1L;
            }
        };
        chunkedReq.setContent("x".repeat(100).getBytes(StandardCharsets.UTF_8));
        MockHttpServletResponse chunkedRes = new MockHttpServletResponse();

        assertThrows(PayloadTooLargeException.class, () ->
                filter.doFilter(chunkedReq, chunkedRes, (req, res) -> req.getInputStream().readAllBytes()));
    }
}

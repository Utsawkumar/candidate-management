package com.example.candidates.util;

import com.example.candidates.entity.Candidate;
import com.example.candidates.entity.CandidateStatus;
import com.example.candidates.exception.BadRequestException;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class CandidateCursorTest {

    @Test
    void encodesAndDecodesRoundTrip() throws Exception {
        Candidate candidate = new Candidate("Ada", "Lovelace", "ada@example.com", null,
                "London", 5, null, CandidateStatus.NEW);
        Instant createdAt = Instant.parse("2026-01-15T10:20:30.123456789Z");
        var field = Candidate.class.getDeclaredField("createdAt");
        field.setAccessible(true);
        field.set(candidate, createdAt);

        String encoded = CandidateCursor.encode(candidate);
        CandidateCursor decoded = CandidateCursor.decode(encoded);

        assertEquals(createdAt, decoded.createdAt());
        assertEquals(candidate.getId(), decoded.id());
    }

    @Test
    void rejectsMalformedCursors() {
        assertThrows(BadRequestException.class, () -> CandidateCursor.decode(null));
        assertThrows(BadRequestException.class, () -> CandidateCursor.decode(" "));
        assertThrows(BadRequestException.class, () -> CandidateCursor.decode("not-valid-base64!!!"));
        assertThrows(BadRequestException.class, () -> CandidateCursor.decode("YWJj"));
    }
}

package com.example.candidates.util;

import com.example.candidates.entity.Candidate;
import com.example.candidates.exception.BadRequestException;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

/**
 * URL-safe keyset cursor encoding (createdAt, id) for deterministic O(1) deep pagination.
 */
public record CandidateCursor(Instant createdAt, UUID id) {

    public static String encode(Candidate candidate) {
        if (candidate.getCreatedAt() == null || candidate.getId() == null) {
            return null;
        }
        String raw = candidate.getCreatedAt().getEpochSecond()
                + ":" + candidate.getCreatedAt().getNano()
                + ":" + candidate.getId();
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    public static CandidateCursor decode(String token) {
        if (token == null || token.isBlank() || token.length() > 128) {
            throw new BadRequestException("Invalid pagination cursor.");
        }
        try {
            String decoded = new String(Base64.getUrlDecoder().decode(token), StandardCharsets.UTF_8);
            String[] parts = decoded.split(":", 3);
            if (parts.length != 3) {
                throw new BadRequestException("Invalid pagination cursor.");
            }
            long seconds = Long.parseLong(parts[0]);
            int nanos = Integer.parseInt(parts[1]);
            UUID id = UUID.fromString(parts[2]);
            return new CandidateCursor(Instant.ofEpochSecond(seconds, nanos), id);
        } catch (IllegalArgumentException exception) {
            throw new BadRequestException("Invalid pagination cursor.");
        }
    }
}

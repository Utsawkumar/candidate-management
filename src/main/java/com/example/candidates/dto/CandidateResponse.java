package com.example.candidates.dto;

import com.example.candidates.entity.CandidateStatus;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record CandidateResponse(
        UUID id,
        long version,
        String firstName,
        String lastName,
        String email,
        String phone,
        String location,
        int yearsExperience,
        List<String> skills,
        CandidateStatus status,
        Instant createdAt,
        Instant updatedAt
) {
}

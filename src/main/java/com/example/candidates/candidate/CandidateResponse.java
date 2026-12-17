package com.example.candidates.candidate;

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
    public static CandidateResponse from(Candidate candidate) {
        return new CandidateResponse(
                candidate.getId(),
                candidate.getVersion(),
                candidate.getFirstName(),
                candidate.getLastName(),
                candidate.getEmail(),
                candidate.getPhone(),
                candidate.getLocation(),
                candidate.getYearsExperience(),
                candidate.getSkills(),
                candidate.getStatus(),
                candidate.getCreatedAt(),
                candidate.getUpdatedAt()
        );
    }
}

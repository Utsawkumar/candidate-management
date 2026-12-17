package com.example.candidates.mapper;

import com.example.candidates.dto.CandidateRequest;
import com.example.candidates.dto.CandidateResponse;
import com.example.candidates.entity.Candidate;

/**
 * Pure explicit mapper between Candidate entities and API DTOs.
 */
public final class CandidateMapper {

    private CandidateMapper() {
    }

    public static Candidate toEntity(CandidateRequest request) {
        return new Candidate(
                request.firstName(),
                request.lastName(),
                request.email(),
                request.phone(),
                request.location(),
                request.yearsExperience(),
                request.skills(),
                request.status()
        );
    }

    public static void updateEntity(Candidate candidate, CandidateRequest request) {
        candidate.update(
                request.firstName(),
                request.lastName(),
                request.email(),
                request.phone(),
                request.location(),
                request.yearsExperience(),
                request.skills(),
                request.status()
        );
    }

    public static CandidateResponse toResponse(Candidate candidate) {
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

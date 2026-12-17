package com.example.candidates.dto;

import com.example.candidates.entity.CandidateStatus;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

public record CandidateRequest(
        @NotBlank @Size(max = 80) String firstName,
        @NotBlank @Size(max = 80) String lastName,
        @NotBlank @Email @Size(max = 254) String email,
        @Size(max = 30)
        @Pattern(regexp = "^(\\s*|[+0-9().\\-\\s]{5,30})$", message = "must be a valid phone number")
        String phone,
        @Size(max = 120) String location,
        @NotNull @Min(0) @Max(60) Integer yearsExperience,
        @Size(max = 30) List<@NotBlank @Size(max = 60) String> skills,
        @NotNull CandidateStatus status,
        Long version
) {
    public CandidateRequest(String firstName, String lastName, String email, String phone,
                            String location, int yearsExperience, List<String> skills,
                            CandidateStatus status) {
        this(firstName, lastName, email, phone, location, Integer.valueOf(yearsExperience),
                skills, status, null);
    }
}

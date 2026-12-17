package com.example.candidates.candidate;

import com.example.candidates.common.BadRequestException;

import java.util.Locale;

/**
 * Allowlisted candidate sort fields to prevent arbitrary property traversal.
 */
public enum CandidateSortField {
    CREATED_AT("createdAt"),
    YEARS_EXPERIENCE("yearsExperience"),
    LAST_NAME("lastName");

    private final String property;

    CandidateSortField(String property) {
        this.property = property;
    }

    public String property() {
        return property;
    }

    public static CandidateSortField fromParam(String value) {
        if (value == null || value.isBlank()) {
            return CREATED_AT;
        }
        return switch (value.trim().toLowerCase(Locale.ROOT)) {
            case "createdat", "created_at" -> CREATED_AT;
            case "yearsexperience", "years_experience" -> YEARS_EXPERIENCE;
            case "lastname", "last_name" -> LAST_NAME;
            default -> throw new BadRequestException(
                    "Unsupported sortBy field. Allowed values: createdAt, yearsExperience, lastName.");
        };
    }
}

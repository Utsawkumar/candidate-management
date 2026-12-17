package com.example.candidates.dto;

import com.example.candidates.entity.CandidateStatus;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class CandidateRequestValidationTest {

    private static Validator validator;

    @BeforeAll
    static void initValidator() {
        validator = Validation.buildDefaultValidatorFactory().getValidator();
    }

    @Test
    void validRequestHasNoViolations() {
        var request = new CandidateRequest(
                "Grace", "Hopper", "grace@example.com", "+1-555-0100",
                "New York", 12, List.of("Java", "SQL"), CandidateStatus.SCREENING);

        assertTrue(validator.validate(request).isEmpty());
    }

    @Test
    void rejectsNullExperienceInvalidPhoneAndOversizedSkills() {
        var request = new CandidateRequest(
                " ", "Hopper", "not-an-email", "abc<script>",
                "New York", null, Collections.nCopies(31, "Java"), null, null);

        Set<ConstraintViolation<CandidateRequest>> violations = validator.validate(request);
        assertFalse(violations.isEmpty());
        var fields = violations.stream().map(v -> v.getPropertyPath().toString()).toList();
        assertTrue(fields.contains("firstName"));
        assertTrue(fields.contains("email"));
        assertTrue(fields.contains("phone"));
        assertTrue(fields.contains("yearsExperience"));
        assertTrue(fields.contains("skills"));
        assertTrue(fields.contains("status"));
    }
}

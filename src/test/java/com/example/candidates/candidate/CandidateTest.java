package com.example.candidates.candidate;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CandidateTest {

    @Test
    void constructorAndUpdateNormalizeFieldsAndSkills() {
        Candidate candidate = new Candidate(
                "  Grace ", " Hopper  ", "  Grace.Hopper@EXAMPLE.com ",
                "   ", "  New York ", 12,
                Arrays.asList(" Java ", null, "  ", "java", "SQL", "sql "),
                CandidateStatus.SCREENING
        );

        assertNotNull(candidate.getId());
        assertEquals("Grace", candidate.getFirstName());
        assertEquals("Hopper", candidate.getLastName());
        assertEquals("grace.hopper@example.com", candidate.getEmail());
        assertNull(candidate.getPhone());
        assertEquals("New York", candidate.getLocation());
        assertEquals(12, candidate.getYearsExperience());
        assertEquals(List.of("java", "sql"), candidate.getSkills());
        assertEquals(CandidateStatus.SCREENING, candidate.getStatus());

        assertThrows(UnsupportedOperationException.class, () -> candidate.getSkills().add("go"));
    }

    @Test
    void updateReplacesSkillsAndClearsBlankOptionalFields() {
        Candidate candidate = new Candidate(
                "Ada", "Lovelace", "ada@example.com", "+1-555-0100",
                "London", 5, List.of("Java", "SQL"), CandidateStatus.NEW
        );

        candidate.update("Ada", "Byron", "ada@example.com", "", null, 6, null, CandidateStatus.INTERVIEW);

        assertNull(candidate.getPhone());
        assertNull(candidate.getLocation());
        assertTrue(candidate.getSkills().isEmpty());
        assertEquals(CandidateStatus.INTERVIEW, candidate.getStatus());
    }
}

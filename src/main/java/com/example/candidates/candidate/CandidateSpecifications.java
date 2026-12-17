package com.example.candidates.candidate;

import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import org.springframework.data.jpa.domain.Specification;

import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

public final class CandidateSpecifications {

    private CandidateSpecifications() {
    }

    public static Specification<Candidate> matches(String query, String location,
                                                    Integer minExperience, Integer maxExperience,
                                                    CandidateStatus status, String skill) {
        return (root, criteriaQuery, cb) -> {
            var predicates = cb.conjunction();

            if (query != null && !query.isBlank()) {
                String pattern = "%" + escapeLike(query.trim().toLowerCase(Locale.ROOT)) + "%";
                predicates = cb.and(predicates, cb.or(
                        cb.like(cb.lower(root.get("firstName")), pattern, '\\'),
                        cb.like(cb.lower(root.get("lastName")), pattern, '\\'),
                        cb.like(cb.lower(root.get("email")), pattern, '\\')
                ));
            }

            if (location != null && !location.isBlank()) {
                predicates = cb.and(predicates, cb.like(
                        cb.lower(root.get("location")),
                        "%" + escapeLike(location.trim().toLowerCase(Locale.ROOT)) + "%", '\\'));
            }

            if (minExperience != null) {
                predicates = cb.and(predicates,
                        cb.greaterThanOrEqualTo(root.get("yearsExperience"), minExperience));
            }

            if (maxExperience != null) {
                predicates = cb.and(predicates,
                        cb.lessThanOrEqualTo(root.get("yearsExperience"), maxExperience));
            }

            if (status != null) {
                predicates = cb.and(predicates, cb.equal(root.get("status"), status));
            }

            if (skill != null && !skill.isBlank()) {
                // Use EXISTS instead of JOIN + DISTINCT to avoid row multiplication in counts and sorting.
                var subquery = criteriaQuery.subquery(UUID.class);
                var subRoot = subquery.from(Candidate.class);
                Join<Candidate, String> subSkills = subRoot.join("skills", JoinType.INNER);
                subquery.select(subRoot.get("id"))
                        .where(
                                cb.equal(subRoot.get("id"), root.get("id")),
                                cb.equal(subSkills, skill.trim().toLowerCase(Locale.ROOT))
                        );
                predicates = cb.and(predicates, cb.exists(subquery));
            }

            return predicates;
        };
    }

    public static Specification<Candidate> cursorBefore(Instant createdAt, UUID id) {
        return (root, criteriaQuery, cb) -> cb.or(
                cb.lessThan(root.get("createdAt"), createdAt),
                cb.and(
                        cb.equal(root.get("createdAt"), createdAt),
                        cb.lessThan(root.get("id"), id)
                )
        );
    }

    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
    }
}

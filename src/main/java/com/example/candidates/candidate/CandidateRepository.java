package com.example.candidates.candidate;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.UUID;

public interface CandidateRepository extends JpaRepository<Candidate, UUID>,
        JpaSpecificationExecutor<Candidate> {

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM Candidate c WHERE c.id = :id")
    int deleteCandidateById(@Param("id") UUID id);
}

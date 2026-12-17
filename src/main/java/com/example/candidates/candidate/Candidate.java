package com.example.candidates.candidate;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import org.hibernate.annotations.BatchSize;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "candidates",
        uniqueConstraints = @UniqueConstraint(name = "uk_candidates_email", columnNames = "email"))
public class Candidate {

    @Id
    private UUID id;

    @Version
    private long version;

    @Column(nullable = false, length = 80)
    private String firstName;

    @Column(nullable = false, length = 80)
    private String lastName;

    @Column(nullable = false, length = 254)
    private String email;

    @Column(length = 30)
    private String phone;

    @Column(length = 120)
    private String location;

    @Column(nullable = false)
    private int yearsExperience;

    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(name = "candidate_skills", joinColumns = @JoinColumn(name = "candidate_id"))
    @Column(name = "skill", nullable = false, length = 60)
    @BatchSize(size = 100)
    private List<String> skills = new ArrayList<>();

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private CandidateStatus status;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(nullable = false)
    private Instant updatedAt;

    protected Candidate() {
    }

    public Candidate(String firstName, String lastName, String email, String phone,
                     String location, int yearsExperience, List<String> skills,
                     CandidateStatus status) {
        this.id = UUID.randomUUID();
        update(firstName, lastName, email, phone, location, yearsExperience, skills, status);
    }

    public void update(String firstName, String lastName, String email, String phone,
                       String location, int yearsExperience, List<String> skills,
                       CandidateStatus status) {
        this.firstName = firstName.trim();
        this.lastName = lastName.trim();
        this.email = email.trim().toLowerCase(Locale.ROOT);
        this.phone = phone == null || phone.isBlank() ? null : phone.trim();
        this.location = location == null || location.isBlank() ? null : location.trim();
        this.yearsExperience = yearsExperience;
        this.skills.clear();
        if (skills != null) {
            skills.stream()
                    .filter(skill -> skill != null && !skill.isBlank())
                    .map(String::trim)
                    .map(skill -> skill.toLowerCase(Locale.ROOT))
                    .distinct()
                    .forEach(this.skills::add);
        }
        this.status = status;
    }

    public UUID getId() { return id; }
    public long getVersion() { return version; }
    public String getFirstName() { return firstName; }
    public String getLastName() { return lastName; }
    public String getEmail() { return email; }
    public String getPhone() { return phone; }
    public String getLocation() { return location; }
    public int getYearsExperience() { return yearsExperience; }
    public List<String> getSkills() { return List.copyOf(skills); }
    public CandidateStatus getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof Candidate that)) {
            return false;
        }
        return id != null && Objects.equals(id, that.id);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(id);
    }
}

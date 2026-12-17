CREATE EXTENSION IF NOT EXISTS pg_trgm;

-- Deterministic newest-first ordering and keyset pagination support.
CREATE INDEX idx_candidates_created_at_id ON candidates (created_at DESC, id DESC);
CREATE INDEX idx_candidates_status_created_at_id ON candidates (status, created_at DESC, id DESC);
CREATE INDEX idx_candidates_years_experience ON candidates (years_experience);
DROP INDEX IF EXISTS idx_candidates_created_at;

-- GIN trigram indexes accelerate case-insensitive substring (LIKE '%term%') searches.
CREATE INDEX idx_candidates_first_name_trgm ON candidates USING GIN (LOWER(first_name) gin_trgm_ops);
CREATE INDEX idx_candidates_last_name_trgm ON candidates USING GIN (LOWER(last_name) gin_trgm_ops);
CREATE INDEX idx_candidates_email_trgm ON candidates USING GIN (LOWER(email) gin_trgm_ops);
CREATE INDEX idx_candidates_location_trgm ON candidates USING GIN (LOWER(location) gin_trgm_ops);

-- Case-insensitive email uniqueness safety net at database level.
CREATE UNIQUE INDEX uk_candidates_email_lower ON candidates (LOWER(email));

-- Database-level domain and normalization integrity constraints.
ALTER TABLE candidates
    ADD CONSTRAINT chk_candidates_status
        CHECK (status IN ('NEW', 'SCREENING', 'INTERVIEW', 'HIRED', 'REJECTED')),
    ADD CONSTRAINT chk_candidates_first_name_nonblank
        CHECK (BTRIM(first_name) <> ''),
    ADD CONSTRAINT chk_candidates_last_name_nonblank
        CHECK (BTRIM(last_name) <> ''),
    ADD CONSTRAINT chk_candidates_email_normalized
        CHECK (email = LOWER(BTRIM(email)) AND BTRIM(email) <> '');

ALTER TABLE candidate_skills
    ADD CONSTRAINT chk_candidate_skills_normalized
        CHECK (skill = LOWER(BTRIM(skill)) AND BTRIM(skill) <> '');

CREATE TABLE candidates (
    id UUID PRIMARY KEY,
    version BIGINT NOT NULL DEFAULT 0,
    first_name VARCHAR(80) NOT NULL,
    last_name VARCHAR(80) NOT NULL,
    email VARCHAR(254) NOT NULL,
    phone VARCHAR(30),
    location VARCHAR(120),
    years_experience INTEGER NOT NULL CHECK (years_experience BETWEEN 0 AND 60),
    status VARCHAR(20) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uk_candidates_email UNIQUE (email)
);

CREATE TABLE candidate_skills (
    candidate_id UUID NOT NULL REFERENCES candidates(id) ON DELETE CASCADE,
    skill VARCHAR(60) NOT NULL,
    CONSTRAINT pk_candidate_skills PRIMARY KEY (candidate_id, skill)
);

CREATE INDEX idx_candidates_created_at ON candidates (created_at DESC);
CREATE INDEX idx_candidates_location ON candidates (LOWER(location));
CREATE INDEX idx_candidates_status ON candidates (status);
CREATE INDEX idx_candidate_skills_skill ON candidate_skills (skill);

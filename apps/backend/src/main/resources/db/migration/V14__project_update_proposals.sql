CREATE TABLE project_update_proposals (
    proposal_id       VARCHAR(16) PRIMARY KEY,
    project_id        VARCHAR(8) NOT NULL REFERENCES projects(project_id) ON DELETE CASCADE,
    author_id         INT NOT NULL REFERENCES users(user_id) ON DELETE CASCADE,
    patch_data        JSONB NOT NULL,
    status            VARCHAR(32) NOT NULL DEFAULT 'Pending',
    moderator_id      INT REFERENCES users(user_id) ON DELETE SET NULL,
    moderator_comment VARCHAR(1023),
    created_at        TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    reviewed_at       TIMESTAMP WITH TIME ZONE,
    CONSTRAINT chk_proposal_status CHECK (status IN ('Pending', 'Approved', 'Rejected'))
);

CREATE UNIQUE INDEX uq_project_pending_proposal 
ON project_update_proposals (project_id) 
WHERE status = 'Pending';

CREATE INDEX idx_project_update_proposals_status_created 
ON project_update_proposals (status, created_at DESC);

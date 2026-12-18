CREATE TABLE collaborations (
    org_id VARCHAR(64) NOT NULL REFERENCES organizations(id),
    id VARCHAR(36) NOT NULL,
    created BIGINT NOT NULL,
    payload TEXT NOT NULL,
    PRIMARY KEY(org_id,id)
);
CREATE INDEX collaboration_history ON collaborations(org_id,created);

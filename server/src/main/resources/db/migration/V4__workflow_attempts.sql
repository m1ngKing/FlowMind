CREATE TABLE workflow_attempts (
    org_id VARCHAR(64) NOT NULL,
    user_id VARCHAR(64) NOT NULL,
    id VARCHAR(64) NOT NULL,
    parent_id VARCHAR(64),
    started BIGINT NOT NULL,
    elapsed BIGINT NOT NULL,
    state VARCHAR(16) NOT NULL CHECK (state IN ('RUNNING','FAILED','STOPPED','SUCCEEDED')),
    snapshot TEXT NOT NULL,
    progress TEXT NOT NULL,
    PRIMARY KEY (org_id,user_id,id),
    UNIQUE (org_id,user_id,parent_id),
    FOREIGN KEY (org_id,user_id) REFERENCES accounts(org_id,id),
    FOREIGN KEY (org_id,user_id,parent_id) REFERENCES runs(org_id,user_id,id)
);
CREATE INDEX workflow_state ON workflow_attempts(state);

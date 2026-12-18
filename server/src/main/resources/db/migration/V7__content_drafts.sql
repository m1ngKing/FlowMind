CREATE TABLE content_drafts (
    org_id VARCHAR(64) NOT NULL,
    user_id VARCHAR(64) NOT NULL,
    id VARCHAR(64) NOT NULL,
    product VARCHAR(60) NOT NULL,
    brief TEXT NOT NULL,
    drafts TEXT NOT NULL,
    generation_mode VARCHAR(12) NOT NULL,
    revision INTEGER NOT NULL,
    updated BIGINT NOT NULL,
    PRIMARY KEY(org_id,user_id,id),
    FOREIGN KEY(org_id,user_id,id) REFERENCES runs(org_id,user_id,id)
);
CREATE INDEX content_drafts_recent ON content_drafts(org_id,user_id,updated);

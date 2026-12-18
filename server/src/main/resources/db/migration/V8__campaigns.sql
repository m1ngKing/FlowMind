CREATE TABLE campaigns (
 id VARCHAR(36) PRIMARY KEY,
 org_id VARCHAR(64) NOT NULL,
 creator VARCHAR(64) NOT NULL,
 reviewer VARCHAR(64),
 title VARCHAR(100) NOT NULL,
 body TEXT NOT NULL,
 channel VARCHAR(32) NOT NULL,
 segment VARCHAR(32) NOT NULL,
 audience INTEGER NOT NULL,
 created BIGINT NOT NULL,
 scheduled BIGINT NOT NULL,
 next_attempt BIGINT NOT NULL,
 state VARCHAR(16) NOT NULL,
 reached INTEGER NOT NULL DEFAULT 0,
 clicks INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX campaigns_team ON campaigns(org_id,created);
CREATE INDEX campaigns_schedule ON campaigns(state,next_attempt);

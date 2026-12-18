CREATE TABLE weekly_schedules (
    org_id VARCHAR(64) PRIMARY KEY REFERENCES organizations(id),
    due_at BIGINT NOT NULL
);
CREATE INDEX weekly_due ON weekly_schedules(due_at);

CREATE TABLE weekly_reports (
    org_id VARCHAR(64) NOT NULL REFERENCES organizations(id),
    id VARCHAR(36) NOT NULL,
    generated BIGINT NOT NULL,
    payload TEXT NOT NULL,
    PRIMARY KEY(org_id,id)
);
CREATE INDEX weekly_history ON weekly_reports(org_id,generated);

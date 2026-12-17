CREATE TABLE ticket_notifications (
    event_id VARCHAR(64) PRIMARY KEY,
    org_id VARCHAR(64) NOT NULL,
    user_id VARCHAR(64) NOT NULL,
    ticket_no VARCHAR(32) UNIQUE NOT NULL REFERENCES service_tickets(ticket_no),
    created BIGINT NOT NULL,
    next_attempt BIGINT NOT NULL,
    attempts INTEGER NOT NULL DEFAULT 0,
    delivered BIGINT,
    seen BOOLEAN NOT NULL DEFAULT FALSE,
    FOREIGN KEY (org_id,user_id) REFERENCES accounts(org_id,id)
);
CREATE INDEX notification_retry ON ticket_notifications(delivered,next_attempt);
CREATE INDEX notification_inbox ON ticket_notifications(org_id,user_id,seen,delivered);

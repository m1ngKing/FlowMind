CREATE TABLE mail_receipts (
    message_key VARCHAR(64) PRIMARY KEY,
    state VARCHAR(16) NOT NULL,
    claimed_at BIGINT NOT NULL
);

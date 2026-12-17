-- Preserve previously private applications. Only an explicit share enters the queue.
ALTER TABLE service_tickets RENAME TO service_tickets_v3;

CREATE TABLE service_tickets (
    org_id VARCHAR(64) NOT NULL,
    user_id VARCHAR(64) NOT NULL,
    ticket_no VARCHAR(32) PRIMARY KEY,
    run_id VARCHAR(64) NOT NULL,
    thread_id VARCHAR(64) NOT NULL,
    scope_key VARCHAR(80) NOT NULL,
    order_no VARCHAR(32),
    reason TEXT NOT NULL,
    basis TEXT NOT NULL,
    created BIGINT NOT NULL,
    updated BIGINT NOT NULL,
    state VARCHAR(16) NOT NULL,
    handler_id VARCHAR(64),
    reply TEXT,
    UNIQUE(org_id,user_id,scope_key),
    UNIQUE(org_id,user_id,run_id),
    FOREIGN KEY(org_id,user_id,run_id) REFERENCES runs(org_id,user_id,id),
    FOREIGN KEY(org_id,user_id,order_no) REFERENCES service_orders(org_id,user_id,order_no),
    FOREIGN KEY(org_id,handler_id) REFERENCES accounts(org_id,id),
    CHECK ((state IN ('LOCAL','WAITING') AND handler_id IS NULL AND reply IS NULL)
        OR (state='ACTIVE' AND handler_id IS NOT NULL AND reply IS NULL)
        OR (state='RESOLVED' AND handler_id IS NOT NULL AND reply IS NOT NULL))
);
INSERT INTO service_tickets(org_id,user_id,ticket_no,run_id,thread_id,scope_key,order_no,reason,basis,created,updated,state)
SELECT t.org_id,t.user_id,t.ticket_no,t.run_id,r.thread_id,t.order_no,t.order_no,t.reason,'',t.created,t.created,'LOCAL'
FROM service_tickets_v3 t JOIN runs r ON r.org_id=t.org_id AND r.user_id=t.user_id AND r.id=t.run_id;
CREATE INDEX service_queue ON service_tickets(org_id,state,updated);

CREATE TABLE service_orders (
    org_id VARCHAR(64) NOT NULL,
    user_id VARCHAR(64) NOT NULL,
    order_no VARCHAR(32) NOT NULL,
    product VARCHAR(120) NOT NULL,
    total NUMERIC(12,2) NOT NULL,
    state VARCHAR(32) NOT NULL,
    tracking VARCHAR(64) NOT NULL,
    progress VARCHAR(240) NOT NULL,
    PRIMARY KEY (org_id,user_id,order_no),
    UNIQUE (order_no),
    FOREIGN KEY (org_id,user_id) REFERENCES accounts(org_id,id)
);

CREATE TABLE service_tickets (
    org_id VARCHAR(64) NOT NULL,
    user_id VARCHAR(64) NOT NULL,
    order_no VARCHAR(32) NOT NULL,
    run_id VARCHAR(64) NOT NULL,
    ticket_no VARCHAR(32) NOT NULL UNIQUE,
    reason VARCHAR(500) NOT NULL,
    created BIGINT NOT NULL,
    PRIMARY KEY (org_id,user_id,order_no),
    UNIQUE(org_id,user_id,run_id),
    FOREIGN KEY (org_id,user_id,order_no) REFERENCES service_orders(org_id,user_id,order_no),
    FOREIGN KEY (org_id,user_id,run_id) REFERENCES runs(org_id,user_id,id)
);

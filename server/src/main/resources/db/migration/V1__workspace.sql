CREATE TABLE organizations (
  id VARCHAR(64) PRIMARY KEY, title VARCHAR(80) NOT NULL
);
CREATE TABLE accounts (
  id VARCHAR(64) PRIMARY KEY,
  org_id VARCHAR(64) NOT NULL REFERENCES organizations(id),
  email VARCHAR(254) UNIQUE, password_hash VARCHAR(160),
  display_name VARCHAR(32) NOT NULL, read_until BIGINT DEFAULT 0 NOT NULL,
  member_role VARCHAR(16) NOT NULL CHECK (member_role IN ('OWNER','ADMIN','EDITOR','VIEWER')),
  enabled BOOLEAN NOT NULL, revision INT DEFAULT 0 NOT NULL,
  UNIQUE(org_id,id)
);
CREATE TABLE invites (
  code_hash CHAR(64) PRIMARY KEY, org_id VARCHAR(64) NOT NULL REFERENCES organizations(id),
  email VARCHAR(254), member_role VARCHAR(16) NOT NULL, expires BIGINT NOT NULL,
  issuer VARCHAR(64) NOT NULL, UNIQUE(org_id,email)
);
CREATE TABLE apps (
  org_id VARCHAR(64) NOT NULL REFERENCES organizations(id), id VARCHAR(64) NOT NULL,
  title VARCHAR(64) NOT NULL, kind VARCHAR(8) NOT NULL,
  summary VARCHAR(240), icon VARCHAR(40), color VARCHAR(16),
  graph TEXT NOT NULL, version INT DEFAULT 0 NOT NULL, created BIGINT, updated BIGINT,
  PRIMARY KEY(org_id,id), UNIQUE(org_id,title)
);
CREATE TABLE favorites (
  org_id VARCHAR(64) NOT NULL, user_id VARCHAR(64) NOT NULL, app_id VARCHAR(64) NOT NULL,
  PRIMARY KEY(org_id,user_id,app_id),
  FOREIGN KEY(org_id,user_id) REFERENCES accounts(org_id,id),
  FOREIGN KEY(org_id,app_id) REFERENCES apps(org_id,id)
);
CREATE TABLE releases (
  org_id VARCHAR(64) NOT NULL, app_id VARCHAR(64), version INT, graph TEXT NOT NULL,
  PRIMARY KEY(org_id,app_id,version),
  FOREIGN KEY(org_id,app_id) REFERENCES apps(org_id,id)
);
CREATE TABLE docs (
  org_id VARCHAR(64) NOT NULL REFERENCES organizations(id), id VARCHAR(64) NOT NULL,
  title VARCHAR(96) NOT NULL, keywords VARCHAR(512) NOT NULL, body TEXT NOT NULL,
  PRIMARY KEY(org_id,id), UNIQUE(org_id,title)
);
CREATE TABLE runs (
  org_id VARCHAR(64) NOT NULL, user_id VARCHAR(64) NOT NULL,
  id VARCHAR(64) NOT NULL, app_id VARCHAR(64) NOT NULL, thread_id VARCHAR(64) NOT NULL,
  started BIGINT, elapsed BIGINT, message TEXT NOT NULL, result TEXT, failure TEXT, version INT,
  PRIMARY KEY(org_id,user_id,id),
  FOREIGN KEY(org_id,user_id) REFERENCES accounts(org_id,id),
  FOREIGN KEY(org_id,app_id) REFERENCES apps(org_id,id)
);
CREATE INDEX runs_thread ON runs(org_id,user_id,app_id,thread_id,started);
CREATE INDEX runs_started ON runs(org_id,user_id,started);

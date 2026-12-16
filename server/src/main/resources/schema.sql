CREATE TABLE IF NOT EXISTS profile (
 id INT PRIMARY KEY, display_name VARCHAR(32) NOT NULL, read_until BIGINT DEFAULT 0
);
CREATE TABLE IF NOT EXISTS apps (
 id VARCHAR(64) PRIMARY KEY, title VARCHAR(64) NOT NULL UNIQUE, kind VARCHAR(8) NOT NULL,
 summary VARCHAR(240), icon VARCHAR(40), color VARCHAR(16), favorite BOOLEAN DEFAULT FALSE,
 graph TEXT NOT NULL, version INT DEFAULT 0, created BIGINT, updated BIGINT
);
CREATE TABLE IF NOT EXISTS releases (
 app_id VARCHAR(64), version INT, graph TEXT NOT NULL, PRIMARY KEY(app_id,version)
);
CREATE TABLE IF NOT EXISTS docs (
 id VARCHAR(64) PRIMARY KEY, title VARCHAR(96) UNIQUE NOT NULL, keywords VARCHAR(512) NOT NULL, body TEXT NOT NULL
);
CREATE TABLE IF NOT EXISTS runs (
 id VARCHAR(64) PRIMARY KEY, app_id VARCHAR(64) NOT NULL, thread_id VARCHAR(64) NOT NULL,
 started BIGINT, elapsed BIGINT, message TEXT NOT NULL, result TEXT, failure TEXT, version INT
);
CREATE INDEX IF NOT EXISTS runs_thread ON runs(app_id, thread_id, started);
CREATE INDEX IF NOT EXISTS runs_started ON runs(started);

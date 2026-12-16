CREATE TABLE knowledge_files (
    org_id VARCHAR(64) NOT NULL REFERENCES organizations(id),
    id VARCHAR(64) NOT NULL,
    filename VARCHAR(180) NOT NULL,
    digest CHAR(64) NOT NULL,
    created BIGINT NOT NULL,
    PRIMARY KEY (org_id,id),
    UNIQUE (org_id,digest),
    UNIQUE (org_id,filename)
);

CREATE TABLE knowledge_chunks (
    org_id VARCHAR(64) NOT NULL,
    file_id VARCHAR(64) NOT NULL,
    part INT NOT NULL,
    page_number INT NOT NULL,
    start_pos INT NOT NULL,
    end_pos INT NOT NULL,
    body TEXT NOT NULL,
    embedding ${embeddingType} NOT NULL,
    PRIMARY KEY (org_id,file_id,part),
    FOREIGN KEY (org_id,file_id) REFERENCES knowledge_files(org_id,id) ON DELETE CASCADE
);

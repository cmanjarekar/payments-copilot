CREATE EXTENSION IF NOT EXISTS vector;

-- The table Spring AI's PgVectorStore works with, plus a column for keyword search.
CREATE TABLE vector_store (
    id        uuid PRIMARY KEY,
    content   text  NOT NULL,
    metadata  jsonb NOT NULL,
    embedding vector(384) NOT NULL,
    search    tsvector GENERATED ALWAYS AS (to_tsvector('english', content)) STORED
);
CREATE INDEX vector_store_embedding ON vector_store USING hnsw (embedding vector_cosine_ops);
CREATE INDEX vector_store_search ON vector_store USING gin (search);
CREATE INDEX vector_store_kind ON vector_store ((metadata ->> 'kind'));

CREATE TABLE log_lines (
    id      bigserial PRIMARY KEY,
    service varchar(50) NOT NULL,
    at      timestamptz NOT NULL,
    level   varchar(5)  NOT NULL,
    logger  varchar(100) NOT NULL,
    message text        NOT NULL
);
CREATE UNIQUE INDEX log_lines_once ON log_lines (service, at, md5(message));
CREATE INDEX log_lines_at ON log_lines (at);

-- The same problem is logged thousands of times with different ids and numbers. Each kind is indexed once and counted.
CREATE TABLE log_patterns (
    id         uuid PRIMARY KEY,      -- also its id in vector_store
    service    varchar(50) NOT NULL,
    level      varchar(5)  NOT NULL,
    example    text        NOT NULL,
    seen       bigint      NOT NULL,
    first_seen timestamptz NOT NULL,
    last_seen  timestamptz NOT NULL
);

CREATE TABLE log_files (
    name     varchar(200) PRIMARY KEY,
    position bigint NOT NULL
);

-- What was asked and what was answered: for audit, for cost, and to find new cases for the evaluations.
CREATE TABLE questions (
    id            uuid PRIMARY KEY,
    asked_at      timestamptz  NOT NULL DEFAULT now(),
    username      varchar(100) NOT NULL,
    question      text         NOT NULL,   -- after personal data was removed
    outcome       varchar(20)  NOT NULL,
    answer        text,
    sources       text,
    warnings      text,
    tool_calls    text,
    input_tokens  int,
    output_tokens int,
    duration_ms   bigint,
    helpful       boolean
);
CREATE INDEX questions_user ON questions (username, asked_at);

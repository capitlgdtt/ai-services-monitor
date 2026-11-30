CREATE TABLE observation (
    task_id uuid PRIMARY KEY,
    service text NOT NULL CHECK (service <> ''),
    observed_at timestamptz NOT NULL,
    source text NOT NULL CHECK (source <> '')
);

CREATE INDEX observation_service_history_idx
    ON observation (service, observed_at DESC, task_id DESC);

CREATE TABLE observation_model (
    task_id uuid NOT NULL REFERENCES observation (task_id),
    model text NOT NULL CHECK (model <> ''),
    currency char(3) NOT NULL,
    price_per_million_tokens numeric(24, 8) NOT NULL CHECK (price_per_million_tokens >= 0),
    PRIMARY KEY (task_id, model)
);

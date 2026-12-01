CREATE TABLE snapshot_classification (
    task_id uuid NOT NULL REFERENCES observation(task_id),
    engine text NOT NULL,
    payload jsonb NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY(task_id,engine)
);

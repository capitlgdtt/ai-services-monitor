ALTER TABLE observation_model ADD COLUMN description text;
CREATE TABLE observation_tariff (
    task_id uuid NOT NULL REFERENCES observation(task_id),
    item text NOT NULL, unit text NOT NULL, currency char(3) NOT NULL,
    amount numeric(28,12) NOT NULL CHECK (amount >= 0),
    PRIMARY KEY(task_id,item,unit,currency)
);

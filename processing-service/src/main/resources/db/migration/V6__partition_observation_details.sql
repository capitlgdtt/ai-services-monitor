-- Partition details by the snapshot key used in history joins and primary keys.
ALTER TABLE observation_model RENAME TO observation_model_unpartitioned;
ALTER TABLE observation_tariff RENAME TO observation_tariff_unpartitioned;

CREATE TABLE observation_model (LIKE observation_model_unpartitioned INCLUDING ALL)
    PARTITION BY HASH (task_id);
CREATE TABLE observation_tariff (LIKE observation_tariff_unpartitioned INCLUDING ALL)
    PARTITION BY HASH (task_id);

ALTER TABLE observation_model ADD FOREIGN KEY (task_id) REFERENCES observation (task_id);
ALTER TABLE observation_tariff ADD FOREIGN KEY (task_id) REFERENCES observation (task_id);

DO $$
BEGIN
    FOR bucket IN 0..7 LOOP
        EXECUTE format('CREATE TABLE %I PARTITION OF observation_model FOR VALUES WITH (MODULUS 8, REMAINDER %s)',
                       'observation_model_p' || bucket, bucket);
        EXECUTE format('CREATE TABLE %I PARTITION OF observation_tariff FOR VALUES WITH (MODULUS 8, REMAINDER %s)',
                       'observation_tariff_p' || bucket, bucket);
    END LOOP;
END $$;

INSERT INTO observation_model SELECT * FROM observation_model_unpartitioned;
INSERT INTO observation_tariff SELECT * FROM observation_tariff_unpartitioned;

DROP TABLE observation_model_unpartitioned;
DROP TABLE observation_tariff_unpartitioned;

ALTER TABLE observation ADD COLUMN complete_catalog boolean NOT NULL DEFAULT false;
ALTER TABLE observation_model ALTER COLUMN price_per_million_tokens DROP NOT NULL;
ALTER TABLE observation_model ADD COLUMN output_price_per_million_tokens numeric(24, 8)
    CHECK (output_price_per_million_tokens >= 0);

CREATE TABLE usd_rub_rate (
    requested_date date PRIMARY KEY,
    effective_date date NOT NULL CHECK (effective_date <= requested_date),
    rub_per_usd numeric(20,10) NOT NULL CHECK (rub_per_usd > 0),
    source text NOT NULL
);

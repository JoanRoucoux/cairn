--liquibase formatted sql

--changeset cairn:027-create-alert-state-table
CREATE TABLE alert_state (
    id SMALLINT NOT NULL,
    last_evaluated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    peak_eur NUMERIC(19, 4) NOT NULL,
    peak_at TIMESTAMP WITH TIME ZONE NOT NULL,
    drawdown_tier INTEGER NOT NULL,
    record_notified_on DATE,
    day DATE NOT NULL,
    day_up_tier INTEGER NOT NULL,
    day_down_tier INTEGER NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT alert_state_pkey PRIMARY KEY (id),
    CONSTRAINT alert_state_single_row CHECK (id = 1)
);

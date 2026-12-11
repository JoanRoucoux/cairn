--liquibase formatted sql

--changeset cairn:028-add-alert-state-last-adjusted-at
ALTER TABLE alert_state ADD COLUMN last_adjusted_at TIMESTAMP WITH TIME ZONE;

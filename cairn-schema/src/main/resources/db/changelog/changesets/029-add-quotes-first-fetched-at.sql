--liquibase formatted sql

--changeset cairn:029-add-quotes-first-fetched-at
ALTER TABLE quotes ADD COLUMN first_fetched_at TIMESTAMP WITH TIME ZONE;
UPDATE quotes SET first_fetched_at = fetched_at;
ALTER TABLE quotes ALTER COLUMN first_fetched_at SET NOT NULL;

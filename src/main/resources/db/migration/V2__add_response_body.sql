-- V2: Add response_body column to idempotency_keys for response caching
ALTER TABLE idempotency_keys ADD COLUMN response_body TEXT NULL AFTER request_hash;

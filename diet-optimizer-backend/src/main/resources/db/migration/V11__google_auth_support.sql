-- V11__google_auth_support.sql
-- Support passwordless Google Sign-In accounts alongside email/password accounts.

ALTER TABLE users
    ALTER COLUMN password_hash DROP NOT NULL,
    ADD COLUMN google_sub VARCHAR(255) UNIQUE NULL;

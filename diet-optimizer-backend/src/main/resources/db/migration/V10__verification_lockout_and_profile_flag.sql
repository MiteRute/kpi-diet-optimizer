-- V10__verification_lockout_and_profile_flag.sql
-- Add temporary verification lockout timestamp for brute-force protection (5 failed attempts -> 180s lockout).
-- Existing users keep their saved nutrition_profiles untouched; new users will no longer get a dummy profile on registration.

ALTER TABLE users
    ADD COLUMN verification_locked_until TIMESTAMPTZ NULL;

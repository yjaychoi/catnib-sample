-- Enable omni_regex extension for PCRE2 regex support
-- This provides consistent regex behavior with SQLite's sqlean (PCRE2)
CREATE EXTENSION IF NOT EXISTS omni_regex WITH SCHEMA public;

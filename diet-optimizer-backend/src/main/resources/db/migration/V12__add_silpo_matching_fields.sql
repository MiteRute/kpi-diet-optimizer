-- V12__add_silpo_matching_fields.sql
-- Store optional Silpo MCP SKU identifier and custom search query per product

ALTER TABLE products ADD COLUMN silpo_external_id BIGINT;
ALTER TABLE products ADD COLUMN silpo_search_query VARCHAR(255);

-- V2026121401: allow larger system setting values.
--
-- V2026120602 was already applied in existing environments with a different
-- checksum and left this column as TEXT. Keep that migration immutable and
-- apply the schema expansion in a new migration instead.
ALTER TABLE system_settings
    MODIFY COLUMN setting_value MEDIUMTEXT NULL;

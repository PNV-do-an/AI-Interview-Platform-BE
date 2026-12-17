-- V2026120602: admin settings logo + AI runtime.
--
-- Logo is stored as a data URL in system_settings under `general.logoUrl`.
-- A 2 MB image becomes ~2.7 MB of base64 text, which is larger than TEXT
-- (65,535 bytes). MEDIUMTEXT (16 MB) leaves room for the data URL and the
-- other setting values without changing how settings are read.
ALTER TABLE system_settings
    MODIFY COLUMN setting_value MEDIUMTEXT NULL;

-- Manual cutover on a backed-up database. Stop migration runners first.
-- Run with mysql in batch mode without --force. Use the old Flyway files to
-- validate before this script and the renamed files to validate afterwards.
CREATE TEMPORARY TABLE flyway_renumber_map (
    old_version VARCHAR(50) PRIMARY KEY,
    new_version VARCHAR(50) NOT NULL UNIQUE
);
INSERT INTO flyway_renumber_map (old_version, new_version) VALUES
    ('2026120401', '18'),
    ('2026120402', '19'),
    ('2026120403', '20'),
    ('2026120601', '21'),
    ('2026120602', '22'),
    ('2026121301', '23'),
    ('2026121302', '24'),
    ('2026121401', '25'),
    ('2026121501', '26'),
    ('2026121601', '27'),
    ('2026121602', '28');

CREATE TEMPORARY TABLE flyway_renumber_check (
    valid TINYINT NOT NULL,
    CHECK (valid = 1)
);

START TRANSACTION;

-- Each source version must have exactly one successful SQL record.
-- A target version already in history or a failed/deleted source stops cutover.
INSERT INTO flyway_renumber_check
SELECT CASE WHEN COUNT(*) = 11 THEN 1 ELSE 0 END
FROM flyway_schema_history h
JOIN flyway_renumber_map m ON m.old_version = h.version;

INSERT INTO flyway_renumber_check
SELECT CASE WHEN NOT EXISTS (
        SELECT 1 FROM flyway_renumber_map m
        LEFT JOIN flyway_schema_history h ON h.version = m.old_version
            AND h.type = 'SQL' AND h.success = 1
            AND LEFT(h.script, CHAR_LENGTH(m.old_version) + 3) = CONCAT('V', m.old_version, '__')
        WHERE h.installed_rank IS NULL
    ) THEN 1 ELSE 0 END;

INSERT INTO flyway_renumber_check
SELECT CASE WHEN NOT EXISTS (
        SELECT 1 FROM flyway_schema_history h
        JOIN flyway_renumber_map m ON m.new_version = h.version
    )
    THEN 1 ELSE 0 END;

UPDATE flyway_schema_history h
JOIN flyway_renumber_map m ON m.old_version = h.version
SET h.version = m.new_version,
    h.script = CONCAT('V', m.new_version, SUBSTRING(h.script, CHAR_LENGTH(m.old_version) + 2))
WHERE h.type = 'SQL' AND h.success = 1;

INSERT INTO flyway_renumber_check SELECT CASE WHEN ROW_COUNT() = 11 THEN 1 ELSE 0 END;

COMMIT;

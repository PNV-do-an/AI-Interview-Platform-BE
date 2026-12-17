# Flyway sequential version cutover

The 11 active date versions are renamed to V18 through V28 in their original
order. Existing numeric versions, including the unused V9 slot, stay as they
are. The SQL bodies and Flyway checksums are unchanged.

## Existing databases

1. Stop backend instances and other migration runners. Take a verified backup.
2. With the old release's files, bring the database through V2026121602 and
   validate. Investigate history drift before continuing. On the local clone,
   V2026120604 had been reapplied after a prior deletion marker. Repair with
   the old files marked the reapplied entry deleted and validation passed.
3. Run scripts/flyway-renumber-history.sql against that database with the MySQL
   CLI in batch mode, without --force. It updates only version and script in
   the 11 active history rows. It fails if a required row is missing or a
   destination version is already present.
4. Validate with the new files before starting the new backend. Expect V28
   and zero migrations executed. Use FLYWAY_REPAIR_ON_STARTUP=false so startup
   cannot automatically reconcile history during the release.
5. If validation fails, stop. Restore the backup before returning to the old
   backend. Avoid mixing backend releases across the cutover.

For a new empty database, run the new release normally. The history script
is for databases already migrated with the old release.

## Local rehearsal

- Empty MySQL schema. Flyway applied 27 migrations and validated at V28.
- Restored local MySQL schema. The history update passed, Flyway validated
  at V28, and migrate executed zero SQL migrations.
- Compared column names, types, nullability, defaults, and extra attributes.
  No differences across the original, copied, and fresh schema.
- The local app database was used as the backup source. The cutover was
  rehearsed in separate schemas.
- Comparing the running source to the snapshot after rehearsal matched 52
  of 54 application table checksums. The running source had one more
  interview session, and user_session had equal row counts but different
  checksums. A live-to-snapshot comparison does not certify identical data
  during writes. Schedule the actual cutover with the backend stopped.

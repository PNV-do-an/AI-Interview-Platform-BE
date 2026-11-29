-- Remove obsolete wallet top-up / deposit data after switching to direct payOS package purchase.
-- payOS transaction records are retained as a generic payment audit log.
DELETE FROM wallet_transactions WHERE type IN ('TOPUP', 'PAYOS_TOPUP');

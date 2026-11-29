# Acceptance Criteria — Direct payOS Package Purchase (Remove Wallet Top-Up)

## US-A1 Direct purchase of a service package
- Given an authenticated buyer with role INTERVIEWER/ADMIN/STAFF and an active service package
- When they create an order and request payment
- Then the order is created in PENDING state and no wallet balance is required or debited
- And payment is confirmed directly through payOS

## US-B1 Remove wallet top-up API
- Given the new direct purchase flow
- When top-up endpoints or DTOs are referenced
- Then they are removed and unavailable

## US-B2 Remove wallet-funded package purchases
- Given a package purchase
- When payment is processed
- Then no `debitAvailable(..., PACKAGE_PURCHASE ...)` occurs

## US-B3 Remove top-up metrics
- Given payment metrics
- When top-up code is removed
- Then top-up metric is no longer reported

## US-B4 Drop obsolete top-up data
- Given obsolete top-up rows
- When migration V12 runs
- Then top-up wallet transaction rows are removed

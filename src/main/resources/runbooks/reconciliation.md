# Reconciliation breaks

## What reconciliation checks
It runs every night at 02:00 and whenever an operator starts it. It compares the ledger with itself and with the
clearing scheme. A healthy run has no breaks. Reconciliation only reports. It never changes the books, and neither
should anyone else without a second person's approval.

## TRIAL_BALANCE or BALANCE_VS_POSTINGS
The ledger does not agree with itself. This should be impossible, because the database refuses unbalanced entries. Treat
it as severity 1: stop new payments, do not edit the ledger, and call the payments on-call engineer.

## IN_FLIGHT_VS_OPEN_PAYMENTS
The money held in flight is not the same as the total of unfinished payments. A payment changed state without its money
moving, or the other way round. Severity 2. List payments in FRAUD_CHECK, CLEARING and NEEDS_INVESTIGATION and compare
them with the amount in the break.

## PAYMENTS_VS_SCHEME
Our record of a payment differs from the scheme's. The worst case is "Rejected here but settled by the scheme": the
customer got the money back and the payee was paid too, so the bank is out of pocket. Severity 1. "Completed here but
unknown to the scheme" can appear for a short time; run reconciliation again before escalating.

# Payment states

## What each state means
Every payment has an internal state and an ISO 20022 status that third parties see.
- FRAUD_CHECK (PDNG): the customer's money is reserved and the fraud engine has been asked for a decision.
- CLEARING (ACSP): the fraud check passed and a pacs.008 message was sent to the clearing scheme.
- NEEDS_INVESTIGATION (ACSP): the scheme did not answer within 5 minutes. The money is still held.
- COMPLETED (ACSC): the money has reached the payee's bank, or the payee's account at this bank.
- REJECTED (RJCT): the payment stopped and any reserved money went back to the customer.

## Normal timings
Most payments finish within a few seconds. A fraud check is given 2 minutes and the clearing scheme 5 minutes. A job
runs every 15 seconds to find payments that have waited longer. A payment still in FRAUD_CHECK after 3 minutes, or in
CLEARING after 6 minutes, means that this job is not running: check that the payments platform is up.

## Payments between two accounts at this bank
When the payee's sort code is 00-01-01 the payee banks with us. The payment never goes to the clearing scheme. It moves
from FRAUD_CHECK straight to COMPLETED, and there is no pacs.008 message to look for. This is normal.

## Can a finished payment be changed or recalled
No. COMPLETED and REJECTED are final. A completed payment cannot be cancelled from this platform; the customer has to
ask the payee for the money, or the bank has to raise a recall with the other bank by hand. A rejected payment can be
made again as a new payment once the cause is fixed.

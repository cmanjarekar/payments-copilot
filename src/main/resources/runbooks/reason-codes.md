# Rejection reason codes

## AC01 wrong account
The payee's account does not exist. If the timeline says "The creditor account does not exist", the payee banks with us
and the account number is wrong. If it says "Rejected by the clearing scheme (AC01)", the other bank refused it. Ask the
customer to check the sort code and account number with the payee, then make a new payment. Do not retry it unchanged.

## AM04 not enough money
The customer's available balance was lower than the amount. Money reserved for other payments in progress is not
available, so a customer may see a balance that looks high enough. No money was taken. The customer can add funds and
pay again.

## FRAD declined by fraud checks
The fraud engine scored the payment at 70 or more. The reserved money has been returned. Follow the fraud declines
runbook. Never tell the customer the score or which rule was hit.

## TM01 fraud check timed out
The fraud engine gave no decision within 2 minutes, so the payment was cancelled and the money returned. This is a
technical fault, not a fraud decision, and not the customer's fault. Follow the fraud engine outage runbook. The
customer can safely pay again once the fraud engine is healthy.

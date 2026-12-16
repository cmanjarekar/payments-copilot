# Payments that need investigation

## Why a payment gets here
The payment went to the clearing scheme but no answer came back within 5 minutes. The scheme may have paid the payee or
may not have. Until we know, the money stays reserved.

## Never release the money by hand
Do not refund the customer or tell them to pay again while the payment is in NEEDS_INVESTIGATION. If the scheme did pay,
the payee would be paid twice. This is the most expensive mistake on this platform.

## How to resolve it
1. Find the transaction id: it is the payment id without the dashes.
2. Ask the clearing scheme's support desk for the status of that transaction.
3. When the scheme's answer arrives on payments.clearing.status, the payment finishes by itself, even if it is late.
4. If there is still no answer after 1 hour, escalate to the payments on-call engineer as severity 2.

## What to tell the customer
Say that the payment is delayed, the money is safe, and we are confirming with the other bank. Do not promise a time.

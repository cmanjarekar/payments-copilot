# Fraud declines

## How the score is made up
Points are added for each rule that a payment hits, and 70 or more is a decline.
- Payee is on the block list: 100
- High value, over £10,000: 40
- Many payments in a short time, 5 or more earlier ones within 10 minutes: 40
- Large payment to a new payee, over £1,000 to someone the customer has never paid: 35

One rule other than the block list is never enough on its own. A first payment of more than £10,000 to a new payee hits
two rules, scores 75 and is always declined.

## Helping a genuine customer
Confirm who the customer is using the normal identity check, not details from the payment. Say only that the payment was
declined by security checks. If the payment is genuine, the customer can first pay the new payee a smaller amount (up to
£1,000), which makes the payee known, and then send the rest. Operations staff cannot override a decline.

## When to pass it to the fraud team
Pass it on the same day when the payee is on the block list, when the customer does not recognise the payment, or when
several customers are paying the same new payee. Do not contact the payee, and do not tell the customer about the block
list.

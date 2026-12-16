# Payments from third parties

## Consent statuses
A third party such as a shop first asks for a consent, and the customer approves it at the bank.
- AWAU: waiting for the customer to approve
- AUTH: approved, not used yet
- RJCT: the customer said no
- COND: used. A consent pays once only.

## The shop says that the consent was refused
"The consent is not authorised, or was already used" means that the customer has not approved it, or that the shop is
trying to use it twice. "The payment does not match what the customer approved" means that the shop changed the amount,
payee or reference after approval. In both cases the shop has to create a new consent and ask the customer again.

## The customer does not recognise a third party
A third party can only pay what the customer approved. Check the payment's channel: OPEN_BANKING came from a third
party. If the customer did not approve it, treat it as suspected fraud and pass it to the fraud team the same day.

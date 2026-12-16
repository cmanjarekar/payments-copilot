# API errors

## 429 too many requests
Each caller may make 120 requests a minute. The Retry-After header says how many seconds to wait. A third party that
hits this often is usually polling too fast: ask them to check a payment no more than once a second and to stop when it
is finished. Do not raise the limit to clear a ticket.

## 422 idempotency key already used
The caller sent a key it had already used with a different request. Each new payment needs a new key. Repeating the same
request with the same key is safe and returns the first answer. Keys are kept for 24 hours.

## 401 and 403
401 means that the access token is missing or expired, or that the sign-in server was restarted, which makes all older
tokens invalid. The caller has to sign in again. 403 means that the token is valid but has no permission, for example a
customer opening an operations page.

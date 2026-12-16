# Bulk payment files

## The whole file was refused
A pain.001 file is checked completely before any payment starts. If the file is refused, nothing was paid. Common
causes: the XML does not match the schema, the execution date is in the future, or the account to pay from does not
belong to the customer who uploaded it. Correct the file and upload it again.

## Only part of the file was paid
The report says ACCP when every payment was accepted, PART when some were, and RJCT when none were. Look up each
rejected line by its payment id, and use its reason code. Put only the failed lines into a new file with a new message
id. Uploading the old file again pays nothing.

## The same file was uploaded twice
This is safe. The message id in the file works once, and the second upload returns the first report without paying again.
If the customer changed the file but kept the message id, it is refused with a 422 error: the new file needs a new
message id.

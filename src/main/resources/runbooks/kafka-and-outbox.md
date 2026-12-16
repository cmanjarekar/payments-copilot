# Kafka and the outbox

## Outbox messages cannot be published
The log line "Could not publish outbox messages, will retry" means that the payments platform cannot reach Kafka.
Payments are still accepted and saved, but none of them moves on. No message is lost: they are sent in order once Kafka
is back. If the problem lasts more than 2 minutes, payments waiting for a fraud check will be rejected with TM01.

## Checking and restarting Kafka
Check that the kafka container is running and healthy, and that its disk is not full. Restart Kafka first, and the
services only if they do not reconnect within 2 minutes. Do not delete topics or reset consumer offsets to clear an
incident: that can skip payments.

## Messages on a dead letter topic
A message that fails for about 15 seconds is moved to a topic ending in -dlt so that those behind it can continue. Find
the error in the consumer's log from the same time, fix the cause, then ask the on-call engineer to replay the message.
Replaying is safe because every consumer ignores a message it has already handled.

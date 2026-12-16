# Fraud engine outage

## Signs
Payments stay in FRAUD_CHECK for 2 minutes and are then rejected with TM01. One TM01 can be a blip. Several within a few
minutes means the fraud engine is down, or it cannot reach Kafka. New payments keep failing the same way until it is
fixed. No customer money is lost, because reservations are released.

## What to check
1. Is the fraud-engine service running? Look for shutdown or start-up messages in its log.
2. Does its log show that it cannot connect to Kafka or to its own database?
3. Are messages arriving on payments.fraud-check.requested and building up unread?
4. Are there messages on payments.fraud-check.requested-dlt? Those failed every retry.

## Fixing it
Restart the fraud engine. It carries on from where it stopped and works through the waiting messages. Answers for
payments that have already timed out are ignored, so nothing is paid by mistake. Tell customers with a TM01 rejection
that they can pay again.

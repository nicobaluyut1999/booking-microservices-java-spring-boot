-- A passport number belongs to one active passenger. Backs the duplicate check in CreatePassengerCommandHandler
-- against concurrent requests.
CREATE UNIQUE INDEX ux_passengers_passport_number_active ON passengers (passport_number) WHERE is_deleted = false;

-- persist_messages (outbox / internal commands / inbox): retry bookkeeping used by the outbox processor
-- (exponential backoff instead of retrying a failing message every second) and an index for its polling query.
ALTER TABLE persist_messages ADD COLUMN next_retry_at TIMESTAMP WITHOUT TIME ZONE;
ALTER TABLE persist_messages ADD COLUMN last_error VARCHAR(2000);

CREATE INDEX ix_persist_messages_pending ON persist_messages (created, id) WHERE message_status = 'InProgress';

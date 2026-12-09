-- A seat number exists at most once per flight. Reserved seats keep their row (is_deleted = true), so the
-- constraint covers all rows. Backs the duplicate check in CreateSeatCommandHandler against concurrent requests.
CREATE UNIQUE INDEX ux_seats_flight_id_seat_number ON seats (flight_id, seat_number);

-- Airport codes are unique among active airports (CreateAirportCommandHandler checks the same rule).
CREATE UNIQUE INDEX ux_airports_code_active ON airports (code) WHERE is_deleted = false;

-- persist_messages (outbox / internal commands / inbox): retry bookkeeping used by the outbox processor
-- (exponential backoff instead of retrying a failing message every second) and an index for its polling query.
ALTER TABLE persist_messages ADD COLUMN next_retry_at TIMESTAMP WITHOUT TIME ZONE;
ALTER TABLE persist_messages ADD COLUMN last_error VARCHAR(2000);

CREATE INDEX ix_persist_messages_pending ON persist_messages (created, id) WHERE message_status = 'InProgress';

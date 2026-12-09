-- Store which passenger booked which flight, so that duplicate bookings can be detected. Existing rows keep NULLs
-- (NULLs never collide in a unique index).
ALTER TABLE bookings ADD COLUMN passenger_id UUID;
ALTER TABLE bookings ADD COLUMN flight_id UUID;

-- One active booking per passenger and flight. Backs the check in CreateBookingCommandHandler against concurrent requests.
CREATE UNIQUE INDEX ux_bookings_passenger_flight_active ON bookings (passenger_id, flight_id) WHERE is_deleted = false;

-- persist_messages (outbox / internal commands / inbox): retry bookkeeping used by the outbox processor
-- (exponential backoff instead of retrying a failing message every second) and an index for its polling query.
ALTER TABLE persist_messages ADD COLUMN next_retry_at TIMESTAMP WITHOUT TIME ZONE;
ALTER TABLE persist_messages ADD COLUMN last_error VARCHAR(2000);

CREATE INDEX ix_persist_messages_pending ON persist_messages (created, id) WHERE message_status = 'InProgress';

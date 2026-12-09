-- Executed once by the official postgres image when the data volume is first initialised
-- (/docker-entrypoint-initdb.d). Each service owns its own write-side database; the schema
-- inside each database is created and versioned by that service's Flyway migrations.
CREATE DATABASE flight_write;
CREATE DATABASE passenger_write;
CREATE DATABASE booking_write;

ALTER TABLE servers
    ADD COLUMN status_since    timestamptz NOT NULL DEFAULT now(),
    ADD COLUMN failing_since   timestamptz, -- first of the failed readings in a row, null after a good one
    ADD COLUMN docker_error    text, -- why the containers could not be read, null if they were
    ADD COLUMN hostname        text, -- null until the first reading, like the next two
    ADD COLUMN cores           integer,
    ADD COLUMN uptime_seconds  bigint;

COMMENT ON COLUMN servers.last_error IS 'Null while a single failed reading is being ignored';
COMMENT ON COLUMN servers.docker_user IS 'The last one chosen, also when docker is not ROOTLESS';

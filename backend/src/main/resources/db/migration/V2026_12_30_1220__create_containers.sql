-- The last known state of each container.
CREATE TABLE containers (
    id                    uuid              NOT NULL,
    server_id             uuid              NOT NULL,
    docker_id             text              NOT NULL, -- a container created again has another one
    name                  text              NOT NULL,
    project               text, -- from the labels of Compose, like service
    service               text,
    image                 text              NOT NULL,
    status                text              NOT NULL,
    status_since          timestamptz       NOT NULL,
    restart_count         integer           NOT NULL,
    last_auto_restart_at  timestamptz, -- null if the panel never saw restart_count grow
    started_at            timestamptz, -- null if it never started
    exit_code             integer           NOT NULL,
    cpu_percent           double precision, -- null when it does not run or is not known, like memory_bytes
    memory_bytes          bigint,
    created_at            timestamptz       NOT NULL DEFAULT now(),
    updated_at            timestamptz       NOT NULL DEFAULT now(),
    CONSTRAINT pk_containers PRIMARY KEY (id),
    CONSTRAINT uq_containers_server_id_docker_id UNIQUE (server_id, docker_id),
    CONSTRAINT fk_containers_server_id FOREIGN KEY (server_id) REFERENCES servers (id) ON DELETE CASCADE,
    CONSTRAINT ck_containers_status CHECK (status IN (
        'OK', 'STARTING', 'FINISHED', 'PAUSED', 'UNHEALTHY', 'STOPPED', 'RESTARTING', 'UNKNOWN'))
);

CREATE TABLE servers (
    id               uuid         NOT NULL,
    name             text         NOT NULL,
    address          text         NOT NULL, -- in one spelling only, so that the same address is found
    ssh_port         integer      NOT NULL,
    host_key         text, -- null until the owner confirms it
    role             text         NOT NULL, -- this and the next three: chosen for the configuration line
    docker           text         NOT NULL,
    docker_user      text, -- only with ROOTLESS
    apps_dir         text, -- only with APPS
    status           text         NOT NULL,
    script_version   integer, -- null until the first reading, like the next one
    last_contact_at  timestamptz,
    last_error       text, -- null if the last reading was good
    created_at       timestamptz  NOT NULL DEFAULT now(),
    updated_at       timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT pk_servers PRIMARY KEY (id),
    CONSTRAINT uq_servers_address_ssh_port UNIQUE (address, ssh_port),
    CONSTRAINT ck_servers_role CHECK (role IN ('APPS', 'READ_ONLY')),
    CONSTRAINT ck_servers_docker CHECK (docker IN ('ROOT', 'ROOTLESS', 'NONE')),
    CONSTRAINT ck_servers_status CHECK (status IN ('PENDING', 'OK', 'UNREACHABLE', 'HOST_KEY_CHANGED')),
    CONSTRAINT ck_servers_last_error CHECK (last_error IN (
        'UNREACHABLE', 'KEY_REJECTED', 'HOST_KEY_CHANGED', 'SCRIPT_FAILED', 'INVALID_RESPONSE'))
);

CREATE UNIQUE INDEX uq_servers_name ON servers (lower(name));

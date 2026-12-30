CREATE TABLE metric_samples (
    id                   uuid              NOT NULL,
    server_id            uuid              NOT NULL,
    sampled_at           timestamptz       NOT NULL,
    cpu_percent          double precision, -- null if there is no recent reading to compare with, like the network
    memory_used          bigint            NOT NULL,
    memory_total         bigint            NOT NULL,
    disk_used            bigint            NOT NULL,
    disk_total           bigint            NOT NULL,
    rx_bytes_per_second  double precision,
    tx_bytes_per_second  double precision,
    created_at           timestamptz       NOT NULL DEFAULT now(),
    updated_at           timestamptz       NOT NULL DEFAULT now(),
    CONSTRAINT pk_metric_samples PRIMARY KEY (id),
    CONSTRAINT uq_metric_samples_server_id_sampled_at UNIQUE (server_id, sampled_at),
    CONSTRAINT fk_metric_samples_server_id FOREIGN KEY (server_id) REFERENCES servers (id) ON DELETE CASCADE
);

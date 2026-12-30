CREATE TABLE activities (
    id          uuid         NOT NULL,
    type        text         NOT NULL,
    detail      text, -- null when the type says everything
    ip          text, -- null when the proxy sent something that is not an address
    created_at  timestamptz  NOT NULL DEFAULT now(),
    updated_at  timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT pk_activities PRIMARY KEY (id),
    CONSTRAINT ck_activities_type CHECK (type IN (
        'LOGIN_OK', 'LOGIN_FAILED', 'LOGIN_BLOCKED', 'ACCOUNT_CREATED',
        'SERVER_ADDED', 'SERVER_CHANGED', 'SERVER_REMOVED', 'HOST_KEY_CONFIRMED'))
);

CREATE INDEX ix_activities_created_at ON activities (created_at);

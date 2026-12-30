CREATE TABLE accounts (
    id              uuid         NOT NULL,
    username        text         NOT NULL,
    password_hash   text         NOT NULL,
    totp_secret     text         NOT NULL, -- encrypted by the application
    last_totp_step  bigint       NOT NULL, -- codes of this time step and older are refused
    wrong_codes     integer      NOT NULL DEFAULT 0, -- in a row, with the right password
    blocked_until   timestamptz, -- null: no block
    language        text         NOT NULL,
    created_at      timestamptz  NOT NULL DEFAULT now(),
    updated_at      timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT pk_accounts PRIMARY KEY (id),
    CONSTRAINT ck_accounts_language CHECK (language IN ('en', 'it'))
);

-- The same value for every row: at most one account, also when two are created together.
CREATE UNIQUE INDEX uq_accounts_only_one ON accounts ((true));

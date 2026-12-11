ALTER TABLE users
    ADD COLUMN email VARCHAR(254) CHARACTER SET ascii COLLATE ascii_general_ci,
    ADD COLUMN password_hash VARCHAR(100),
    ADD COLUMN deleted_at DATETIME(6),
    ADD UNIQUE KEY uk_users_email (email);

ALTER TABLE planner_sessions
    ADD COLUMN refresh_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin,
    ADD COLUMN revoked_at DATETIME(6),
    ADD UNIQUE KEY uk_sessions_refresh_hash (refresh_hash);

ALTER TABLE plan_requests
    ADD COLUMN outcome VARCHAR(24) NOT NULL DEFAULT 'AWAITING_MESSAGE',
    ADD COLUMN deleted_at DATETIME(6);

UPDATE plan_requests AS request
SET outcome = 'PLAN_READY'
WHERE EXISTS (SELECT 1 FROM plans WHERE plans.request_id = request.request_id);

CREATE TABLE api_signing_key (
    key_id TINYINT NOT NULL PRIMARY KEY,
    key_hex CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL
) ENGINE=InnoDB;

INSERT INTO api_signing_key (key_id, key_hex) VALUES (1, HEX(RANDOM_BYTES(32)));

CREATE TABLE api_idempotency (
    user_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    operation VARCHAR(100) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    request_key VARCHAR(100) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    fingerprint CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    response_json JSON NOT NULL,
    PRIMARY KEY (user_id, operation, request_key),
    CONSTRAINT fk_idempotency_user FOREIGN KEY (user_id) REFERENCES users (user_id)
) ENGINE=InnoDB;

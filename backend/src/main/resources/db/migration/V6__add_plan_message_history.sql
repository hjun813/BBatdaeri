CREATE TABLE plan_messages (
    message_id BIGINT NOT NULL AUTO_INCREMENT,
    request_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    speaker VARCHAR(12) NOT NULL,
    message_text TEXT NOT NULL,
    outcome VARCHAR(24),
    plan_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (message_id),
    KEY idx_plan_messages_request (request_id, message_id),
    CONSTRAINT fk_plan_messages_request FOREIGN KEY (request_id) REFERENCES plan_requests (request_id),
    CONSTRAINT fk_plan_messages_version FOREIGN KEY (request_id, plan_id) REFERENCES plans (request_id, plan_id),
    CONSTRAINT ck_plan_messages_speaker CHECK (
        (speaker = 'USER' AND outcome IS NULL AND plan_id IS NULL)
        OR (speaker = 'ASSISTANT' AND outcome IS NOT NULL)
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE INDEX idx_plan_confirmations_completed ON plan_confirmations (completed_at, request_id);

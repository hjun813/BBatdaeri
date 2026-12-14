CREATE TABLE events (
    event_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    source_type VARCHAR(16) NOT NULL,
    external_id VARCHAR(128) COLLATE utf8mb4_bin NOT NULL,
    kind VARCHAR(16) NOT NULL,
    title VARCHAR(160) NOT NULL,
    PRIMARY KEY (event_id),
    UNIQUE KEY uk_events_source (source_type, external_id),
    CONSTRAINT ck_event_kind CHECK (kind IN ('MOVIE', 'PERFORMANCE'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE event_sessions (
    session_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    event_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    venue_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    starts_at DATETIME(6) NOT NULL,
    ends_at DATETIME(6) NOT NULL,
    fresh_until DATETIME(6) NOT NULL,
    status VARCHAR(16) NOT NULL,
    booking_url VARCHAR(1024),
    PRIMARY KEY (session_id),
    UNIQUE KEY uk_event_session (event_id, venue_id, starts_at),
    UNIQUE KEY uk_event_session_venue (session_id, venue_id),
    KEY idx_event_session_time (status, starts_at),
    CONSTRAINT fk_event_session_event FOREIGN KEY (event_id) REFERENCES events (event_id),
    CONSTRAINT fk_event_session_venue FOREIGN KEY (venue_id) REFERENCES places (place_id),
    CONSTRAINT ck_event_session_time CHECK (ends_at > starts_at),
    CONSTRAINT ck_event_session_status CHECK (status IN ('ACTIVE', 'CANCELED', 'STALE'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE plan_steps
    ADD COLUMN event_session_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin,
    ADD COLUMN event_title VARCHAR(160),
    ADD CONSTRAINT fk_plan_step_session_venue
        FOREIGN KEY (event_session_id, place_id) REFERENCES event_sessions (session_id, venue_id);

CREATE TABLE users (
    user_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    nickname VARCHAR(50) NOT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE planner_sessions (
    session_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    user_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    expires_at DATETIME(6) NOT NULL,
    PRIMARY KEY (session_id),
    KEY idx_sessions_user (user_id),
    CONSTRAINT fk_sessions_user FOREIGN KEY (user_id) REFERENCES users (user_id),
    CONSTRAINT ck_sessions_expiry CHECK (expires_at > created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE places (
    place_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    source_type VARCHAR(32) NOT NULL,
    external_id VARCHAR(128) COLLATE utf8mb4_bin NOT NULL,
    source_url VARCHAR(1024),
    source_updated_at DATETIME(6),
    name VARCHAR(160) NOT NULL,
    category VARCHAR(40) NOT NULL,
    area_code VARCHAR(32),
    latitude DECIMAL(9,6) NOT NULL,
    longitude DECIMAL(9,6) NOT NULL,
    expected_stay_min SMALLINT UNSIGNED NOT NULL,
    verified_at DATETIME(6),
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    PRIMARY KEY (place_id),
    UNIQUE KEY uk_places_source (source_type, external_id),
    KEY idx_places_area_category (area_code, is_active, category),
    KEY idx_places_coordinates (is_active, latitude, longitude),
    CONSTRAINT ck_places_coordinates CHECK (latitude BETWEEN -90 AND 90 AND longitude BETWEEN -180 AND 180),
    CONSTRAINT ck_places_stay CHECK (expected_stay_min > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE place_hours (
    hours_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    place_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    weekday TINYINT UNSIGNED,
    service_date DATE,
    start_minute SMALLINT UNSIGNED,
    end_minute SMALLINT UNSIGNED,
    last_entry_minute SMALLINT UNSIGNED,
    is_closed BOOLEAN NOT NULL DEFAULT FALSE,
    PRIMARY KEY (hours_id),
    KEY idx_hours_weekday (place_id, weekday),
    KEY idx_hours_date (place_id, service_date),
    CONSTRAINT fk_hours_place FOREIGN KEY (place_id) REFERENCES places (place_id),
    CONSTRAINT ck_hours_scope CHECK (
        (weekday IS NOT NULL AND weekday BETWEEN 1 AND 7 AND service_date IS NULL)
        OR (weekday IS NULL AND service_date IS NOT NULL)
    ),
    CONSTRAINT ck_hours_window CHECK (
        (is_closed = TRUE AND start_minute IS NULL AND end_minute IS NULL AND last_entry_minute IS NULL)
        OR (is_closed = FALSE AND start_minute IS NOT NULL AND start_minute < 1440
            AND end_minute IS NOT NULL AND end_minute > start_minute AND end_minute <= start_minute + 1440
            AND (last_entry_minute IS NULL OR last_entry_minute >= start_minute AND last_entry_minute < end_minute))
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE plan_requests (
    request_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    session_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    context_type VARCHAR(16) NOT NULL,
    fatigue_level VARCHAR(8),
    area_code VARCHAR(32),
    target_at DATETIME(6),
    constraints_json JSON NOT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (request_id),
    KEY idx_requests_session_date (session_id, created_at),
    CONSTRAINT fk_requests_session FOREIGN KEY (session_id) REFERENCES planner_sessions (session_id),
    CONSTRAINT ck_requests_context CHECK (
        (context_type = 'AFTER_WORK' AND fatigue_level IS NOT NULL AND fatigue_level IN ('LOW', 'MEDIUM', 'HIGH'))
        OR (context_type = 'WEEKEND' AND fatigue_level IS NULL)
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE plans (
    plan_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    request_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    parent_plan_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin,
    constraints_snapshot JSON NOT NULL,
    summary VARCHAR(300) NOT NULL,
    total_min SMALLINT UNSIGNED NOT NULL,
    extra_travel_min SMALLINT,
    return_travel_min SMALLINT UNSIGNED,
    estimated_home_at DATETIME(6),
    estimated_cost INT UNSIGNED,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (plan_id),
    UNIQUE KEY uk_plans_request_plan (request_id, plan_id),
    KEY idx_plans_request_parent (request_id, parent_plan_id),
    CONSTRAINT fk_plans_request FOREIGN KEY (request_id) REFERENCES plan_requests (request_id),
    CONSTRAINT fk_plans_parent_in_request FOREIGN KEY (request_id, parent_plan_id) REFERENCES plans (request_id, plan_id),
    CONSTRAINT ck_plans_total CHECK (total_min > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE plan_steps (
    plan_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    step_no SMALLINT UNSIGNED NOT NULL,
    place_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    arrive_at DATETIME(6) NOT NULL,
    leave_at DATETIME(6) NOT NULL,
    travel_min_from_prev SMALLINT UNSIGNED NOT NULL,
    recommendation_reason VARCHAR(300),
    PRIMARY KEY (plan_id, step_no),
    CONSTRAINT fk_steps_plan FOREIGN KEY (plan_id) REFERENCES plans (plan_id),
    CONSTRAINT fk_steps_place FOREIGN KEY (place_id) REFERENCES places (place_id),
    CONSTRAINT ck_steps_number CHECK (step_no > 0),
    CONSTRAINT ck_steps_time CHECK (leave_at > arrive_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE plan_confirmations (
    request_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    plan_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    confirmed_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    completed_at DATETIME(6),
    PRIMARY KEY (request_id),
    CONSTRAINT fk_confirmations_request FOREIGN KEY (request_id) REFERENCES plan_requests (request_id),
    CONSTRAINT fk_confirmations_plan_in_request FOREIGN KEY (request_id, plan_id) REFERENCES plans (request_id, plan_id),
    CONSTRAINT ck_confirmations_time CHECK (completed_at IS NULL OR completed_at >= confirmed_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE plan_feedback (
    request_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    satisfaction TINYINT UNSIGNED NOT NULL,
    comment TEXT,
    submitted_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (request_id),
    CONSTRAINT fk_feedback_confirmation FOREIGN KEY (request_id) REFERENCES plan_confirmations (request_id),
    CONSTRAINT ck_feedback_satisfaction CHECK (satisfaction BETWEEN 1 AND 5)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

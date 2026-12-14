CREATE TABLE stations (
    station_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    name VARCHAR(100) NOT NULL,
    line_name VARCHAR(100) NOT NULL,
    operator_name VARCHAR(100) NOT NULL,
    latitude DECIMAL(9,6) NOT NULL,
    longitude DECIMAL(9,6) NOT NULL,
    PRIMARY KEY (station_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE user_commutes (
    user_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    work_station_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    home_station_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    transport VARCHAR(10) NOT NULL,
    avoid_category VARCHAR(20),
    PRIMARY KEY (user_id),
    CONSTRAINT fk_commute_user FOREIGN KEY (user_id) REFERENCES users (user_id) ON DELETE CASCADE,
    CONSTRAINT fk_commute_work_station FOREIGN KEY (work_station_id) REFERENCES stations (station_id),
    CONSTRAINT fk_commute_home_station FOREIGN KEY (home_station_id) REFERENCES stations (station_id),
    CONSTRAINT ck_commute_transport CHECK (transport IN ('WALK', 'TRANSIT', 'CAR'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE places ADD COLUMN food_type VARCHAR(20);

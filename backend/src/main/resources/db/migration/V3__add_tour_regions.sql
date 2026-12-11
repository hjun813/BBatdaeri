CREATE TABLE tour_regions (
    area_code VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    province_name VARCHAR(40) NOT NULL,
    district_name VARCHAR(50) NOT NULL,
    PRIMARY KEY (area_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

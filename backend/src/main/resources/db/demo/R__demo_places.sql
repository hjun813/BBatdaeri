INSERT INTO places (place_id, source_type, external_id, name, category, area_code, latitude, longitude, expected_stay_min, food_type)
VALUES
    ('demo-bookshop', 'DEMO', 'bookshop', '예시 독립서점', 'CULTURE', 'SEOUL_SEONGDONG', 37.544100, 127.055300, 45, NULL),
    ('demo-cafe', 'DEMO', 'cafe', '예시 북카페', 'FOOD', 'SEOUL_SEONGDONG', 37.544700, 127.057100, 40, 'CAFE'),
    ('demo-park', 'DEMO', 'park', '예시 산책 공간', 'OUTDOOR', 'SEOUL_SEONGDONG', 37.545300, 127.052000, 30, NULL)
AS demo ON DUPLICATE KEY UPDATE
    name = demo.name,
    category = demo.category,
    area_code = demo.area_code,
    latitude = demo.latitude,
    longitude = demo.longitude,
    expected_stay_min = demo.expected_stay_min,
    food_type = demo.food_type;

DELETE hours
FROM place_hours AS hours
JOIN places AS place ON place.place_id = hours.place_id
WHERE place.source_type = 'DEMO' AND place.place_id IN ('demo-bookshop', 'demo-cafe', 'demo-park');

INSERT INTO place_hours (place_id, weekday, start_minute, end_minute, last_entry_minute, is_closed)
VALUES
    ('demo-bookshop', 5, 720, 1260, 1230, FALSE),
    ('demo-bookshop', 6, 660, 1200, 1170, FALSE),
    ('demo-bookshop', 7, NULL, NULL, NULL, TRUE),
    ('demo-cafe', 5, 660, 1320, 1290, FALSE),
    ('demo-cafe', 6, 660, 1320, 1290, FALSE),
    ('demo-park', 5, 0, 1440, NULL, FALSE),
    ('demo-park', 6, 0, 1440, NULL, FALSE),
    ('demo-park', 7, 0, 1440, NULL, FALSE);

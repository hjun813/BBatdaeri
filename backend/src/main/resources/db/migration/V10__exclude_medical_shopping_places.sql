UPDATE places
SET is_active = FALSE
WHERE source_type = 'TOUR_API'
  AND category = 'SHOPPING'
  AND is_active = TRUE
  AND REGEXP_LIKE(name, '(병원|의원|보건소|보건지소|치과|성형외과|피부과|약국)([[:space:][:punct:]]|$)');

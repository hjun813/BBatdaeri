ALTER TABLE plan_requests
    ADD COLUMN draft_plan_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin;

UPDATE plan_requests r
JOIN (
    SELECT request_id, plan_id,
           ROW_NUMBER() OVER (PARTITION BY request_id ORDER BY created_at DESC, plan_id DESC) AS version_rank
    FROM plans
) p ON p.request_id = r.request_id AND p.version_rank = 1
LEFT JOIN plan_confirmations c ON c.request_id = r.request_id
SET r.draft_plan_id = p.plan_id
WHERE r.deleted_at IS NULL AND c.request_id IS NULL;

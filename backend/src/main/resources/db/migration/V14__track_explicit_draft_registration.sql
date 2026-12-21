-- V13 populated draft_plan_id for older recommendations without recording a save action.
-- Keep those plans available in detail, and show them as drafts only after registration.
ALTER TABLE plan_requests
    ADD COLUMN draft_registered_at DATETIME(6);

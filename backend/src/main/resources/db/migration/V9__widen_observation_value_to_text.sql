-- ============================================================
-- V9: Widen observations.obs_value to TEXT so long survey
--     responses (e.g., PRAPARE) are stored in full.
-- ============================================================

ALTER TABLE observations
    ALTER COLUMN obs_value TYPE TEXT;

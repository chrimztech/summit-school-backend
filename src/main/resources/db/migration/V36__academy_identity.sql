-- Rebrand the original demonstration identity; preserve all contact/location settings.
UPDATE school_settings
SET name = 'Summit Grove Academy', updated_at = NOW()
WHERE id = 1 AND name IN ('Chaz Crestview Academy', 'Summit School Hub', 'Bright Minds School');

ALTER TABLE school_settings ALTER COLUMN name SET DEFAULT 'Summit Grove Academy';

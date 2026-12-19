-- Modules an administrator has hidden from the workspace (sidebar, search, dashboard
-- shortcuts and direct links), stored as a comma-separated list of route paths such as
-- '/canteen,/uniform'. Hidden stays hidden until an administrator shows the module again.
ALTER TABLE school_settings ADD COLUMN IF NOT EXISTS hidden_modules TEXT;

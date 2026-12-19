-- Activities & Clubs: co-curricular activities and school facilities pupils take part in
-- (sports teams, clubs, choir, computer lab, ...), who is enrolled, a per-session register,
-- and achievements that appear on the pupil profile, the parent portal and report cards.
-- Activity fees reuse fee_items (category 'ACTIVITY') + invoices, like transport and uniform.

CREATE TABLE activities (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name          VARCHAR(120) NOT NULL,
    category      VARCHAR(30)  NOT NULL DEFAULT 'CLUB',   -- SPORT, CLUB, ARTS, ACADEMIC, FACILITY, OTHER
    description   TEXT,
    teacher_id    UUID REFERENCES staff(id) ON DELETE SET NULL,
    meeting_days  VARCHAR(60),                            -- e.g. 'MON,WED'
    start_time    TIME,
    end_time      TIME,
    venue         VARCHAR(120),
    capacity      INTEGER CHECK (capacity IS NULL OR capacity > 0),
    fee           NUMERIC(12,2) CHECK (fee IS NULL OR fee >= 0),  -- charged once per term on enrolment
    is_active     BOOLEAN NOT NULL DEFAULT TRUE,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX uq_activities_name ON activities (lower(name));

-- Optional grade limits: no rows = open to every class.
CREATE TABLE activity_classes (
    activity_id UUID NOT NULL REFERENCES activities(id) ON DELETE CASCADE,
    class_id    UUID NOT NULL REFERENCES classes(id) ON DELETE CASCADE,
    PRIMARY KEY (activity_id, class_id)
);

CREATE TABLE activity_enrollments (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    activity_id  UUID NOT NULL REFERENCES activities(id) ON DELETE CASCADE,
    pupil_id     UUID NOT NULL REFERENCES pupils(id) ON DELETE CASCADE,
    role         VARCHAR(40) NOT NULL DEFAULT 'Member',   -- Member, Captain, Vice captain, Secretary, ...
    start_date   DATE NOT NULL DEFAULT CURRENT_DATE,
    end_date     DATE,
    status       VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',   -- ACTIVE, WITHDRAWN
    notes        TEXT,
    invoice_id   UUID REFERENCES invoices(id) ON DELETE SET NULL,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);
-- A pupil can only be actively enrolled once per activity (re-joining after withdrawal is fine).
CREATE UNIQUE INDEX uq_activity_enrollment_active
    ON activity_enrollments (activity_id, pupil_id) WHERE status = 'ACTIVE';
CREATE INDEX ix_activity_enrollments_pupil ON activity_enrollments (pupil_id);

CREATE TABLE activity_sessions (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    activity_id   UUID NOT NULL REFERENCES activities(id) ON DELETE CASCADE,
    session_date  DATE NOT NULL,
    notes         TEXT,
    recorded_by   UUID REFERENCES app_users(id) ON DELETE SET NULL,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (activity_id, session_date)
);

CREATE TABLE activity_attendance (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    session_id  UUID NOT NULL REFERENCES activity_sessions(id) ON DELETE CASCADE,
    pupil_id    UUID NOT NULL REFERENCES pupils(id) ON DELETE CASCADE,
    status      VARCHAR(20) NOT NULL DEFAULT 'PRESENT',   -- PRESENT, ABSENT, EXCUSED
    UNIQUE (session_id, pupil_id)
);
CREATE INDEX ix_activity_attendance_pupil ON activity_attendance (pupil_id);

CREATE TABLE activity_achievements (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    pupil_id         UUID NOT NULL REFERENCES pupils(id) ON DELETE CASCADE,
    activity_id      UUID REFERENCES activities(id) ON DELETE SET NULL,
    term_id          UUID REFERENCES terms(id) ON DELETE SET NULL,
    title            VARCHAR(200) NOT NULL,             -- e.g. 'Inter-school football tournament'
    award            VARCHAR(120),                      -- e.g. '1st place', 'Best player', 'Certificate of merit'
    level            VARCHAR(20) NOT NULL DEFAULT 'SCHOOL', -- SCHOOL, ZONE, DISTRICT, PROVINCIAL, NATIONAL, INTERNATIONAL
    achieved_on      DATE,
    description      TEXT,
    certificate_url  TEXT,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX ix_activity_achievements_pupil ON activity_achievements (pupil_id);

INSERT INTO permissions (name, description, module) VALUES
    ('activities:view',   'View activities, clubs, rosters and achievements', 'ACTIVITIES'),
    ('activities:manage', 'Manage activities, enrolments, registers and achievements', 'ACTIVITIES')
ON CONFLICT (name) DO NOTHING;

-- Admin tier manages everything. Teachers in charge of an activity manage its roster through
-- an ownership check in the controller, so they (and other staff) only need view here.
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r, permissions p
WHERE r.name IN ('SUPER_ADMIN', 'ADMIN', 'HEAD_TEACHER', 'DEPUTY_HEAD')
  AND p.name IN ('activities:view', 'activities:manage')
ON CONFLICT DO NOTHING;

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r, permissions p
WHERE r.name IN ('ACCOUNTANT', 'TEACHER', 'CLASS_TEACHER', 'LIBRARIAN', 'NURSE',
                 'STORE_OFFICER', 'TRANSPORT_OFFICER', 'SECURITY')
  AND p.name = 'activities:view'
ON CONFLICT DO NOTHING;

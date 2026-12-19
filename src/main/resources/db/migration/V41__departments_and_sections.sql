-- Secondary-school structure: class sections, departments, and who teaches what.
--
-- Primary classes keep working as before: the class teacher teaches every subject in their
-- class. Departments and subject-teaching assignments only apply to secondary classes.

-- 1. Sections. Every existing class becomes PRIMARY, which keeps today's behaviour.
ALTER TABLE classes ADD COLUMN IF NOT EXISTS section VARCHAR(20) NOT NULL DEFAULT 'PRIMARY';
ALTER TABLE classes DROP CONSTRAINT IF EXISTS classes_section_check;
ALTER TABLE classes ADD CONSTRAINT classes_section_check
    CHECK (section IN ('PRIMARY', 'JUNIOR_SECONDARY', 'SENIOR_SECONDARY'));

-- 2. Departments.
CREATE TABLE IF NOT EXISTS departments (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name          VARCHAR(120) NOT NULL,
    code          VARCHAR(20),
    description   TEXT,
    head_staff_id UUID REFERENCES staff(id) ON DELETE SET NULL,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX IF NOT EXISTS ux_departments_name ON departments (lower(name));

-- A subject belongs to at most one department.
ALTER TABLE subjects ADD COLUMN IF NOT EXISTS department_id UUID REFERENCES departments(id) ON DELETE SET NULL;

-- A secondary class can follow a department's pathway (e.g. "Grade 11 Sciences").
ALTER TABLE classes ADD COLUMN IF NOT EXISTS department_id UUID REFERENCES departments(id) ON DELETE SET NULL;

-- Teachers can belong to several departments; one is their main department.
CREATE TABLE IF NOT EXISTS staff_departments (
    staff_id      UUID NOT NULL REFERENCES staff(id) ON DELETE CASCADE,
    department_id UUID NOT NULL REFERENCES departments(id) ON DELETE CASCADE,
    is_primary    BOOLEAN NOT NULL DEFAULT FALSE,
    PRIMARY KEY (staff_id, department_id)
);

-- 3. Who teaches what: teacher x subject x (secondary) class. The table has existed since V1
-- but was never used, so it is empty; make each assignment unique and always class-specific.
DELETE FROM teacher_subjects WHERE class_id IS NULL;
ALTER TABLE teacher_subjects ALTER COLUMN class_id SET NOT NULL;
CREATE UNIQUE INDEX IF NOT EXISTS ux_teacher_subjects
    ON teacher_subjects (teacher_id, subject_id, class_id);
CREATE INDEX IF NOT EXISTS ix_teacher_subjects_class ON teacher_subjects (class_id);

-- 4. Permissions.
INSERT INTO permissions (name, description, module) VALUES
    ('departments:view',   'View departments, their subjects, teachers and teaching assignments', 'DEPARTMENTS'),
    ('departments:manage', 'Manage departments, heads of department and teaching assignments', 'DEPARTMENTS')
ON CONFLICT (name) DO NOTHING;

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r, permissions p
WHERE r.name IN ('SUPER_ADMIN', 'ADMIN', 'HEAD_TEACHER', 'DEPUTY_HEAD')
  AND p.name IN ('departments:view', 'departments:manage')
ON CONFLICT DO NOTHING;

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r, permissions p
WHERE r.name IN ('TEACHER', 'CLASS_TEACHER')
  AND p.name = 'departments:view'
ON CONFLICT DO NOTHING;

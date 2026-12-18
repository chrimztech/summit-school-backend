-- V15 granted library/transport/health/inventory only to the admin tier, which left the
-- specialist system roles (LIBRARIAN, STORE_OFFICER, TRANSPORT_OFFICER, NURSE) with no
-- access to the very module they exist for: the sidebar is permission-driven, so those users
-- logged in to a dashboard with no module of their own. This grants each one its module,
-- plus pupils:view where the page needs a pupil picker (library loans, clinic records,
-- transport assignments, uniform sales). Admins can still edit these under Roles & Permissions.

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r, permissions p
WHERE (r.name = 'LIBRARIAN'         AND p.name IN ('library:view','library:manage','pupils:view'))
   OR (r.name = 'NURSE'             AND p.name IN ('health:manage','pupils:view'))
   OR (r.name = 'TRANSPORT_OFFICER' AND p.name IN ('transport:view','transport:manage','pupils:view'))
   OR (r.name = 'STORE_OFFICER'     AND p.name IN ('inventory:manage','procurement:manage',
                                                   'uniform:view','uniform:manage','pupils:view'))
ON CONFLICT DO NOTHING;

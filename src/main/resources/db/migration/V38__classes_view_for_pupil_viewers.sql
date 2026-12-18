-- Every page that lists pupils also loads the class list (filters, class column, bulk
-- invoicing by class), but classes:view was only granted to teaching/admin roles — so the
-- accountant's Fees page and every non-teaching role's Pupils page showed a permission error.
-- Grant it to every role that can already see pupils. The accountant also needs the staff list
-- to raise payslips on the Payroll page.
INSERT INTO role_permissions (role_id, permission_id)
SELECT DISTINCT rp.role_id, c.id
FROM role_permissions rp
JOIN permissions pv ON pv.id = rp.permission_id AND pv.name = 'pupils:view'
CROSS JOIN permissions c
WHERE c.name = 'classes:view'
ON CONFLICT DO NOTHING;

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r, permissions p
WHERE r.name = 'ACCOUNTANT' AND p.name = 'staff:view'
ON CONFLICT DO NOTHING;

INSERT INTO repair_partner_profile (community_id, account_id, organization, coverage, status)
SELECT p.community_id, p.account_id, '演示社区服务队', '本社区',
  CASE WHEN bool_or(p.active) THEN 'ACTIVE' ELSE 'SUSPENDED' END
FROM repair_partner p GROUP BY p.community_id, p.account_id
ON CONFLICT DO NOTHING;

INSERT INTO repair_partner (community_id, account_id, service_category)
SELECT r.community_id, r.account_id, categories.category
FROM community_role r JOIN community c ON r.community_id = c.id
JOIN portal_account a ON a.id = r.account_id
CROSS JOIN (VALUES ('WATER_DELIVERY'), ('PRIVATE_DRAINAGE')) AS categories(category)
WHERE c.code = 'qinghe' AND r.role = 'PARTNER' AND a.username IN ('worker', 'unassigned')
ON CONFLICT DO NOTHING;

INSERT INTO repair_facility (community_id, code, location, service_category)
SELECT c.id, seed.code, seed.location, seed.category
FROM (VALUES
  ('qinghe', 'QH-1-L2-LAMP', '1 栋 2 楼 · 楼道灯', 'LIGHTING'),
  ('qinghe', 'QH-2-DRAIN', '2 栋一楼 · 公共排水口', 'DRAINAGE'),
  ('qingchuan', 'QC-1-L1-LAMP', '1 栋一楼 · 大厅灯', 'LIGHTING')
) AS seed(community_code, code, location, category)
JOIN community c ON c.code = seed.community_code
ON CONFLICT DO NOTHING;

INSERT INTO repair_partner (community_id, account_id, service_category, active)
SELECT c.id, a.id, seed.category, seed.active
FROM (VALUES
  ('worker', 'LIGHTING', true), ('worker', 'DRAINAGE', true),
  ('unassigned', 'LIGHTING', true), ('multi', 'LIGHTING', false)
) AS seed(username, category, active)
JOIN portal_account a ON a.username = seed.username
JOIN community c ON c.code = 'qinghe'
ON CONFLICT DO NOTHING;

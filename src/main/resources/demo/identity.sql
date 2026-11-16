INSERT INTO community (code, name) VALUES ('qinghe', '青禾社区'), ('qingchuan', '晴川社区');

INSERT INTO community_role (account_id, community_id, role)
SELECT a.id, c.id, seed.role
FROM (VALUES
  ('resident', 'qinghe', 'RESIDENT'), ('family', 'qinghe', 'RESIDENT'),
  ('viewer', 'qinghe', 'RESIDENT'), ('outsider', 'qingchuan', 'RESIDENT'),
  ('admin', 'qinghe', 'ADMIN'), ('worker', 'qinghe', 'PARTNER'),
  ('unassigned', 'qinghe', 'PARTNER'), ('multi', 'qinghe', 'RESIDENT'),
  ('multi', 'qinghe', 'PARTNER'), ('restaurant', 'qinghe', 'RESTAURANT'),
  ('courier', 'qinghe', 'COURIER'), ('carer', 'qinghe', 'CARER')
) AS seed(username, community_code, role)
JOIN portal_account a ON a.username = seed.username
JOIN community c ON c.code = seed.community_code;

INSERT INTO household (community_id, owner_account_id, name)
SELECT c.id, a.id, '青禾演示家庭' FROM community c, portal_account a
WHERE c.code = 'qinghe' AND a.username = 'resident';

INSERT INTO household_link (household_id, account_id, relationship)
SELECT h.id, a.id, '虚拟家属' FROM household h, portal_account a
WHERE h.name = '青禾演示家庭' AND a.username IN ('family', 'viewer');

INSERT INTO household_item (household_id, kind, name, notes, preferences, restrictions, address, contact)
SELECT h.id, seed.kind, seed.name, seed.notes, seed.preferences, seed.restrictions, seed.address, seed.contact
FROM household h, (VALUES
  ('MEMBER', '王阿姨', '长者', '软饭', '少盐', '演示地址 1 栋 101', ''),
  ('MEMBER', '小宇', '儿童', '胡萝卜', '忌花生', '演示地址 1 栋 102', ''),
  ('PET', '豆包', '猫，添粮和换水', '', '', '', ''),
  ('CONTACT', '郭家属', '备用联系人', '', '', '', '演示号码 0100')
) AS seed(kind, name, notes, preferences, restrictions, address, contact)
WHERE h.name = '青禾演示家庭';

INSERT INTO utility_account (community_id, kind, account_number, address)
SELECT c.id, seed.kind, seed.account_number, '演示地址 1 栋 101'
FROM community c, (VALUES ('WATER', 'DEMO-W-001'), ('ELECTRICITY', 'DEMO-E-001'))
  AS seed(kind, account_number)
WHERE c.code = 'qinghe';

INSERT INTO household_utility (household_id, utility_account_id)
SELECT h.id, u.id FROM household h JOIN utility_account u ON h.community_id = u.community_id
WHERE h.name = '青禾演示家庭' AND u.account_number IN ('DEMO-W-001', 'DEMO-E-001');

INSERT INTO family_grant (household_id, grantee_account_id, item_id, area, action, granted_by)
SELECT h.id, a.id, i.id, 'MEAL', seed.action, h.owner_account_id
FROM household h
JOIN household_item i ON i.household_id = h.id AND i.name = '王阿姨'
CROSS JOIN (VALUES ('family', 'VIEW_RECORD'), ('family', 'CREATE_SERVICE'),
  ('family', 'RECEIVE_ALERT'), ('viewer', 'VIEW_RECORD')) AS seed(username, action)
JOIN portal_account a ON a.username = seed.username
WHERE h.name = '青禾演示家庭';

INSERT INTO family_grant (household_id, grantee_account_id, utility_account_id, area, action, granted_by)
SELECT h.id, a.id, u.id, 'UTILITY', seed.action, h.owner_account_id
FROM household h
JOIN household_utility l ON h.id = l.household_id
JOIN utility_account u ON u.id = l.utility_account_id AND u.account_number = 'DEMO-W-001'
JOIN portal_account a ON a.username = 'family'
CROSS JOIN (VALUES ('VIEW_BILL'), ('RECEIVE_BILL'), ('PAYMENT_FEEDBACK')) AS seed(action)
WHERE h.name = '青禾演示家庭';

INSERT INTO community_role (account_id, community_id, role)
SELECT a.id, c.id, 'COURIER' FROM portal_account a, community c
WHERE a.username = 'courier_backup' AND c.code = 'qinghe'
ON CONFLICT DO NOTHING;

INSERT INTO meal_restaurant (community_id, name, address)
SELECT id, '青禾社区食堂（演示）', '青禾社区服务中心一楼东侧（虚拟地址）'
FROM community WHERE code = 'qinghe';

INSERT INTO meal_restaurant_staff (restaurant_id, account_id)
SELECT r.id, a.id FROM meal_restaurant r, portal_account a
WHERE r.name = '青禾社区食堂（演示）' AND a.username = 'restaurant';

INSERT INTO meal_dish (restaurant_id, name, price, ingredients, proof_note, elder_note, child_note,
  elder_recommended, child_recommended)
SELECT r.id, sample.* FROM meal_restaurant r CROSS JOIN (VALUES
  ('南瓜鸡丝软饭', 18.00, '大米、南瓜、鸡胸肉、盐', '虚拟供货与到货验收图，仅演示。',
    '可选软饭，偏好少盐请在档案中注明。', '鸡肉已去骨，食用前请核对个人忌口。', true, false),
  ('胡萝卜牛肉饭', 22.00, '大米、胡萝卜、牛肉、菜籽油', '虚拟供货与到货验收图，仅演示。',
    '可选软烂规格，按个人咀嚼能力选择。', '胡萝卜切小块，请核对个人忌口。', false, true)
) AS sample(name, price, ingredients, proof_note, elder_note, child_note, elder_recommended, child_recommended)
WHERE r.name = '青禾社区食堂（演示）';

INSERT INTO meal_variant (dish_id, portion, texture)
SELECT d.id, sample.portion, sample.texture FROM meal_dish d JOIN (VALUES
  ('南瓜鸡丝软饭', '普通份 300 克', '软'), ('南瓜鸡丝软饭', '加量份 420 克', '普通'),
  ('胡萝卜牛肉饭', '小份 240 克', '软烂'), ('胡萝卜牛肉饭', '普通份 330 克', '普通')
) AS sample(dish, portion, texture) ON sample.dish = d.name
JOIN meal_restaurant r ON r.id = d.restaurant_id AND r.name = '青禾社区食堂（演示）';

INSERT INTO meal_slot (restaurant_id, service_date, start_time, end_time, is_open)
SELECT r.id, timezone('Asia/Singapore', CURRENT_TIMESTAMP)::date + days.n, shifts.starts, shifts.ends, shifts.open
FROM meal_restaurant r CROSS JOIN generate_series(1, 14) AS days(n)
CROSS JOIN (VALUES (TIME '11:30', TIME '12:30', true), (TIME '17:30', TIME '18:30', false))
  AS shifts(starts, ends, open)
WHERE r.name = '青禾社区食堂（演示）';

INSERT INTO meal_supply (slot_id, variant_id, status)
SELECT s.id, v.id, CASE WHEN v.portion = '加量份 420 克' THEN 'SOLD_OUT'
  WHEN v.portion = '普通份 330 克' THEN 'UNAVAILABLE' ELSE 'AVAILABLE' END
FROM meal_slot s JOIN meal_dish d ON d.restaurant_id = s.restaurant_id
JOIN meal_variant v ON v.dish_id = d.id
JOIN meal_restaurant r ON r.id = s.restaurant_id
WHERE r.name = '青禾社区食堂（演示）' AND s.is_open;

INSERT INTO family_grant (household_id, grantee_account_id, item_id, area, action, granted_by)
SELECT h.id, a.id, i.id, 'MEAL', g.action, h.owner_account_id
FROM household h JOIN household_item i ON i.household_id = h.id
JOIN portal_account a ON a.username = 'family'
JOIN household_link l ON l.household_id = h.id AND l.account_id = a.id
CROSS JOIN (VALUES ('CREATE_SERVICE'), ('VIEW_RECORD'), ('CONFIRM')) AS g(action)
WHERE h.name = '青禾演示家庭' AND i.kind = 'MEMBER' AND i.name IN ('王阿姨', '小宇')
  AND NOT EXISTS (SELECT 1 FROM family_grant existing
    WHERE existing.household_id = h.id AND existing.item_id = i.id
      AND existing.grantee_account_id = a.id AND existing.area = 'MEAL' AND existing.action = g.action)
ON CONFLICT DO NOTHING;

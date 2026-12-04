-- 邻里互助发布时补充联系人姓名与联系电话，方便认领人线下对接
ALTER TABLE mutual_task
  ADD COLUMN contact_name varchar(60) NOT NULL DEFAULT '',
  ADD COLUMN contact_phone varchar(40) NOT NULL DEFAULT '';

UPDATE mutual_task t
SET contact_name = COALESCE(NULLIF(btrim(a.display_name), ''), a.username),
    contact_phone = COALESCE(
      NULLIF(btrim(a.contact_phone), ''),
      (
        SELECT hi.contact
        FROM household_item hi
        JOIN household h ON h.id = hi.household_id
        WHERE h.community_id = t.community_id
          AND hi.member_account_id = t.author_id
          AND hi.contact <> ''
        ORDER BY hi.id
        LIMIT 1
      ),
      ''
    )
FROM portal_account a
WHERE a.id = t.author_id;

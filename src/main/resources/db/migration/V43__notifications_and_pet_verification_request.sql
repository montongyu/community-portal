CREATE TABLE pet_resident_verification_request (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  community_id bigint NOT NULL REFERENCES community,
  account_id bigint NOT NULL REFERENCES portal_account,
  note varchar(500) NOT NULL DEFAULT '',
  status varchar(12) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED')),
  submitted_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  reviewed_by bigint REFERENCES portal_account,
  reviewed_at timestamptz,
  review_note varchar(350),
  CHECK ((status = 'PENDING' AND num_nonnulls(reviewed_by, reviewed_at, review_note) = 0)
    OR (status <> 'PENDING' AND num_nonnulls(reviewed_by, reviewed_at, review_note) = 3)),
  CHECK (status <> 'REJECTED' OR btrim(review_note) <> '')
);

CREATE UNIQUE INDEX pet_resident_verification_one_pending
  ON pet_resident_verification_request (community_id, account_id) WHERE status = 'PENDING';
CREATE INDEX pet_resident_verification_req_community
  ON pet_resident_verification_request (community_id, status, id DESC);

CREATE FUNCTION notify_pet_resident_verification() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  IF TG_OP = 'INSERT' THEN
    PERFORM portal_notify(
      NEW.community_id,
      'pet:resident-verify-req:' || NEW.id,
      '新居民宠物发布核验申请待处理',
      '/admin/pet-qualifications',
      'ADMIN'
    );
  ELSIF OLD.status = 'PENDING' AND NEW.status IN ('APPROVED', 'REJECTED') THEN
    PERFORM portal_notify(
      NEW.community_id,
      'pet:resident-verify-res:' || NEW.id,
      CASE NEW.status
        WHEN 'APPROVED' THEN '宠物发布住户核验已通过'
        ELSE '宠物发布住户核验未通过'
      END,
      '/resident/pets/new',
      'RESIDENT',
      NEW.account_id
    );
  END IF;
  RETURN NEW;
END;
$$;

CREATE TRIGGER notify_pet_resident_verification_trigger
  AFTER INSERT OR UPDATE OF status ON pet_resident_verification_request
  FOR EACH ROW EXECUTE FUNCTION notify_pet_resident_verification();

CREATE FUNCTION notify_pet_new_task() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
  pet_label text;
BEGIN
  IF NEW.state = 'OPEN' THEN
    pet_label := CASE NEW.pet_type
      WHEN 'CAT' THEN '猫'
      WHEN 'DOG' THEN '狗'
      ELSE '其他小宠'
    END;
    INSERT INTO portal_message (recipient_id, kind, event_community_id, event_key, event_title, event_url)
    SELECT cr.account_id,
           'BUSINESS_EVENT',
           NEW.community_id,
           'pet:new:' || NEW.id,
           '收到新的宠物照护需求（' || pet_label || '）',
           '/staff/carer/pets/' || NEW.id
    FROM community_role cr
    JOIN portal_account a ON a.id = cr.account_id
    WHERE cr.community_id = NEW.community_id
      AND cr.role = 'CARER'
      AND a.account_status = 'ENABLED'
    ON CONFLICT (event_community_id, event_key, recipient_id) DO NOTHING;
  END IF;
  RETURN NEW;
END;
$$;

CREATE TRIGGER notify_pet_new_task_trigger
  AFTER INSERT ON pet_task
  FOR EACH ROW EXECUTE FUNCTION notify_pet_new_task();

CREATE FUNCTION notify_resident_utility_bill() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
  util utility_account%ROWTYPE;
  kind_label text;
  resident_id bigint;
BEGIN
  SELECT u.* INTO STRICT util
  FROM utility_bill b
  JOIN utility_account u ON u.id = b.utility_account_id
  WHERE b.id = NEW.bill_id;

  kind_label := CASE util.kind WHEN 'WATER' THEN '水费' ELSE '电费' END;
  FOR resident_id IN
    SELECT DISTINCT acc_id FROM (
      SELECT h.owner_account_id AS acc_id
      FROM household_utility hu
      JOIN household h ON h.id = hu.household_id
      WHERE hu.utility_account_id = util.id
        AND h.community_id = util.community_id
        AND h.archived_at IS NULL
      UNION ALL
      SELECT g.grantee_account_id AS acc_id
      FROM household_utility hu
      JOIN household h ON h.id = hu.household_id
      JOIN family_grant g ON g.household_id = h.id AND g.utility_account_id = util.id
      JOIN household_link hl ON hl.household_id = h.id AND hl.account_id = g.grantee_account_id
        AND hl.removed_at IS NULL
      WHERE hu.utility_account_id = util.id
        AND h.community_id = util.community_id
        AND h.archived_at IS NULL
        AND g.area = 'UTILITY'
        AND g.action IN ('RECEIVE_BILL', 'VIEW_BILL')
        AND g.revoked_at IS NULL
    ) recipients
  LOOP
    PERFORM portal_notify(
      util.community_id,
      'bill:version:' || NEW.bill_id || ':' || NEW.version_no,
      CASE WHEN NEW.version_no = 1 THEN kind_label || '账单已发布' ELSE kind_label || '账单已更正' END,
      '/resident/bills/' || NEW.bill_id,
      'RESIDENT',
      resident_id
    );
  END LOOP;
  RETURN NEW;
END;
$$;

CREATE TRIGGER notify_resident_utility_bill_trigger
  AFTER INSERT ON utility_bill_version
  FOR EACH ROW EXECUTE FUNCTION notify_resident_utility_bill();

CREATE FUNCTION notify_resident_utility_payment() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
  util utility_account%ROWTYPE;
  kind_label text;
  resident_id bigint;
  event_key text;
  title text;
BEGIN
  SELECT u.* INTO STRICT util
  FROM utility_bill b
  JOIN utility_account u ON u.id = b.utility_account_id
  WHERE b.id = NEW.bill_id;

  kind_label := CASE util.kind WHEN 'WATER' THEN '水费' ELSE '电费' END;
  IF TG_OP = 'INSERT' AND NEW.decision IS NULL THEN
    event_key := 'payment:resident-submitted:' || NEW.id;
    title := kind_label || '缴费反馈已提交，等待社区核对';
  ELSIF TG_OP = 'UPDATE' AND OLD.decision IS NULL AND NEW.decision IS NOT NULL THEN
    event_key := 'payment:reviewed:' || NEW.id;
    title := CASE NEW.decision
      WHEN 'CONFIRMED' THEN kind_label || '缴费反馈已确认'
      ELSE kind_label || '缴费反馈已退回'
    END;
  ELSE
    RETURN NEW;
  END IF;

  FOR resident_id IN
    SELECT DISTINCT acc_id FROM (
      SELECT NEW.submitted_by AS acc_id
      UNION ALL
      SELECT h.owner_account_id AS acc_id
      FROM household_utility hu
      JOIN household h ON h.id = hu.household_id
      WHERE hu.utility_account_id = util.id
        AND h.community_id = util.community_id
        AND h.archived_at IS NULL
      UNION ALL
      SELECT g.grantee_account_id AS acc_id
      FROM household_utility hu
      JOIN household h ON h.id = hu.household_id
      JOIN family_grant g ON g.household_id = h.id AND g.utility_account_id = util.id
      JOIN household_link hl ON hl.household_id = h.id AND hl.account_id = g.grantee_account_id
        AND hl.removed_at IS NULL
      WHERE hu.utility_account_id = util.id
        AND h.community_id = util.community_id
        AND h.archived_at IS NULL
        AND g.area = 'UTILITY'
        AND g.action IN ('RECEIVE_BILL', 'VIEW_BILL')
        AND g.revoked_at IS NULL
    ) recipients
  LOOP
    PERFORM portal_notify(
      util.community_id,
      event_key,
      title,
      '/resident/bills/' || NEW.bill_id,
      'RESIDENT',
      resident_id
    );
  END LOOP;
  RETURN NEW;
END;
$$;

CREATE TRIGGER notify_resident_utility_payment_trigger
  AFTER INSERT OR UPDATE OF decision ON utility_payment_feedback
  FOR EACH ROW EXECUTE FUNCTION notify_resident_utility_payment();

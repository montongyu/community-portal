-- Each business write and inbox insert share the same transaction. Event keys are
-- based on persisted business identifiers or on a distinct state transition.
CREATE FUNCTION portal_notify(community_key bigint, event_key text, title text, url text,
  recipient_role text, account_key bigint DEFAULT NULL) RETURNS void LANGUAGE sql AS $$
  INSERT INTO portal_message (recipient_id,kind,event_community_id,event_key,event_title,event_url)
  SELECT cr.account_id,'BUSINESS_EVENT',community_key,event_key,title,url
  FROM community_role cr JOIN portal_account a ON a.id = cr.account_id
  WHERE cr.community_id = community_key AND cr.role = recipient_role AND a.account_status = 'ENABLED'
    AND (cr.account_id = account_key OR (account_key IS NULL AND recipient_role = 'ADMIN'))
  ON CONFLICT (event_community_id,event_key,recipient_id) DO NOTHING;
$$;

CREATE FUNCTION notify_review_work() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
  post square_post%ROWTYPE;
  community_key bigint;
  key text;
BEGIN
  IF TG_TABLE_NAME = 'community_role' THEN
    IF EXISTS (SELECT 1 FROM portal_account WHERE id = NEW.account_id AND account_status = 'PENDING') THEN
      PERFORM portal_notify(NEW.community_id,'registration:' || NEW.account_id,
        '新账号申请待审核','/admin/registrations','ADMIN');
    END IF;
  ELSIF TG_TABLE_NAME = 'square_post_version' THEN
    SELECT * INTO STRICT post FROM square_post WHERE id = NEW.post_id;
    key := 'post:' || NEW.post_id || ':' || NEW.version || ':' || NEW.status;
    IF TG_OP = 'INSERT' AND NEW.status = 'PENDING' THEN
      PERFORM portal_notify(post.community_id,key,'新帖子待审核',
        '/admin/square/reviews/' || NEW.post_id || '?version=' || NEW.version,'ADMIN');
    ELSIF TG_OP = 'UPDATE' AND OLD.status <> NEW.status AND NEW.status IN ('APPROVED','REJECTED') THEN
      PERFORM portal_notify(post.community_id,key,
        CASE NEW.status WHEN 'APPROVED' THEN '帖子审核通过' ELSE '帖子审核未通过' END,
        '/resident/square/mine','RESIDENT',post.author_id);
    END IF;
  ELSIF TG_TABLE_NAME = 'utility_payment_feedback' THEN
    SELECT u.community_id INTO STRICT community_key
    FROM utility_bill b JOIN utility_account u ON u.id = b.utility_account_id WHERE b.id = NEW.bill_id;
    IF TG_OP = 'INSERT' AND NEW.decision IS NULL THEN
      PERFORM portal_notify(community_key,'payment:submitted:' || NEW.id,
        '新缴费反馈待核对','/admin/bills/' || NEW.bill_id,'ADMIN');
    ELSIF TG_OP = 'UPDATE' AND OLD.decision IS NULL AND NEW.decision IS NOT NULL THEN
      PERFORM portal_notify(community_key,'payment:reviewed:' || NEW.id,
        CASE NEW.decision WHEN 'CONFIRMED' THEN '缴费反馈已确认' ELSE '缴费反馈已退回' END,
        '/resident/bills/' || NEW.bill_id,'RESIDENT',NEW.submitted_by);
    END IF;
  ELSIF TG_TABLE_NAME = 'utility_link_request' THEN
    IF TG_OP = 'INSERT' THEN
      PERFORM portal_notify(NEW.community_id,'utility-link:submitted:' || NEW.id,
        '新水电户号关联申请待审核','/admin/utility-links/requests/' || NEW.id,'ADMIN');
    ELSIF OLD.status = 'PENDING' AND NEW.status <> OLD.status THEN
      PERFORM portal_notify(NEW.community_id,'utility-link:reviewed:' || NEW.id,
        CASE NEW.status WHEN 'APPROVED' THEN '水电户号关联申请已批准' ELSE '水电户号关联申请已驳回' END,
        '/resident/bills/link-requests/' || NEW.id,'RESIDENT',NEW.requester_id);
    END IF;
  ELSIF TG_TABLE_NAME = 'pet_qualification' THEN
    IF NEW.status = 'PENDING' AND (TG_OP = 'INSERT' OR OLD.status <> NEW.status) THEN
      PERFORM portal_notify(NEW.community_id,concat('qualification:',NEW.account_id,':',NEW.pet_type,':',txid_current()),
        '新照护接单资格申请待审核',
        '/admin/pet-qualifications#qualification-' || NEW.account_id || '-' || NEW.pet_type,'ADMIN');
    END IF;
  ELSIF TG_TABLE_NAME = 'pet_qualification_review' THEN
    SELECT q.community_id INTO community_key FROM pet_qualification q
    JOIN community_role reviewer ON reviewer.community_id = q.community_id
      AND reviewer.account_id = NEW.reviewed_by AND reviewer.role = 'ADMIN'
    WHERE q.account_id = NEW.account_id AND q.pet_type = NEW.pet_type;
    PERFORM portal_notify(community_key,'qualification-review:' || NEW.id,
      CASE NEW.result WHEN 'APPROVED' THEN '照护接单资格已批准' ELSE '照护接单资格已驳回' END,
      '/staff/carer/qualification#qualification-' || NEW.pet_type,'CARER',NEW.account_id);
  END IF;
  RETURN NEW;
END;
$$;

CREATE TRIGGER notify_registration AFTER INSERT ON community_role FOR EACH ROW EXECUTE FUNCTION notify_review_work();
CREATE TRIGGER notify_post_review AFTER INSERT OR UPDATE OF status ON square_post_version
  FOR EACH ROW EXECUTE FUNCTION notify_review_work();
CREATE TRIGGER notify_payment_review AFTER INSERT OR UPDATE OF decision ON utility_payment_feedback
  FOR EACH ROW EXECUTE FUNCTION notify_review_work();
CREATE TRIGGER notify_utility_link_review AFTER INSERT OR UPDATE OF status ON utility_link_request
  FOR EACH ROW EXECUTE FUNCTION notify_review_work();
CREATE TRIGGER notify_qualification AFTER INSERT OR UPDATE OF status ON pet_qualification
  FOR EACH ROW EXECUTE FUNCTION notify_review_work();
CREATE TRIGGER notify_qualification_result AFTER INSERT ON pet_qualification_review
  FOR EACH ROW EXECUTE FUNCTION notify_review_work();

CREATE FUNCTION notify_repair_work() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
  work repair_order%ROWTYPE;
  resident_url text;
BEGIN
  IF TG_TABLE_NAME = 'repair_order' THEN
    PERFORM portal_notify(NEW.community_id,'repair:new:' || NEW.id,
      '新报修或便民工单待受理','/admin/repairs/' || NEW.id,'ADMIN');
    RETURN NEW;
  END IF;

  SELECT * INTO STRICT work FROM repair_order WHERE id = NEW.order_id;
  resident_url := '/resident/repairs/' || work.id ||
    CASE WHEN work.service_category IN ('LIGHTING','DRAINAGE') THEN '/public' ELSE '' END;
  IF TG_TABLE_NAME = 'repair_assignment' THEN
    PERFORM portal_notify(work.community_id,'repair:assignment:' || NEW.id,
      '收到新的社区派单','/partner/repairs/' || work.id,'PARTNER',NEW.assignee_id);
  ELSIF TG_TABLE_NAME = 'repair_quote' THEN
    IF OLD.decision IS NULL AND NEW.decision IS NOT NULL THEN
      PERFORM portal_notify(work.community_id,'repair:quote-review:' || NEW.id,
        '工单报价已有处理结果','/partner/repairs/' || work.id,'PARTNER',work.assignee_account_id);
    END IF;
  ELSIF NEW.from_status IS DISTINCT FROM NEW.to_status AND NEW.to_status <> 'SUBMITTED' THEN
    PERFORM portal_notify(work.community_id,'repair:progress:' || NEW.id,
      CASE NEW.to_status WHEN 'ACCEPTED' THEN '工单已受理' WHEN 'ASSIGNED' THEN '工单已派单'
        WHEN 'AWAITING_INSPECTION' THEN '工单待验收' WHEN 'COMPLETED' THEN '工单已验收'
        ELSE '工单进度有更新' END,resident_url,'RESIDENT',work.reporter_account_id);
    IF NEW.to_status = 'AWAITING_INSPECTION' AND work.service_category IN ('LIGHTING','DRAINAGE') THEN
      PERFORM portal_notify(work.community_id,'repair:inspect:' || NEW.id,
        '公共工单待验收','/admin/repairs/' || work.id,'ADMIN');
    END IF;
  END IF;
  RETURN NEW;
END;
$$;

CREATE TRIGGER notify_repair_submission AFTER INSERT ON repair_order
  FOR EACH ROW EXECUTE FUNCTION notify_repair_work();
CREATE TRIGGER notify_repair_progress AFTER INSERT ON repair_event
  FOR EACH ROW EXECUTE FUNCTION notify_repair_work();
CREATE TRIGGER notify_partner_assignment AFTER INSERT ON repair_assignment
  FOR EACH ROW EXECUTE FUNCTION notify_repair_work();
CREATE TRIGGER notify_partner_quote AFTER UPDATE OF decision ON repair_quote
  FOR EACH ROW EXECUTE FUNCTION notify_repair_work();

CREATE FUNCTION notify_meal_work() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
  kitchen bigint;
  resident bigint;
  key text;
  status_title text;
  time_changed boolean;
BEGIN
  IF TG_OP = 'INSERT' OR OLD.status IS DISTINCT FROM NEW.status
      OR (OLD.service_date,OLD.start_time,OLD.end_time,OLD.courier_account_id)
        IS DISTINCT FROM (NEW.service_date,NEW.start_time,NEW.end_time,NEW.courier_account_id) THEN
    key := concat('meal:',NEW.id,':',txid_current(),':',NEW.status,':',NEW.service_date,':',
      NEW.start_time,':',NEW.end_time,':',NEW.courier_account_id);
    IF TG_OP = 'INSERT' OR NEW.status = 'CANCELLED'
        OR (OLD.service_date,OLD.start_time,OLD.end_time) IS DISTINCT FROM (NEW.service_date,NEW.start_time,NEW.end_time) THEN
      FOR kitchen IN SELECT account_id FROM meal_restaurant_staff WHERE restaurant_id = NEW.restaurant_id LOOP
        PERFORM portal_notify(NEW.community_id,key,
          CASE WHEN TG_OP = 'INSERT' THEN '收到新的助餐订单' WHEN NEW.status = 'CANCELLED' THEN '助餐订单已取消'
            ELSE '助餐订单预约时间有变' END,
          '/staff/restaurant/meals/orders/' || NEW.id,'RESTAURANT',kitchen);
      END LOOP;
    END IF;
    IF TG_OP = 'UPDATE' THEN
      time_changed := (OLD.service_date,OLD.start_time,OLD.end_time)
        IS DISTINCT FROM (NEW.service_date,NEW.start_time,NEW.end_time);
      IF OLD.courier_account_id IS DISTINCT FROM NEW.courier_account_id THEN
        PERFORM portal_notify(NEW.community_id,key || ':old','配送分配已变更',
          '/staff/courier/meals/orders','COURIER',OLD.courier_account_id);
        PERFORM portal_notify(NEW.community_id,key || ':new','收到新的配送任务',
          '/staff/courier/meals/orders/' || NEW.id,'COURIER',NEW.courier_account_id);
      ELSIF (NEW.status = 'CANCELLED' AND OLD.status <> NEW.status) OR time_changed THEN
        PERFORM portal_notify(NEW.community_id,key,
          CASE WHEN NEW.status = 'CANCELLED' THEN '配送任务已取消' ELSE '配送任务预约时间有变' END,
          '/staff/courier/meals/orders/' || NEW.id,'COURIER',NEW.courier_account_id);
      END IF;
      IF OLD.status <> NEW.status OR time_changed THEN
        status_title := CASE NEW.status WHEN 'ACCEPTED' THEN '助餐订单已接单'
          WHEN 'COOKING' THEN '助餐订单制作中' WHEN 'READY' THEN '助餐订单制作完成'
          WHEN 'ARRIVED' THEN '到店已确认，订单已完成' WHEN 'PICKED_UP' THEN '配送员已取餐'
          WHEN 'IN_TRANSIT' THEN '助餐订单配送中' WHEN 'DELIVERED' THEN '助餐订单已送达'
          WHEN 'CANCELLED' THEN '助餐订单已取消' ELSE '助餐订单进度有更新' END;
        IF time_changed AND OLD.status = NEW.status THEN status_title := '助餐预约时间有变'; END IF;
        FOR resident IN
          SELECT NEW.created_by
          UNION SELECT owner_account_id FROM household WHERE id = NEW.household_id
          UNION SELECT grantee_account_id FROM family_grant WHERE household_id = NEW.household_id
            AND item_id = NEW.diner_id AND area = 'MEAL' AND action = 'RECEIVE_ALERT' AND revoked_at IS NULL
        LOOP
          PERFORM portal_notify(NEW.community_id,key,status_title,
            '/resident/meals/orders/' || NEW.id,'RESIDENT',resident);
        END LOOP;
      END IF;
    END IF;
  END IF;
  RETURN NEW;
END;
$$;

CREATE TRIGGER notify_meal AFTER INSERT OR UPDATE OF status,courier_account_id,service_date,start_time,end_time
  ON meal_order FOR EACH ROW EXECUTE FUNCTION notify_meal_work();

CREATE FUNCTION notify_pet_work() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
  task pet_task%ROWTYPE;
  carer bigint;
  key text;
  carer_url text;
  resident_url text;
BEGIN
  IF TG_TABLE_NAME = 'pet_task' THEN
    task := NEW;
  ELSE
    SELECT * INTO STRICT task FROM pet_task WHERE id = NEW.task_id;
  END IF;
  carer_url := '/staff/carer/pets/' || task.id;
  resident_url := '/resident/pets/' || task.id;

  IF TG_TABLE_NAME = 'pet_event' THEN
    IF NEW.note = '提交照护申请。' THEN
      PERFORM portal_notify(task.community_id,'pet:application:' || NEW.id,
        '收到新的照护申请',resident_url,'RESIDENT',task.publisher_id);
    END IF;
  ELSIF TG_TABLE_NAME = 'pet_dispatch_refusal' THEN
    IF TG_OP = 'INSERT' THEN
      PERFORM portal_notify(task.community_id,'pet:refusal:' || NEW.id,'照护者申请拒绝派单',
        '/admin/pet-refusals#refusal-' || NEW.id,'ADMIN');
      PERFORM portal_notify(task.community_id,'pet:refusal:' || NEW.id,'照护者已提交拒绝派单申请',
        resident_url || '#dispatch-refusal','RESIDENT',task.publisher_id);
    ELSIF OLD.decision IS NULL AND NEW.decision IS NOT NULL THEN
      PERFORM portal_notify(task.community_id,'pet:refusal-result:' || NEW.id,'拒绝派单申请已有处理结果',
        carer_url || '#dispatch-refusal','CARER',NEW.carer_id);
      PERFORM portal_notify(task.community_id,'pet:refusal-result:' || NEW.id,'拒绝派单申请已有处理结果',
        resident_url || '#dispatch-refusal','RESIDENT',task.publisher_id);
    END IF;
  ELSIF TG_TABLE_NAME = 'pet_task' THEN
    SELECT carer_id INTO carer FROM pet_application WHERE id = task.selected_id;
    IF OLD.state = 'OPEN' AND NEW.state = 'CONFIRMED' THEN
      PERFORM portal_notify(task.community_id,'pet:accepted:' || NEW.selected_id,
        '雇主已同意你的照护申请',carer_url,'CARER',carer);
    ELSIF OLD.state <> NEW.state THEN
      key := 'pet:state:' || task.id || ':' || NEW.state;
      IF NEW.state = 'TERMINATED' THEN
        PERFORM portal_notify(task.community_id,key,'照护预约已取消',carer_url,'CARER',carer);
      ELSIF NEW.state IN ('ARRIVED','LEFT') THEN
        PERFORM portal_notify(task.community_id,key,
          CASE NEW.state WHEN 'ARRIVED' THEN '照护者已登记到达' ELSE '照护者已提交回执' END,
          resident_url,'RESIDENT',task.publisher_id);
      ELSIF NEW.state = 'VERIFIED' THEN
        PERFORM portal_notify(task.community_id,key,'雇主已验收照护预约',carer_url,'CARER',carer);
      END IF;
    END IF;
  END IF;
  RETURN NEW;
END;
$$;

CREATE TRIGGER notify_pet_application AFTER INSERT ON pet_event
  FOR EACH ROW EXECUTE FUNCTION notify_pet_work();
CREATE TRIGGER notify_pet_state AFTER UPDATE OF state ON pet_task
  FOR EACH ROW EXECUTE FUNCTION notify_pet_work();
CREATE TRIGGER notify_pet_refusal AFTER INSERT OR UPDATE OF decision ON pet_dispatch_refusal
  FOR EACH ROW EXECUTE FUNCTION notify_pet_work();

CREATE FUNCTION notify_recurring_staff() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
  occurrence recurring_occurrence%ROWTYPE;
  restaurant bigint;
  community_key bigint;
  kitchen bigint;
  carer bigint;
BEGIN
  IF NEW.decision <> 'PENDING' THEN RETURN NEW; END IF;
  SELECT * INTO STRICT occurrence FROM recurring_occurrence WHERE id = NEW.occurrence_id;
  IF occurrence.meal_order_id IS NOT NULL THEN
    SELECT m.restaurant_id,m.community_id INTO restaurant,community_key FROM meal_order m
      WHERE id = occurrence.meal_order_id;
    FOR kitchen IN SELECT account_id FROM meal_restaurant_staff WHERE restaurant_id = restaurant LOOP
      PERFORM portal_notify(community_key,'meal:change-request:' || NEW.id,'周期订单变更待处理',
        '/staff/restaurant/plan-changes?mealOrderId=' || occurrence.meal_order_id,'RESTAURANT',kitchen);
    END LOOP;
  ELSIF occurrence.pet_task_id IS NOT NULL THEN
    SELECT t.community_id,a.carer_id INTO community_key,carer FROM pet_task t
      JOIN pet_agreement a ON a.task_id = t.id WHERE t.id = occurrence.pet_task_id;
    PERFORM portal_notify(community_key,'pet:change-request:' || NEW.id,'周期照护变更待处理',
      '/staff/carer/plan-changes','CARER',carer);
  END IF;
  RETURN NEW;
END;
$$;

CREATE TRIGGER notify_recurring_request AFTER INSERT ON recurring_change
  FOR EACH ROW EXECUTE FUNCTION notify_recurring_staff();

CREATE FUNCTION notify_meal_substitution_result() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
  work meal_order%ROWTYPE;
  kitchen bigint;
BEGIN
  IF OLD.decision = 'PENDING' AND NEW.decision IN ('ACCEPTED','REJECTED') THEN
    SELECT * INTO STRICT work FROM meal_order WHERE id = NEW.order_id;
    FOR kitchen IN SELECT account_id FROM meal_restaurant_staff WHERE restaurant_id = work.restaurant_id LOOP
      PERFORM portal_notify(work.community_id,'meal:substitution-result:' || NEW.id,'菜品替换已有处理结果',
        '/staff/restaurant/meals/orders/' || work.id,'RESTAURANT',kitchen);
    END LOOP;
  END IF;
  RETURN NEW;
END;
$$;

CREATE TRIGGER notify_meal_substitution_decision AFTER UPDATE OF decision ON meal_substitution
  FOR EACH ROW EXECUTE FUNCTION notify_meal_substitution_result();

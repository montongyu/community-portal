-- 照护申请增加“雇主未同意”标记：同意某条申请后其余申请自动置为未同意，
-- 雇主也可主动拒绝单条申请；两种情形均记录时间并据此展示状态。
ALTER TABLE pet_application ADD COLUMN owner_declined_at timestamptz;

-- 照护预约确认通知统一使用敬称。
CREATE OR REPLACE FUNCTION notify_pet_work() RETURNS trigger LANGUAGE plpgsql AS $$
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
        '雇主已同意您的照护申请',carer_url,'CARER',carer);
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

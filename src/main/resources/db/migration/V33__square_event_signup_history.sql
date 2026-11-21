CREATE TABLE square_event_signup_history (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  event_id bigint NOT NULL,
  resident_id bigint NOT NULL,
  action varchar(12) NOT NULL CHECK (action IN ('JOINED', 'WITHDRAWN')),
  occurred_at timestamptz NOT NULL,
  FOREIGN KEY (event_id, resident_id) REFERENCES square_event_signup (event_id, resident_id)
);
CREATE INDEX square_event_signup_history_event ON square_event_signup_history (event_id, occurred_at, id);

INSERT INTO square_event_signup_history (event_id, resident_id, action, occurred_at)
SELECT event_id, resident_id, 'JOINED', signed_at FROM square_event_signup
UNION ALL
SELECT event_id, resident_id, 'WITHDRAWN', withdrawn_at FROM square_event_signup WHERE withdrawn_at IS NOT NULL;

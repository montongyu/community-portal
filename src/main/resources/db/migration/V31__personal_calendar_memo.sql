CREATE TABLE calendar_memo (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  account_id bigint NOT NULL REFERENCES portal_account(id),
  memo_date date NOT NULL CHECK (memo_date BETWEEN DATE '0001-01-01' AND DATE '9999-12-31'),
  title varchar(100) NOT NULL CHECK (btrim(title) <> ''),
  body varchar(2000) NOT NULL DEFAULT ''
);

CREATE INDEX calendar_memo_account_date ON calendar_memo (account_id, memo_date, id);

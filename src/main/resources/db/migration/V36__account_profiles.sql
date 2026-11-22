ALTER TABLE portal_account
  ADD COLUMN contact_phone varchar(32),
  ADD COLUMN contact_email varchar(254),
  ADD COLUMN credential_version bigint NOT NULL DEFAULT 0;

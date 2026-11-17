ALTER TABLE portal_account
  ADD COLUMN appearance_mode varchar(8) NOT NULL DEFAULT 'LIGHT'
    CHECK (appearance_mode IN ('LIGHT', 'DARK', 'SYSTEM')),
  ADD COLUMN theme_hue smallint CHECK (theme_hue BETWEEN 0 AND 360),
  ADD COLUMN avatar_id varchar(12) NOT NULL DEFAULT 'initial'
    CHECK (avatar_id IN ('initial', 'mountain', 'moon', 'flower', 'book', 'cloud', 'cat'));

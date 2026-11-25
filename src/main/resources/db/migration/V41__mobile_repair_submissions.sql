CREATE TABLE mobile_repair_submission (
    community_id bigint NOT NULL REFERENCES community(id),
    account_id bigint NOT NULL REFERENCES portal_account(id),
    submission_id uuid NOT NULL,
    fingerprint bytea NOT NULL,
    order_id bigint UNIQUE REFERENCES repair_order(id),
    PRIMARY KEY (community_id, account_id, submission_id)
);

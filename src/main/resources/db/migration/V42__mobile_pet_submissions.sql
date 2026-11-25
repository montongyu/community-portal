CREATE TABLE mobile_pet_submission (
    community_id bigint NOT NULL REFERENCES community(id),
    account_id bigint NOT NULL REFERENCES portal_account(id),
    request_id uuid NOT NULL,
    action varchar(80) NOT NULL,
    fingerprint bytea NOT NULL,
    task_id bigint REFERENCES pet_task(id),
    PRIMARY KEY (community_id, account_id, request_id)
);

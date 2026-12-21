-- 도구별 마지막 sync 날짜 원장. 한 줄은 사용자·기기·AI Agent 도구 하나의 마지막 sync 날짜다.
-- source_code 는 SyncSource enum 의 코드와 같아야 한다.
CREATE TABLE sync_source_ledger (
    github_id      BIGINT      NOT NULL REFERENCES users (github_id),
    device_id      UUID        NOT NULL,
    source_code    INT         NOT NULL,
    last_sync_date DATE        NOT NULL,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (github_id, device_id, source_code)
);

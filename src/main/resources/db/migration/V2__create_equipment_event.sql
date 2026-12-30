CREATE TABLE equipment_event (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    event_id        VARCHAR(100) NOT NULL,
    equipment_id    BIGINT       NOT NULL REFERENCES equipment (id),
    line_id         VARCHAR(50)  NOT NULL,
    event_type      VARCHAR(30)  NOT NULL,
    reported_status VARCHAR(20),
    occurred_at     TIMESTAMPTZ  NOT NULL,
    received_at     TIMESTAMPTZ  NOT NULL,
    sequence        BIGINT       NOT NULL,
    payload_json    JSONB        NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uk_equipment_event_event_id UNIQUE (event_id),
    CONSTRAINT ck_equipment_event_type CHECK (event_type IN
        ('HEARTBEAT', 'STATUS_CHANGED', 'ALARM_RAISED', 'ALARM_CLEARED', 'METRIC_REPORTED')),
    CONSTRAINT ck_equipment_event_status CHECK (reported_status IN ('RUN', 'IDLE', 'DOWN'))
);

CREATE INDEX ix_equipment_event_timeline ON equipment_event (equipment_id, occurred_at DESC, id DESC);

COMMENT ON COLUMN equipment_event.occurred_at IS '設備宣稱的事件發生時間';
COMMENT ON COLUMN equipment_event.received_at IS '後端實際收到訊息的時間';

-- 無法處理的訊息不能放進 equipment_event（可能沒有 eventId 或設備不存在），另外保存供查詢原因
CREATE TABLE rejected_message (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    topic       VARCHAR(500)  NOT NULL,
    payload     TEXT          NOT NULL,
    reason      VARCHAR(30)   NOT NULL,
    detail      VARCHAR(500)  NOT NULL,
    received_at TIMESTAMPTZ   NOT NULL,
    created_at  TIMESTAMPTZ   NOT NULL DEFAULT now()
);

CREATE INDEX ix_rejected_message_received_at ON rejected_message (received_at DESC);

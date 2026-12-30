-- 判斷事件新舊用：目前狀態所根據的最後一個序號
ALTER TABLE equipment ADD COLUMN last_sequence BIGINT;

-- APPLIED：已用來更新設備狀態；STALE：只留下紀錄，沒有影響設備狀態
ALTER TABLE equipment_event
    ADD COLUMN processing_status VARCHAR(20) NOT NULL DEFAULT 'STALE',
    ADD CONSTRAINT ck_equipment_event_processing CHECK (processing_status IN ('APPLIED', 'STALE'));

CREATE TABLE equipment_status_history (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    equipment_id    BIGINT      NOT NULL REFERENCES equipment (id),
    previous_status VARCHAR(20) NOT NULL,
    new_status      VARCHAR(20) NOT NULL,
    event_id        BIGINT      REFERENCES equipment_event (id),
    started_at      TIMESTAMPTZ NOT NULL,
    ended_at        TIMESTAMPTZ,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_status_history_previous CHECK (previous_status IN ('RUN', 'IDLE', 'DOWN', 'UNKNOWN')),
    CONSTRAINT ck_status_history_new CHECK (new_status IN ('RUN', 'IDLE', 'DOWN', 'UNKNOWN')),
    CONSTRAINT ck_status_history_period CHECK (ended_at >= started_at)
);

-- 每台設備最多只有一筆還沒結束的狀態
CREATE UNIQUE INDEX uk_status_history_current ON equipment_status_history (equipment_id) WHERE ended_at IS NULL;
CREATE INDEX ix_status_history_timeline ON equipment_status_history (equipment_id, started_at DESC, id DESC);

COMMENT ON COLUMN equipment_status_history.event_id IS '造成改變的事件；由系統判定失聯時是空的';
COMMENT ON COLUMN equipment_status_history.ended_at IS '空的代表目前仍是這個狀態';

CREATE TABLE alarm (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    equipment_id    BIGINT       NOT NULL REFERENCES equipment (id),
    alarm_type      VARCHAR(30)  NOT NULL,
    severity        VARCHAR(20)  NOT NULL,
    status          VARCHAR(20)  NOT NULL DEFAULT 'OPEN',
    alarm_code      VARCHAR(50),
    message         VARCHAR(500) NOT NULL,
    opened_at       TIMESTAMPTZ  NOT NULL,
    acknowledged_at TIMESTAMPTZ,
    acknowledged_by VARCHAR(100),
    resolved_at     TIMESTAMPTZ,
    resolved_by     VARCHAR(100),
    resolution_note VARCHAR(500),
    version         BIGINT       NOT NULL DEFAULT 0,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ck_alarm_type CHECK (alarm_type IN
        ('EQUIPMENT_DOWN', 'EQUIPMENT_OFFLINE', 'EVENT_DELAYED', 'STATUS_FLAPPING')),
    CONSTRAINT ck_alarm_severity CHECK (severity IN ('CRITICAL', 'MAJOR', 'MINOR')),
    CONSTRAINT ck_alarm_status CHECK (status IN ('OPEN', 'ACKNOWLEDGED', 'RESOLVED'))
);

-- 同一台設備的同一種警報，解除之前不會重複建立
CREATE UNIQUE INDEX uk_alarm_unresolved ON alarm (equipment_id, alarm_type) WHERE status <> 'RESOLVED';
CREATE INDEX ix_alarm_opened_at ON alarm (opened_at DESC, id DESC);
CREATE INDEX ix_alarm_equipment ON alarm (equipment_id, opened_at DESC);

COMMENT ON COLUMN alarm.version IS '避免兩個人同時處理同一筆警報';

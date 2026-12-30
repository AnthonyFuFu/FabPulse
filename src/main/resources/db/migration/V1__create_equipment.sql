CREATE TABLE equipment (
    id               BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    equipment_code   VARCHAR(50)  NOT NULL,
    name             VARCHAR(100) NOT NULL,
    line_id          VARCHAR(50)  NOT NULL,
    location         VARCHAR(100),
    current_status   VARCHAR(20)  NOT NULL DEFAULT 'UNKNOWN',
    last_event_at    TIMESTAMPTZ,
    last_received_at TIMESTAMPTZ,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uk_equipment_code UNIQUE (equipment_code),
    CONSTRAINT ck_equipment_status CHECK (current_status IN ('RUN', 'IDLE', 'DOWN', 'UNKNOWN'))
);

CREATE INDEX ix_equipment_line_status ON equipment (line_id, current_status);

COMMENT ON COLUMN equipment.last_event_at IS '設備宣稱的事件發生時間';
COMMENT ON COLUMN equipment.last_received_at IS '後端實際收到訊息的時間';

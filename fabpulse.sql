-- FabPulse 資料庫完整建置（PostgreSQL 16 以上）：建立資料庫、資料表、8 台設備與展示用的假資料。
--
-- 執行一次就全部完成，順序已經排好：
--     psql -U postgres -f fabpulse.sql
--
-- 用 pgAdmin 或 DBeaver 時，反斜線開頭的指令不能用，改成兩步：
--     1. 在 postgres 資料庫執行：CREATE DATABASE fabpulse ENCODING 'UTF8' TEMPLATE template0;
--     2. 連到 fabpulse 資料庫，執行「從這裡開始」以下的全部內容。
--
-- 資料表已經存在時會停止並還原，不會改到原本的資料。
-- 想清空重來時，先停止後端，在 postgres 資料庫執行 DROP DATABASE fabpulse; 再重新執行這一份。
--
-- 內容與 src/main/resources/db/ 的檔案相同；修改資料表時兩邊都要改，測試會檢查是否一致。

\encoding UTF8
\set ON_ERROR_STOP on

SELECT 'CREATE DATABASE fabpulse ENCODING ''UTF8'' TEMPLATE template0'
WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname = 'fabpulse') \gexec

\connect fabpulse
\encoding UTF8

-- ==================== 從這裡開始 ====================

BEGIN;

-- ------------------------------
-- 1. 建立設備資料表
-- ------------------------------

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

-- ------------------------------
-- 2. 建立設備事件與被拒收訊息的資料表
-- ------------------------------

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

-- ------------------------------
-- 3. 登記 8 台示範設備
-- ------------------------------

-- 示範用的虛構設備，代碼與 simulator 的設定一致
INSERT INTO equipment (equipment_code, name, line_id, location) VALUES
    ('LITHO-01', '曝光機 1 號', 'LINE-01', 'A 區'),
    ('ETCH-01',  '蝕刻機 1 號', 'LINE-01', 'A 區'),
    ('CVD-01',   '化學氣相沉積機 1 號', 'LINE-01', 'B 區'),
    ('CMP-01',   '化學機械研磨機 1 號', 'LINE-01', 'B 區'),
    ('LITHO-02', '曝光機 2 號', 'LINE-02', 'C 區'),
    ('ETCH-02',  '蝕刻機 2 號', 'LINE-02', 'C 區'),
    ('PVD-01',   '物理氣相沉積機 1 號', 'LINE-02', 'D 區'),
    ('IMP-01',   '離子植入機 1 號', 'LINE-02', 'D 區');

-- ------------------------------
-- 4. 建立狀態歷史與警報的資料表
-- ------------------------------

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

-- ------------------------------
-- 5. 建立總覽頁用的索引
-- ------------------------------

-- 儀表板：最近一段時間收到的事件，以及所有設備最近的狀態變化
CREATE INDEX ix_equipment_event_received_at ON equipment_event (received_at DESC);
CREATE INDEX ix_status_history_started_at ON equipment_status_history (started_at DESC, id DESC);

-- ------------------------------
-- 6. 展示用的假資料
-- ------------------------------

-- 展示用的假資料：最近 7 天的狀態、事件與警報，時間以執行當下往回推算。
-- 全部是固定規則產生的虛構內容，事件編號以 demo- 開頭。
-- 只在還沒有任何事件時寫入，不會覆蓋已經收到的資料。
DO $$
DECLARE
    -- 每台設備依序重複這個班表，只是起點不同：狀態與持續分鐘數
    plan_status  CONSTANT TEXT[] := ARRAY['RUN', 'IDLE', 'RUN', 'DOWN', 'RUN', 'IDLE', 'RUN', 'IDLE'];
    plan_minutes CONSTANT INT[]  := ARRAY[310, 25, 420, 38, 275, 40, 505, 30];
    alarm_codes  CONSTANT TEXT[] := ARRAY['VACUUM_LOW', 'TEMP_HIGH', 'GAS_FLOW_LOW', 'MOTOR_FAULT'];
    alarm_texts  CONSTANT TEXT[] := ARRAY['真空壓力低於門檻', '腔體溫度過高', '氣體流量不足', '傳送馬達異常'];
    operators    CONSTANT TEXT[] := ARRAY['operator-01', 'operator-02', 'operator-03'];

    loaded_at    CONSTANT TIMESTAMPTZ := date_trunc('second', now());
    last_change  CONSTANT TIMESTAMPTZ := loaded_at - INTERVAL '45 minutes';
    equipment_row RECORD;
    step          INT;
    kind          INT;
    previous      TEXT;
    status_now    TEXT;
    started       TIMESTAMPTZ;
    ended         TIMESTAMPTZ;
    new_event_id  BIGINT;
BEGIN
    IF EXISTS (SELECT 1 FROM equipment_event) THEN
        RETURN;
    END IF;

    FOR equipment_row IN
        SELECT id, equipment_code, line_id, (row_number() OVER (ORDER BY id))::INT AS seat FROM equipment
    LOOP
        step := equipment_row.seat;
        previous := 'UNKNOWN';
        started := loaded_at - INTERVAL '7 days' + equipment_row.seat * INTERVAL '7 minutes';

        LOOP
            status_now := plan_status[step % 8 + 1];
            ended := started + (plan_minutes[step % 8 + 1] + equipment_row.seat * 3) * INTERVAL '1 minute';
            kind := (step + equipment_row.seat) % 4 + 1;

            -- 最後一段持續到現在；ETCH-02 從 45 分鐘前停機到現在，其他設備正在運轉
            IF ended > last_change THEN
                IF equipment_row.equipment_code <> 'ETCH-02' THEN
                    status_now := 'RUN';
                    ended := NULL;
                ELSIF started < last_change THEN
                    status_now := 'RUN';
                    ended := last_change;
                ELSE
                    status_now := 'DOWN';
                    ended := NULL;
                END IF;
            END IF;

            IF status_now <> previous THEN
                INSERT INTO equipment_event (event_id, equipment_id, line_id, event_type, reported_status, occurred_at,
                                             received_at, sequence, payload_json, processing_status)
                VALUES (format('demo-%s-status-%s', equipment_row.equipment_code, step), equipment_row.id,
                        equipment_row.line_id, 'STATUS_CHANGED', status_now, started, started + INTERVAL '40 ms',
                        (extract(epoch FROM started) * 1000)::BIGINT,
                        jsonb_build_object('eventId', format('demo-%s-status-%s', equipment_row.equipment_code, step),
                            'equipmentId', equipment_row.equipment_code, 'lineId', equipment_row.line_id,
                            'eventType', 'STATUS_CHANGED', 'status', status_now, 'occurredAt', started,
                            'sequence', (extract(epoch FROM started) * 1000)::BIGINT,
                            'data', CASE WHEN status_now = 'DOWN'
                                THEN jsonb_build_object('alarmCode', alarm_codes[kind], 'message', alarm_texts[kind])
                                ELSE '{}'::jsonb END),
                        'APPLIED')
                RETURNING id INTO new_event_id;

                INSERT INTO equipment_status_history (equipment_id, previous_status, new_status, event_id, started_at, ended_at)
                VALUES (equipment_row.id, previous, status_now, new_event_id, started, ended);

                IF status_now = 'DOWN' THEN
                    INSERT INTO alarm (equipment_id, alarm_type, severity, status, alarm_code, message, opened_at,
                                       acknowledged_at, acknowledged_by, resolved_at, resolved_by, resolution_note)
                    VALUES (equipment_row.id, 'EQUIPMENT_DOWN', 'CRITICAL',
                            CASE WHEN ended IS NULL THEN 'ACKNOWLEDGED' ELSE 'RESOLVED' END,
                            alarm_codes[kind], alarm_texts[kind], started,
                            started + (2 + step % 5) * INTERVAL '1 minute', operators[step % 3 + 1],
                            ended + INTERVAL '4 minutes',
                            CASE WHEN ended IS NOT NULL THEN operators[step % 3 + 1] END,
                            CASE WHEN ended IS NOT NULL THEN '已排除並確認設備恢復運轉' END);
                END IF;
            ELSE
                -- 狀態沒有改變時，延長原本那一段
                UPDATE equipment_status_history SET ended_at = ended
                    WHERE id = (SELECT max(id) FROM equipment_status_history WHERE equipment_id = equipment_row.id);
            END IF;

            EXIT WHEN ended IS NULL;
            previous := status_now;
            started := ended;
            step := step + 1;
        END LOOP;

        -- 最近 24 小時，每 15 分鐘一筆感測數值，狀態取自當時的歷史紀錄
        INSERT INTO equipment_event (event_id, equipment_id, line_id, event_type, reported_status, occurred_at,
                                     received_at, sequence, payload_json, processing_status)
        SELECT format('demo-%s-metric-%s', equipment_row.equipment_code, n), equipment_row.id, equipment_row.line_id,
               'METRIC_REPORTED', h.new_status, t, t + INTERVAL '35 ms', (extract(epoch FROM t) * 1000)::BIGINT,
               jsonb_build_object('eventId', format('demo-%s-metric-%s', equipment_row.equipment_code, n),
                   'equipmentId', equipment_row.equipment_code, 'lineId', equipment_row.line_id,
                   'eventType', 'METRIC_REPORTED', 'status', h.new_status, 'occurredAt', t,
                   'sequence', (extract(epoch FROM t) * 1000)::BIGINT,
                   'data', CASE WHEN h.new_status = 'RUN'
                       THEN jsonb_build_object('temperature', round((65 + 3 * sin(n / 6.0 + equipment_row.seat))::numeric, 1),
                                               'pressure', round((12 + sin(n / 6.0 + equipment_row.seat))::numeric, 1))
                       ELSE '{"temperature": 25.0, "pressure": 101.3}'::jsonb END),
               'APPLIED'
        FROM generate_series(1, 95) AS n
        CROSS JOIN LATERAL (SELECT loaded_at - n * INTERVAL '15 minutes' AS t) AS point
        JOIN equipment_status_history h ON h.equipment_id = equipment_row.id
            AND h.started_at <= t AND (h.ended_at IS NULL OR h.ended_at > t);

        UPDATE equipment e
        SET current_status = h.new_status,
            last_event_at = v.occurred_at,
            last_received_at = v.received_at,
            last_sequence = v.sequence,
            updated_at = now()
        FROM equipment_status_history h,
             (SELECT occurred_at, received_at, sequence FROM equipment_event
              WHERE equipment_id = equipment_row.id ORDER BY occurred_at DESC LIMIT 1) v
        WHERE e.id = equipment_row.id AND h.equipment_id = e.id AND h.ended_at IS NULL;
    END LOOP;

    -- 其他種類的警報，涵蓋三種處理狀態
    INSERT INTO alarm (equipment_id, alarm_type, severity, status, message, opened_at, acknowledged_at, acknowledged_by,
                       resolved_at, resolved_by, resolution_note)
    SELECT e.id, d.alarm_type, d.severity, d.status, d.message, loaded_at - d.opened_ago, loaded_at - d.acknowledged_ago,
           d.acknowledged_by, loaded_at - d.resolved_ago, d.resolved_by, d.resolution_note
    FROM (VALUES
        ('IMP-01',   'EVENT_DELAYED',     'MINOR', 'OPEN', '事件延遲 95 秒才送達',
            INTERVAL '50 minutes', NULL::INTERVAL, NULL, NULL::INTERVAL, NULL, NULL),
        ('CMP-01',   'STATUS_FLAPPING',   'MAJOR', 'ACKNOWLEDGED', '5 分鐘內在 RUN 與 DOWN 之間切換 7 次',
            INTERVAL '5 hours', INTERVAL '290 minutes', 'operator-02', NULL, NULL, NULL),
        ('LITHO-01', 'EQUIPMENT_OFFLINE', 'MAJOR', 'RESOLVED', '超過 30 秒沒有回報',
            INTERVAL '2 days', NULL, NULL, INTERVAL '2 days' - INTERVAL '3 minutes', 'system', '設備已恢復回報'),
        ('PVD-01',   'EQUIPMENT_OFFLINE', 'MAJOR', 'RESOLVED', '超過 30 秒沒有回報',
            INTERVAL '4 days', INTERVAL '4 days' - INTERVAL '2 minutes', 'operator-01',
            INTERVAL '4 days' - INTERVAL '9 minutes', 'system', '設備已恢復回報')
    ) AS d (code, alarm_type, severity, status, message, opened_ago, acknowledged_ago, acknowledged_by, resolved_ago,
            resolved_by, resolution_note)
    JOIN equipment e ON e.equipment_code = d.code;
END $$;

COMMIT;

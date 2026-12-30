-- FabPulse 資料庫（PostgreSQL 16 以上）
--
-- 整個專案只有這一份 SQL，由上往下依序建立資料表、登記設備、寫入示範資料。
-- 第一次使用先建立資料庫，再執行這份檔案：
--     createdb -U postgres fabpulse
--     psql -U postgres -d fabpulse -v ON_ERROR_STOP=1 -f fabpulse.sql
-- 也可以用 pgAdmin 或 DBeaver 連到 fabpulse 資料庫後，執行整份檔案。
--
-- 可以重複執行：已經有的資料表與資料會保留，只補上缺少的部分。

-- 檔案是 UTF-8，Windows 的 psql 預設可能是 Big5，先指定避免中文亂碼
SET client_encoding = 'UTF8';

-- 整份一起成功或一起取消，中途出錯不會留下一半的資料
BEGIN;

-- ════════════════════════════════════════════════════════════════
-- 一、設備與事件資料表
-- ════════════════════════════════════════════════════════════════

-- 設備表：目前狀態由最新的事件更新
CREATE TABLE IF NOT EXISTS equipment (
    id               BIGSERIAL PRIMARY KEY,                                    -- 自動遞增主鍵
    equipment_code   VARCHAR(50)  NOT NULL UNIQUE,                             -- 設備代碼 (e.g. LITHO-01)
    name             VARCHAR(100) NOT NULL,                                    -- 設備名稱
    line_id          VARCHAR(50)  NOT NULL,                                    -- 所屬產線 (e.g. LINE-01)
    location         VARCHAR(100),                                             -- 所在區域
    current_status   VARCHAR(20)  NOT NULL DEFAULT 'UNKNOWN'                   -- 目前狀態：RUN 運轉 / IDLE 待機 / DOWN 停機 / UNKNOWN 失聯
                     CHECK (current_status IN ('RUN', 'IDLE', 'DOWN', 'UNKNOWN')),
    last_event_at    TIMESTAMP WITH TIME ZONE,                                 -- 最後一筆事件的發生時間（設備的時間）
    last_received_at TIMESTAMP WITH TIME ZONE,                                 -- 最後一次收到訊息的時間（後端的時間）
    last_sequence    BIGINT,                                                   -- 目前狀態所根據的事件序號，用來判斷事件新舊
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP, -- 建立時間
    updated_at       TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP  -- 更新時間
);
CREATE INDEX IF NOT EXISTS idx_equipment_line_status ON equipment (line_id, current_status);

-- 設備事件表：設備送來的每一筆有效訊息
CREATE TABLE IF NOT EXISTS equipment_event (
    id                BIGSERIAL PRIMARY KEY,                                   -- 自動遞增主鍵
    event_id          VARCHAR(100) NOT NULL UNIQUE,                            -- 事件編號，由設備產生；重複送達時只保留一筆
    equipment_id      BIGINT       NOT NULL REFERENCES equipment(id),          -- 設備
    line_id           VARCHAR(50)  NOT NULL,                                   -- 事件發生時所屬的產線
    event_type        VARCHAR(30)  NOT NULL                                    -- 種類：定期回報 / 狀態改變 / 警報發生 / 警報解除 / 感測數值
                      CHECK (event_type IN ('HEARTBEAT', 'STATUS_CHANGED', 'ALARM_RAISED', 'ALARM_CLEARED', 'METRIC_REPORTED')),
    reported_status   VARCHAR(20)                                              -- 設備回報的狀態
                      CHECK (reported_status IN ('RUN', 'IDLE', 'DOWN')),
    occurred_at       TIMESTAMP WITH TIME ZONE NOT NULL,                       -- 事件發生時間（設備的時間）
    received_at       TIMESTAMP WITH TIME ZONE NOT NULL,                       -- 收到訊息的時間（後端的時間）
    sequence          BIGINT       NOT NULL,                                   -- 設備的事件序號，越新越大
    payload_json      JSONB        NOT NULL,                                   -- 完整的訊息內容
    processing_status VARCHAR(20)  NOT NULL DEFAULT 'STALE'                    -- APPLIED 已更新設備狀態 / STALE 太舊，只留下紀錄
                      CHECK (processing_status IN ('APPLIED', 'STALE')),
    created_at        TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP -- 建立時間
);
CREATE INDEX IF NOT EXISTS idx_event_timeline ON equipment_event (equipment_id, occurred_at DESC, id DESC);
CREATE INDEX IF NOT EXISTS idx_event_received ON equipment_event (received_at DESC);

-- 拒收訊息表：格式錯誤或設備沒有登記的訊息，保留原文供查詢原因
CREATE TABLE IF NOT EXISTS rejected_message (
    id          BIGSERIAL PRIMARY KEY,                                         -- 自動遞增主鍵
    topic       VARCHAR(500) NOT NULL,                                         -- 訊息的 MQTT topic
    payload     TEXT         NOT NULL,                                         -- 訊息原文
    reason      VARCHAR(30)  NOT NULL,                                         -- 拒收原因代碼
    detail      VARCHAR(500) NOT NULL,                                         -- 拒收原因說明
    received_at TIMESTAMP WITH TIME ZONE NOT NULL,                             -- 收到訊息的時間
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP    -- 建立時間
);
CREATE INDEX IF NOT EXISTS idx_rejected_received ON rejected_message (received_at DESC);

-- ════════════════════════════════════════════════════════════════
-- 二、狀態歷史與警報資料表
-- ════════════════════════════════════════════════════════════════

-- 設備狀態歷史表：每一段狀態的開始與結束
CREATE TABLE IF NOT EXISTS equipment_status_history (
    id              BIGSERIAL PRIMARY KEY,                                     -- 自動遞增主鍵
    equipment_id    BIGINT      NOT NULL REFERENCES equipment(id),             -- 設備
    previous_status VARCHAR(20) NOT NULL                                       -- 改變前的狀態
                    CHECK (previous_status IN ('RUN', 'IDLE', 'DOWN', 'UNKNOWN')),
    new_status      VARCHAR(20) NOT NULL                                       -- 改變後的狀態
                    CHECK (new_status IN ('RUN', 'IDLE', 'DOWN', 'UNKNOWN')),
    event_id        BIGINT      REFERENCES equipment_event(id),                -- 造成改變的事件；由系統判定失聯時為 NULL
    started_at      TIMESTAMP WITH TIME ZONE NOT NULL,                         -- 開始時間
    ended_at        TIMESTAMP WITH TIME ZONE,                                  -- 結束時間；NULL 代表目前仍是這個狀態
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP, -- 建立時間
    CHECK (ended_at >= started_at)
);
-- 每台設備最多只有一筆還沒結束的狀態
CREATE UNIQUE INDEX IF NOT EXISTS uq_history_current ON equipment_status_history (equipment_id) WHERE ended_at IS NULL;
CREATE INDEX IF NOT EXISTS idx_history_timeline ON equipment_status_history (equipment_id, started_at DESC, id DESC);
CREATE INDEX IF NOT EXISTS idx_history_started  ON equipment_status_history (started_at DESC, id DESC);

-- 警報表：OPEN 未處理 → ACKNOWLEDGED 已確認 → RESOLVED 已解除
CREATE TABLE IF NOT EXISTS alarm (
    id              BIGSERIAL PRIMARY KEY,                                     -- 自動遞增主鍵
    equipment_id    BIGINT       NOT NULL REFERENCES equipment(id),            -- 設備
    alarm_type      VARCHAR(30)  NOT NULL                                      -- 種類：停機 / 失聯 / 事件延遲 / 頻繁切換
                    CHECK (alarm_type IN ('EQUIPMENT_DOWN', 'EQUIPMENT_OFFLINE', 'EVENT_DELAYED', 'STATUS_FLAPPING')),
    severity        VARCHAR(20)  NOT NULL                                      -- 嚴重程度：CRITICAL 嚴重 / MAJOR 重要 / MINOR 輕微
                    CHECK (severity IN ('CRITICAL', 'MAJOR', 'MINOR')),
    status          VARCHAR(20)  NOT NULL DEFAULT 'OPEN'                       -- 處理狀態
                    CHECK (status IN ('OPEN', 'ACKNOWLEDGED', 'RESOLVED')),
    alarm_code      VARCHAR(50),                                               -- 設備回報的警報代碼 (e.g. VACUUM_LOW)
    message         VARCHAR(500) NOT NULL,                                     -- 警報內容
    opened_at       TIMESTAMP WITH TIME ZONE NOT NULL,                         -- 發生時間
    acknowledged_at TIMESTAMP WITH TIME ZONE,                                  -- 確認時間
    acknowledged_by VARCHAR(100),                                              -- 確認的人員
    resolved_at     TIMESTAMP WITH TIME ZONE,                                  -- 解除時間
    resolved_by     VARCHAR(100),                                              -- 解除的人員；system 代表自動解除
    resolution_note VARCHAR(500),                                              -- 處理說明
    version         BIGINT       NOT NULL DEFAULT 0,                           -- 樂觀鎖版本，避免兩個人同時處理同一筆警報
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP, -- 建立時間
    updated_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP  -- 更新時間
);
-- 同一台設備的同一種警報，解除之前不會重複建立
CREATE UNIQUE INDEX IF NOT EXISTS uq_alarm_unresolved ON alarm (equipment_id, alarm_type) WHERE status <> 'RESOLVED';
CREATE INDEX IF NOT EXISTS idx_alarm_opened    ON alarm (opened_at DESC, id DESC);
CREATE INDEX IF NOT EXISTS idx_alarm_equipment ON alarm (equipment_id, opened_at DESC);

-- ════════════════════════════════════════════════════════════════
-- 三、設備（虛構，代碼要與 FabPulseSimulator 的設定一致）
-- ════════════════════════════════════════════════════════════════

INSERT INTO equipment (equipment_code, name, line_id, location) VALUES
    ('LITHO-01', '曝光機 1 號', 'LINE-01', 'A 區'),
    ('ETCH-01', '蝕刻機 1 號', 'LINE-01', 'A 區'),
    ('CVD-01', '化學氣相沉積機 1 號', 'LINE-01', 'B 區'),
    ('CMP-01', '化學機械研磨機 1 號', 'LINE-01', 'B 區'),
    ('LITHO-02', '曝光機 2 號', 'LINE-02', 'C 區'),
    ('ETCH-02', '蝕刻機 2 號', 'LINE-02', 'C 區'),
    ('PVD-01', '物理氣相沉積機 1 號', 'LINE-02', 'D 區'),
    ('IMP-01', '離子植入機 1 號', 'LINE-02', 'D 區'),
    ('LITHO-03', '曝光機 3 號', 'LINE-03', 'E 區'),
    ('ETCH-03', '蝕刻機 3 號', 'LINE-03', 'E 區'),
    ('CVD-02', '化學氣相沉積機 2 號', 'LINE-03', 'F 區'),
    ('CMP-02', '化學機械研磨機 2 號', 'LINE-03', 'F 區'),
    ('LITHO-04', '曝光機 4 號', 'LINE-04', 'G 區'),
    ('ETCH-04', '蝕刻機 4 號', 'LINE-04', 'G 區'),
    ('PVD-02', '物理氣相沉積機 2 號', 'LINE-04', 'H 區'),
    ('IMP-02', '離子植入機 2 號', 'LINE-04', 'H 區')
ON CONFLICT DO NOTHING;

-- ════════════════════════════════════════════════════════════════
-- 四、示範資料：最近 30 天的警報、事件、狀態歷史
-- ════════════════════════════════════════════════════════════════
-- 全部是虛構內容，時間以執行當下往回推算，事件編號以 demo- 開頭。
-- 只在還沒有任何事件時寫入，已經收過設備訊息的資料庫不會受影響。

-- 失聯、延遲、頻繁切換的警報；停機警報在下方依狀態歷史建立
INSERT INTO alarm (equipment_id, alarm_type, severity, status, message, opened_at, acknowledged_at, acknowledged_by,
                   resolved_at, resolved_by, resolution_note)
SELECT e.id, d.alarm_type, d.severity, d.status, d.message,
       CURRENT_TIMESTAMP - d.opened * INTERVAL '1 minute',
       CURRENT_TIMESTAMP - d.acknowledged * INTERVAL '1 minute', d.acknowledged_by,
       CURRENT_TIMESTAMP - d.resolved * INTERVAL '1 minute', d.resolved_by, d.note
FROM (VALUES
    -- 時間的單位是幾分鐘前
    ('CVD-02', 'EQUIPMENT_OFFLINE', 'MAJOR', 'RESOLVED', '超過 30 秒沒有回報', 40210, 40206, 'operator-03', 40188, 'system', '設備已恢復回報'),
    ('LITHO-02', 'EVENT_DELAYED', 'MINOR', 'RESOLVED', '事件延遲 72 秒才送達', 37450, 37431, 'operator-01', 37402, 'operator-01', '網路壅塞，已恢復正常'),
    ('ETCH-03', 'STATUS_FLAPPING', 'MAJOR', 'RESOLVED', '5 分鐘內在 RUN 與 DOWN 之間切換 6 次', 33120, 33114, 'operator-02', 33040, 'operator-02', '已更換鬆動的感測器接頭'),
    ('IMP-02', 'EQUIPMENT_OFFLINE', 'MAJOR', 'RESOLVED', '超過 30 秒沒有回報', 28960, NULL, NULL, 28955, 'system', '設備已恢復回報'),
    ('CMP-02', 'EVENT_DELAYED', 'MINOR', 'RESOLVED', '事件延遲 140 秒才送達', 24310, 24290, 'operator-03', 24255, 'operator-03', '已重新啟動設備的通訊模組'),
    ('ETCH-01', 'EQUIPMENT_OFFLINE', 'MAJOR', 'RESOLVED', '超過 30 秒沒有回報', 20870, 20866, 'operator-01', 20849, 'system', '設備已恢復回報'),
    ('PVD-02', 'STATUS_FLAPPING', 'MAJOR', 'RESOLVED', '5 分鐘內在 RUN 與 DOWN 之間切換 8 次', 16540, 16533, 'operator-02', 16470, 'operator-02', '已調整傳送機構的定位'),
    ('LITHO-04', 'EVENT_DELAYED', 'MINOR', 'RESOLVED', '事件延遲 66 秒才送達', 12100, 12075, 'operator-03', 12060, 'operator-03', '網路壅塞，已恢復正常'),
    ('CVD-01', 'EQUIPMENT_OFFLINE', 'MAJOR', 'RESOLVED', '超過 30 秒沒有回報', 8730, NULL, NULL, 8726, 'system', '設備已恢復回報'),
    ('PVD-01', 'EQUIPMENT_OFFLINE', 'MAJOR', 'RESOLVED', '超過 30 秒沒有回報', 5760, 5758, 'operator-01', 5751, 'system', '設備已恢復回報'),
    ('LITHO-01', 'EQUIPMENT_OFFLINE', 'MAJOR', 'RESOLVED', '超過 30 秒沒有回報', 2880, NULL, NULL, 2877, 'system', '設備已恢復回報'),
    ('CMP-01', 'STATUS_FLAPPING', 'MAJOR', 'ACKNOWLEDGED', '5 分鐘內在 RUN 與 DOWN 之間切換 7 次', 300, 290, 'operator-02', NULL, NULL, NULL),
    ('PVD-02', 'EVENT_DELAYED', 'MINOR', 'ACKNOWLEDGED', '事件延遲 110 秒才送達', 185, 170, 'operator-03', NULL, NULL, NULL),
    ('LITHO-03', 'STATUS_FLAPPING', 'MAJOR', 'OPEN', '5 分鐘內在 RUN 與 DOWN 之間切換 6 次', 75, NULL, NULL, NULL, NULL, NULL),
    ('IMP-01', 'EVENT_DELAYED', 'MINOR', 'OPEN', '事件延遲 95 秒才送達', 50, NULL, NULL, NULL, NULL, NULL)
) AS d(code, alarm_type, severity, status, message, opened, acknowledged, acknowledged_by, resolved, resolved_by, note)
JOIN equipment e ON e.equipment_code = d.code
WHERE NOT EXISTS (SELECT 1 FROM equipment_event);

-- 狀態改變的事件：每台設備從現在往回，依序重複同一份班表，只有起點、每段的長度與停機原因不同
-- ETCH-02 從停機開始，所以目前正在停機；其他設備正在運轉
INSERT INTO equipment_event (event_id, equipment_id, line_id, event_type, reported_status, occurred_at, received_at,
                             sequence, payload_json, processing_status)
SELECT s.event_id, e.id, e.line_id, 'STATUS_CHANGED', s.status, s.started_at, s.started_at + INTERVAL '40 milliseconds',
       s.sequence,
       jsonb_build_object('eventId', s.event_id, 'equipmentId', s.code, 'lineId', e.line_id,
                          'eventType', 'STATUS_CHANGED', 'status', s.status, 'occurredAt', s.started_at, 'sequence', s.sequence,
                          'data', CASE WHEN s.status = 'DOWN' THEN jsonb_build_object('alarmCode', f.code, 'message', f.message)
                                       ELSE '{}'::jsonb END),
       'APPLIED'
FROM (
    SELECT t.*, 'demo-' || t.code || '-status-' || t.n AS event_id,
           (EXTRACT(EPOCH FROM t.started_at) * 1000)::BIGINT AS sequence
    FROM (
        SELECT d.code, n, p.status, (n / 8 + d.extra_minutes) % 6 + 1 AS fault_no,
               date_trunc('second', CURRENT_TIMESTAMP)
                   - SUM(p.minutes + d.extra_minutes + n * 7 % 23) OVER (PARTITION BY d.code ORDER BY n) * INTERVAL '1 minute' AS started_at
        FROM (VALUES
            ('LITHO-01', 1, 3),
            ('ETCH-01', 3, 6),
            ('CVD-01', 5, 9),
            ('CMP-01', 7, 12),
            ('LITHO-02', 1, 15),
            ('ETCH-02', 4, 7),
            ('PVD-01', 5, 21),
            ('IMP-01', 7, 24),
            ('LITHO-03', 3, 11),
            ('ETCH-03', 7, 5),
            ('CVD-02', 1, 18),
            ('CMP-02', 5, 2),
            ('LITHO-04', 7, 14),
            ('ETCH-04', 3, 20),
            ('PVD-02', 1, 8),
            ('IMP-02', 5, 13)
        ) AS d(code, first_step, extra_minutes)
        CROSS JOIN generate_series(1, 240) AS n
        JOIN (VALUES
            (1, 'RUN', 310),
            (2, 'IDLE', 25),
            (3, 'RUN', 420),
            (4, 'DOWN', 38),
            (5, 'RUN', 275),
            (6, 'IDLE', 40),
            (7, 'RUN', 505),
            (8, 'IDLE', 30)
        ) AS p(step, status, minutes) ON p.step = (d.first_step + n - 2) % 8 + 1
    ) t
) s
JOIN (VALUES
    (1, 'VACUUM_LOW', '真空壓力低於門檻'),
    (2, 'TEMP_HIGH', '腔體溫度過高'),
    (3, 'GAS_FLOW_LOW', '氣體流量不足'),
    (4, 'MOTOR_FAULT', '傳送馬達異常'),
    (5, 'RF_POWER_LOW', '射頻功率不足'),
    (6, 'COOLING_FAULT', '冷卻水流量異常')
) AS f(no, code, message) ON f.no = s.fault_no
JOIN equipment e ON e.equipment_code = s.code
WHERE s.started_at > CURRENT_TIMESTAMP - INTERVAL '30 days'
  AND NOT EXISTS (SELECT 1 FROM equipment_event)
ORDER BY s.started_at;

-- 狀態歷史：每個事件開始一段狀態，到同一台設備的下一個事件為止
INSERT INTO equipment_status_history (equipment_id, previous_status, new_status, event_id, started_at, ended_at)
SELECT equipment_id, LAG(reported_status, 1, 'UNKNOWN') OVER w, reported_status, id, occurred_at, LEAD(occurred_at) OVER w
FROM equipment_event
WHERE event_id LIKE 'demo-%-status-%'
  AND NOT EXISTS (SELECT 1 FROM equipment_status_history)
WINDOW w AS (PARTITION BY equipment_id ORDER BY occurred_at)
ORDER BY occurred_at;

-- 停機警報：已經恢復的由人員解除，還在停機的只有確認
INSERT INTO alarm (equipment_id, alarm_type, severity, status, alarm_code, message, opened_at, acknowledged_at, acknowledged_by,
                   resolved_at, resolved_by, resolution_note)
SELECT h.equipment_id, 'EQUIPMENT_DOWN', 'CRITICAL', CASE WHEN h.ended_at IS NULL THEN 'ACKNOWLEDGED' ELSE 'RESOLVED' END,
       v.payload_json -> 'data' ->> 'alarmCode', v.payload_json -> 'data' ->> 'message',
       h.started_at, h.started_at + (2 + h.id % 5) * INTERVAL '1 minute', 'operator-0' || h.id % 3 + 1,
       h.ended_at + INTERVAL '4 minutes',
       CASE WHEN h.ended_at IS NOT NULL THEN 'operator-0' || h.id % 3 + 1 END,
       CASE WHEN h.ended_at IS NOT NULL THEN r.note END
FROM equipment_status_history h
JOIN equipment_event v ON v.id = h.event_id
JOIN (VALUES
    ('VACUUM_LOW', '已更換真空閥件，壓力恢復正常'),
    ('TEMP_HIGH', '已清潔散熱模組，溫度恢復正常'),
    ('GAS_FLOW_LOW', '已更換氣體濾芯，流量恢復正常'),
    ('MOTOR_FAULT', '已重新校正傳送馬達'),
    ('RF_POWER_LOW', '已調整射頻匹配器，功率恢復正常'),
    ('COOLING_FAULT', '已清洗冷卻水管路，流量恢復正常')
) AS r(code, note) ON r.code = v.payload_json -> 'data' ->> 'alarmCode'
WHERE h.new_status = 'DOWN'
  AND v.event_id LIKE 'demo-%'
  AND NOT EXISTS (SELECT 1 FROM alarm WHERE alarm_type = 'EQUIPMENT_DOWN')
ORDER BY h.started_at;

-- 感測數值：最近 7 天，每 15 分鐘一筆，狀態取自當時的狀態歷史
INSERT INTO equipment_event (event_id, equipment_id, line_id, event_type, reported_status, occurred_at, received_at,
                             sequence, payload_json, processing_status)
SELECT m.event_id, m.equipment_id, m.line_id, 'METRIC_REPORTED', m.status, m.measured_at,
       m.measured_at + INTERVAL '35 milliseconds', m.sequence,
       jsonb_build_object('eventId', m.event_id, 'equipmentId', m.code, 'lineId', m.line_id,
                          'eventType', 'METRIC_REPORTED', 'status', m.status, 'occurredAt', m.measured_at, 'sequence', m.sequence,
                          'data', CASE WHEN m.status = 'RUN'
                                       THEN jsonb_build_object('temperature', ROUND((65 + 3 * SIN(m.wave))::numeric, 1),
                                                               'pressure', ROUND((12 + SIN(m.wave))::numeric, 1))
                                       ELSE '{"temperature": 25.0, "pressure": 101.3}'::jsonb END),
       'APPLIED'
FROM (
    SELECT 'demo-' || e.equipment_code || '-metric-' || n AS event_id, e.id AS equipment_id, e.equipment_code AS code, e.line_id,
           h.new_status AS status, t.measured_at, (EXTRACT(EPOCH FROM t.measured_at) * 1000)::BIGINT AS sequence,
           n / 6.0 + e.id AS wave
    FROM generate_series(1, 671) AS n
    CROSS JOIN LATERAL (SELECT date_trunc('second', CURRENT_TIMESTAMP) - n * INTERVAL '15 minutes' AS measured_at) t
    JOIN equipment_status_history h ON h.started_at <= t.measured_at AND (h.ended_at IS NULL OR h.ended_at > t.measured_at)
    JOIN equipment_event v ON v.id = h.event_id AND v.event_id LIKE 'demo-%'
    JOIN equipment e ON e.id = h.equipment_id
) m
WHERE NOT EXISTS (SELECT 1 FROM equipment_event WHERE event_type = 'METRIC_REPORTED')
ORDER BY m.measured_at;

-- 設備的目前狀態：取自還沒結束的狀態歷史與最後一筆事件；已經收過訊息的設備不變
UPDATE equipment e
SET current_status   = h.new_status,
    last_event_at    = v.occurred_at,
    last_received_at = v.received_at,
    last_sequence    = v.sequence
FROM equipment_status_history h,
     (SELECT DISTINCT ON (equipment_id) equipment_id, occurred_at, received_at, sequence
      FROM equipment_event ORDER BY equipment_id, occurred_at DESC) v
WHERE h.equipment_id = e.id AND h.ended_at IS NULL
  AND v.equipment_id = e.id
  AND e.last_event_at IS NULL;

COMMIT;

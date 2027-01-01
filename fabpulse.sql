-- FabPulse 資料庫（PostgreSQL 16 以上）
--
-- 整個專案只有這一份 SQL，由上往下依序建立資料表、登記部門、設備與製程流程、寫入示範資料。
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
    event_type        VARCHAR(30)  NOT NULL                                    -- 種類：定期回報 / 狀態改變 / 警報發生 / 警報解除 / 感測數值 / 批次開始 / 批次完成
                      CHECK (event_type IN ('HEARTBEAT', 'STATUS_CHANGED', 'ALARM_RAISED', 'ALARM_CLEARED', 'METRIC_REPORTED',
                                             'LOT_STARTED', 'LOT_COMPLETED')),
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
    alarm_type      VARCHAR(30)  NOT NULL                                      -- 種類：停機 / 失聯 / 事件延遲 / 頻繁切換 / 製程超出管制界限 / 加工超時
                    CHECK (alarm_type IN ('EQUIPMENT_DOWN', 'EQUIPMENT_OFFLINE', 'EVENT_DELAYED', 'STATUS_FLAPPING',
                                          'PROCESS_OUT_OF_CONTROL', 'PROCESS_OVERTIME')),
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
-- 加入每站計時之前建立的資料庫，補上加工超時的警報種類
ALTER TABLE alarm DROP CONSTRAINT IF EXISTS alarm_alarm_type_check;
ALTER TABLE alarm ADD CONSTRAINT alarm_alarm_type_check
    CHECK (alarm_type IN ('EQUIPMENT_DOWN', 'EQUIPMENT_OFFLINE', 'EVENT_DELAYED', 'STATUS_FLAPPING',
                          'PROCESS_OUT_OF_CONTROL', 'PROCESS_OVERTIME'));
-- 同一台設備的同一種警報，解除之前不會重複建立
CREATE UNIQUE INDEX IF NOT EXISTS uq_alarm_unresolved ON alarm (equipment_id, alarm_type) WHERE status <> 'RESOLVED';
CREATE INDEX IF NOT EXISTS idx_alarm_opened    ON alarm (opened_at DESC, id DESC);
CREATE INDEX IF NOT EXISTS idx_alarm_equipment ON alarm (equipment_id, opened_at DESC);

-- ════════════════════════════════════════════════════════════════
-- 三、製程流程與批次資料表
-- ════════════════════════════════════════════════════════════════

-- 製程流程表：每個批次依序做完的步驟
CREATE TABLE IF NOT EXISTS process_step (
    step_no           INTEGER      PRIMARY KEY CHECK (step_no > 0),            -- 第幾步，從 1 開始連續編號
    name              VARCHAR(100) NOT NULL,                                   -- 步驟名稱
    equipment_group   VARCHAR(20)  NOT NULL,                                   -- 使用的設備種類，等於設備代碼的開頭 (e.g. ETCH)
    recipe            VARCHAR(50)  NOT NULL,                                   -- 正確的配方
    max_queue_minutes INTEGER      CHECK (max_queue_minutes > 0),              -- 上一步完成後，最晚幾分鐘內要開始；NULL 代表沒有限制
    standard_minutes  INTEGER      CHECK (standard_minutes > 0)                -- 真實工廠加工一批的標準時間，單位是分鐘
);
ALTER TABLE process_step ADD COLUMN IF NOT EXISTS standard_minutes INTEGER CHECK (standard_minutes > 0);

-- 批次表：一起加工的一批晶圓與目前進度
CREATE TABLE IF NOT EXISTS lot (
    id               BIGSERIAL PRIMARY KEY,                                    -- 自動遞增主鍵
    lot_code         VARCHAR(50)  NOT NULL UNIQUE,                             -- 批次編號
    wafer_count      INTEGER      NOT NULL DEFAULT 25,                         -- 晶圓片數
    status           VARCHAR(20)  NOT NULL                                     -- 狀態：等待 / 加工中 / 扣留 / 完成 / 已判定
                     CHECK (status IN ('WAITING', 'PROCESSING', 'HOLD', 'COMPLETED', 'CLOSED')),
    current_step_no  INTEGER      NOT NULL REFERENCES process_step(step_no),   -- 等待或正在進行的步驟
    queue_deadline   TIMESTAMP WITH TIME ZONE,                                 -- 最晚開始這一步的時間；NULL 代表沒有限制
    hold_reason      VARCHAR(30)                                               -- 扣留原因：等待超時 / 步驟設備或配方不符 / 太久沒有進度 / 用了停用的原料
                     CHECK (hold_reason IN ('QUEUE_TIME_EXCEEDED', 'MISPROCESS', 'STALLED', 'MATERIAL_BLOCKED')),
    hold_message     VARCHAR(500),                                             -- 扣留說明
    held_at          TIMESTAMP WITH TIME ZONE,                                 -- 扣留時間
    disposition      VARCHAR(20)                                               -- 判定：重工 / 報廢 / 可以使用
                     CHECK (disposition IN ('REWORK', 'SCRAP', 'USE_AS_IS')),
    disposed_by      VARCHAR(100),                                             -- 判定的人員
    disposed_at      TIMESTAMP WITH TIME ZONE,                                 -- 判定時間
    disposition_note VARCHAR(500),                                             -- 判定說明
    started_at       TIMESTAMP WITH TIME ZONE NOT NULL,                        -- 投片時間
    last_progress_at TIMESTAMP WITH TIME ZONE NOT NULL,                        -- 最後一次有進度的時間
    completed_at     TIMESTAMP WITH TIME ZONE,                                 -- 全部完成的時間
    released_by      VARCHAR(100),                                             -- 投片的人員；自動投入的批次是 NULL
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP -- 建立時間
);
ALTER TABLE lot ADD COLUMN IF NOT EXISTS released_by VARCHAR(100);
CREATE INDEX IF NOT EXISTS idx_lot_status ON lot (status, last_progress_at DESC);

-- 原料批號表：第一次被設備使用時自動登記；停用後，用過的批次會被扣留
CREATE TABLE IF NOT EXISTS material_lot (
    code          VARCHAR(50)  PRIMARY KEY,                                    -- 原料批號
    first_used_at TIMESTAMP WITH TIME ZONE NOT NULL,                           -- 第一次使用的時間
    blocked_at    TIMESTAMP WITH TIME ZONE,                                    -- 停用時間；NULL 代表可以使用
    blocked_by    VARCHAR(100),                                                -- 停用的人員
    block_reason  VARCHAR(500)                                                 -- 停用原因
);

-- 批次加工紀錄表：哪個批次、哪一步、在哪台設備、用了什麼配方
CREATE TABLE IF NOT EXISTS lot_step (
    id           BIGSERIAL PRIMARY KEY,                                        -- 自動遞增主鍵
    lot_id       BIGINT      NOT NULL REFERENCES lot(id),                      -- 批次
    step_no      INTEGER     NOT NULL REFERENCES process_step(step_no),        -- 第幾步
    equipment_id BIGINT      NOT NULL REFERENCES equipment(id),                -- 設備
    recipe       VARCHAR(50) NOT NULL,                                         -- 設備回報實際使用的配方
    started_at   TIMESTAMP WITH TIME ZONE NOT NULL,                            -- 開始時間
    ended_at     TIMESTAMP WITH TIME ZONE,                                     -- 完成時間；NULL 代表還沒完成
    material_code VARCHAR(50) REFERENCES material_lot(code),                   -- 使用的原料批號；沒有回報原料的步驟是 NULL
    due_at       TIMESTAMP WITH TIME ZONE                                      -- 依標準時間應該完成的時間；加入計時之前的紀錄是 NULL
);
ALTER TABLE lot_step ADD COLUMN IF NOT EXISTS due_at TIMESTAMP WITH TIME ZONE;
-- 加入原料之前建立的資料庫，補上欄位與扣留原因
ALTER TABLE lot_step ADD COLUMN IF NOT EXISTS material_code VARCHAR(50) REFERENCES material_lot(code);
ALTER TABLE lot DROP CONSTRAINT IF EXISTS lot_hold_reason_check;
ALTER TABLE lot ADD CONSTRAINT lot_hold_reason_check
    CHECK (hold_reason IN ('QUEUE_TIME_EXCEEDED', 'MISPROCESS', 'STALLED', 'MATERIAL_BLOCKED'));
CREATE INDEX IF NOT EXISTS idx_lot_step_lot       ON lot_step (lot_id, step_no);
CREATE INDEX IF NOT EXISTS idx_lot_step_equipment ON lot_step (equipment_id, started_at DESC);
CREATE INDEX IF NOT EXISTS idx_lot_step_material  ON lot_step (material_code);
-- 每隔幾秒檢查一次超時，只看還沒完成的步驟
CREATE INDEX IF NOT EXISTS idx_lot_step_running   ON lot_step (due_at) WHERE ended_at IS NULL;

-- 重工紀錄表：扣留的批次判定重工後，回到曝光重新加工
CREATE TABLE IF NOT EXISTS lot_rework (
    id          BIGSERIAL PRIMARY KEY,                                         -- 自動遞增主鍵
    lot_id      BIGINT       NOT NULL REFERENCES lot(id),                      -- 批次
    step_no     INTEGER      NOT NULL REFERENCES process_step(step_no),        -- 從第幾步重做
    hold_reason VARCHAR(30)  NOT NULL,                                         -- 當時的扣留原因
    held_at     TIMESTAMP WITH TIME ZONE NOT NULL,                             -- 被扣留的時間
    operator    VARCHAR(100) NOT NULL,                                         -- 判定的人員
    note        VARCHAR(500) NOT NULL,                                         -- 判定說明
    reworked_at TIMESTAMP WITH TIME ZONE NOT NULL                              -- 判定時間
);
CREATE INDEX IF NOT EXISTS idx_lot_rework ON lot_rework (lot_id, id);

-- ════════════════════════════════════════════════════════════════
-- 四、部門與設備借用資料表
-- ════════════════════════════════════════════════════════════════

-- 部門表
CREATE TABLE IF NOT EXISTS department (
    code VARCHAR(20) PRIMARY KEY,                                              -- 部門代碼
    name VARCHAR(50) NOT NULL                                                  -- 部門名稱
);

-- 設備種類表：每一種設備由哪個部門管理
CREATE TABLE IF NOT EXISTS equipment_group (
    code            VARCHAR(20) PRIMARY KEY,                                   -- 設備種類，等於設備代碼的開頭 (e.g. ETCH)
    name            VARCHAR(50) NOT NULL,                                      -- 種類名稱
    department_code VARCHAR(20) NOT NULL REFERENCES department(code)           -- 管理部門
);

-- 設備借用表：REQUESTED 申請 → APPROVED 核准 → IN_USE 使用中 → QUALIFYING 驗證中 → RETURNED 已歸還
CREATE TABLE IF NOT EXISTS equipment_loan (
    id              BIGSERIAL PRIMARY KEY,                                     -- 自動遞增主鍵
    equipment_id    BIGINT       NOT NULL REFERENCES equipment(id),            -- 借用的設備
    department_code VARCHAR(20)  NOT NULL REFERENCES department(code),         -- 借用的部門
    purpose         VARCHAR(30)  NOT NULL                                      -- 用途：產品開發 / 製程開發 / 設備驗證 / 預防保養
                    CHECK (purpose IN ('PRODUCT_DEVELOPMENT', 'PROCESS_DEVELOPMENT', 'EQUIPMENT_VERIFICATION',
                                       'PREVENTIVE_MAINTENANCE')),
    reason          VARCHAR(500) NOT NULL,                                     -- 要做的事
    planned_start   TIMESTAMP WITH TIME ZONE NOT NULL,                         -- 預定開始時間
    planned_end     TIMESTAMP WITH TIME ZONE NOT NULL,                         -- 預定歸還時間
    status          VARCHAR(20)  NOT NULL                                      -- 目前狀態
                    CHECK (status IN ('REQUESTED', 'APPROVED', 'REJECTED', 'CANCELLED', 'IN_USE', 'QUALIFYING',
                                      'RETURNED')),
    started_at      TIMESTAMP WITH TIME ZONE,                                  -- 實際開始時間
    returned_at     TIMESTAMP WITH TIME ZONE,                                  -- 驗證通過、歸還給生產的時間
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP, -- 建立時間
    CHECK (planned_end > planned_start),
    CHECK (returned_at >= started_at)
);
-- 同一台設備同一時間只能借給一個部門
CREATE UNIQUE INDEX IF NOT EXISTS uq_loan_active ON equipment_loan (equipment_id) WHERE status IN ('IN_USE', 'QUALIFYING');
CREATE INDEX IF NOT EXISTS idx_loan_equipment ON equipment_loan (equipment_id, planned_start DESC);

-- 借用紀錄表：每一次申請、核准、開始、結束與驗證是誰做的
CREATE TABLE IF NOT EXISTS equipment_loan_log (
    id       BIGSERIAL PRIMARY KEY,                                            -- 自動遞增主鍵
    loan_id  BIGINT       NOT NULL REFERENCES equipment_loan(id),              -- 借用
    action   VARCHAR(20)  NOT NULL                                             -- 做了什麼
             CHECK (action IN ('REQUEST', 'APPROVE', 'REJECT', 'CANCEL', 'START', 'FINISH', 'PASS', 'FAIL')),
    operator VARCHAR(100) NOT NULL,                                            -- 人員
    note     VARCHAR(500),                                                     -- 說明
    acted_at TIMESTAMP WITH TIME ZONE NOT NULL                                 -- 時間
);
CREATE INDEX IF NOT EXISTS idx_loan_log ON equipment_loan_log (loan_id, id);

-- ════════════════════════════════════════════════════════════════
-- 五、員工與站點負責人資料表
-- ════════════════════════════════════════════════════════════════

-- 員工表：登入帳號與聯絡方式
CREATE TABLE IF NOT EXISTS employee (
    code            VARCHAR(20)  PRIMARY KEY,                                  -- 員工編號，登入時使用
    name            VARCHAR(50)  NOT NULL,                                     -- 姓名
    title           VARCHAR(50)  NOT NULL,                                     -- 職稱
    department_code VARCHAR(20)  NOT NULL REFERENCES department(code),         -- 部門
    team            CHAR(1)      CHECK (team IN ('A', 'B', 'C', 'D')),         -- 輪班的組別：A、B 日班，C、D 夜班；不輪班是 NULL
    extension       VARCHAR(10)  NOT NULL UNIQUE,                              -- 分機
    email           VARCHAR(100) NOT NULL UNIQUE,                              -- 電子郵件
    password_hash   VARCHAR(100) NOT NULL                                      -- BCrypt 雜湊，不存密碼原文
);

-- 站點負責表：每一種設備由哪些員工負責
CREATE TABLE IF NOT EXISTS station_owner (
    equipment_group VARCHAR(20) NOT NULL REFERENCES equipment_group(code),     -- 站點，等於設備種類
    employee_code   VARCHAR(20) NOT NULL REFERENCES employee(code),            -- 員工
    is_lead         BOOLEAN     NOT NULL DEFAULT FALSE,                        -- 是否為站點負責人
    PRIMARY KEY (equipment_group, employee_code)
);
-- 每一站只有一位負責人
CREATE UNIQUE INDEX IF NOT EXISTS uq_station_lead ON station_owner (equipment_group) WHERE is_lead;

-- ════════════════════════════════════════════════════════════════
-- 六、部門與設備（虛構，設備代碼要與 FabPulseSimulator 的設定一致）
-- ════════════════════════════════════════════════════════════════

INSERT INTO department (code, name) VALUES
    ('PHOTO', '黃光部'),
    ('ETCH', '蝕刻部'),
    ('DIFF', '擴散部'),
    ('THINFILM', '薄膜部'),
    ('RD', '研發部'),
    ('PIE', '製程整合部'),
    ('EE', '設備工程部')
ON CONFLICT DO NOTHING;

INSERT INTO equipment_group (code, name, department_code) VALUES
    ('LITHO', '曝光', 'PHOTO'),
    ('ETCH', '蝕刻', 'ETCH'),
    ('WET', '濕式清洗', 'DIFF'),
    ('FURN', '氧化爐管', 'DIFF'),
    ('IMP', '離子植入', 'DIFF'),
    ('CVD', '化學氣相沉積', 'THINFILM'),
    ('PVD', '物理氣相沉積', 'THINFILM'),
    ('CMP', '化學機械研磨', 'THINFILM')
ON CONFLICT DO NOTHING;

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
    ('WET-01', '濕式清洗機 1 號', 'LINE-04', 'G 區'),
    ('FURN-01', '氧化爐管 1 號', 'LINE-04', 'G 區'),
    ('PVD-02', '物理氣相沉積機 2 號', 'LINE-04', 'H 區'),
    ('IMP-02', '離子植入機 2 號', 'LINE-04', 'H 區')
ON CONFLICT DO NOTHING;

-- ════════════════════════════════════════════════════════════════
-- 七、員工與站點負責人（全部虛構，只在還沒有任何員工時寫入）
-- ════════════════════════════════════════════════════════════════
-- 員工編號是 E + 站點順序 + 兩碼流水號，例如 E101 是曝光站的負責人；分機是 6 + 編號的數字。
-- 每一站有一位負責人，以及四組輪班的作業員。所有帳號的密碼都是 123456，只供展示，正式使用前必須更換。

WITH staff AS (
    SELECT s.station, p.is_lead, p.team, p.name, p.title, s.no || LPAD(p.no::TEXT, 2, '0') AS number
    FROM (VALUES
        -- 站點、負責人、A 組、B 組、C 組、D 組
        (1, 'LITHO', '陳柏翰', '林雅婷', '黃志偉', '吳佩珊', '許文彬'),
        (2, 'ETCH', '張育誠', '李佳玲', '王建宏', '蔡宜君', '鄭凱文'),
        (3, 'WET', '劉彥廷', '謝淑芬', '洪俊傑', '郭怡安', '邱志豪'),
        (4, 'FURN', '曾冠霖', '廖美惠', '賴明哲', '徐靜怡', '周家榮'),
        (5, 'IMP', '葉承恩', '蘇婉婷', '莊宗翰', '江雅雯', '呂國華'),
        (6, 'CVD', '何宇軒', '羅心怡', '高俊宏', '蕭惠如', '潘信宏'),
        (7, 'PVD', '簡士傑', '朱曉萍', '鍾政達', '彭郁婷', '游家維'),
        (8, 'CMP', '詹博文', '胡雅琪', '施明宏', '沈佳蓉', '余振宇')
    ) AS s(no, station, lead, a, b, c, d)
    CROSS JOIN LATERAL (VALUES
        (1, true, NULL, s.lead, '設備工程師'),
        (2, false, 'A', s.a, '作業員'),
        (3, false, 'B', s.b, '作業員'),
        (4, false, 'C', s.c, '作業員'),
        (5, false, 'D', s.d, '作業員')
    ) AS p(no, is_lead, team, name, title)
    WHERE NOT EXISTS (SELECT 1 FROM employee)
), added AS (
    INSERT INTO employee (code, name, title, department_code, team, extension, email, password_hash)
    SELECT 'E' || number, staff.name, title, g.department_code, team, '6' || number, 'e' || number || '@fabpulse.example', '$2y$10$/QYbuChVuDfn2kHDCBMK7up5mFfvqTWSpoyxyLK6baFME16nafm8e'
    FROM staff JOIN equipment_group g ON g.code = staff.station
    UNION ALL
    SELECT 'admin', '系統管理員', '系統管理員', 'EE', NULL, '6000', 'admin@fabpulse.example', '$2y$10$/QYbuChVuDfn2kHDCBMK7up5mFfvqTWSpoyxyLK6baFME16nafm8e'
    WHERE NOT EXISTS (SELECT 1 FROM employee)
    RETURNING code
)
INSERT INTO station_owner (equipment_group, employee_code, is_lead)
SELECT staff.station, added.code, staff.is_lead FROM staff JOIN added ON added.code = 'E' || staff.number;

-- ════════════════════════════════════════════════════════════════
-- 八、製程流程（要與 FabPulseSimulator 的設定一致）
-- ════════════════════════════════════════════════════════════════
-- 簡化的 CMOS 前段流程；實際的流程有數百步，同一種設備會重複使用很多次。
-- 哪些步驟有等待時限，依據 docs/fab-scenarios.md 的文獻；分鐘數是配合展示速度的設定，不是真實製程的數值。

-- 標準時間取自 SMT2020 資料集兩個產品的加工時間中位數，算法見 docs/references.md
INSERT INTO process_step (step_no, name, equipment_group, recipe, max_queue_minutes, standard_minutes) VALUES
    (1, '爐管前清洗', 'WET', 'WET-PREOX', NULL, 18),
    (2, '墊氧化層成長', 'FURN', 'FURN-PADOX', 10, 449),
    (3, '氮化矽沉積', 'CVD', 'CVD-SIN', NULL, 46),
    (4, '淺溝槽曝光', 'LITHO', 'LITHO-STI', NULL, 66),
    (5, '淺溝槽蝕刻', 'ETCH', 'ETCH-STI', 10, 116),
    (6, '溝槽氧化物填充', 'CVD', 'CVD-OXFILL', NULL, 46),
    (7, '溝槽平坦化', 'CMP', 'CMP-STI', NULL, 64),
    (8, '井區曝光', 'LITHO', 'LITHO-WELL', NULL, 66),
    (9, '井區離子植入', 'IMP', 'IMP-WELL', NULL, 20),
    (10, '閘極氧化前清洗', 'WET', 'WET-PREGATE', NULL, 18),
    (11, '閘極氧化', 'FURN', 'FURN-GATEOX', 10, 449),
    (12, '多晶矽沉積', 'CVD', 'CVD-POLY', NULL, 71),
    (13, '閘極曝光', 'LITHO', 'LITHO-GATE', NULL, 66),
    (14, '閘極蝕刻', 'ETCH', 'ETCH-GATE', 10, 116),
    (15, '金屬沉積', 'PVD', 'PVD-METAL', NULL, 71),
    (16, '金屬平坦化', 'CMP', 'CMP-METAL', NULL, 64)
ON CONFLICT (step_no) DO UPDATE SET standard_minutes = EXCLUDED.standard_minutes
WHERE process_step.standard_minutes IS NULL;
ALTER TABLE process_step ALTER COLUMN standard_minutes SET NOT NULL;

-- ════════════════════════════════════════════════════════════════
-- 九、示範資料：最近 30 天的警報、事件、狀態歷史、借用與批次
-- ════════════════════════════════════════════════════════════════
-- 全部是虛構內容，時間以執行當下往回推算，事件編號以 demo- 開頭。
-- 只在還沒有任何事件時寫入，已經收過設備訊息的資料庫不會受影響。

-- 失聯、延遲、頻繁切換、超出管制界限的警報；停機警報在下方依狀態歷史建立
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
    ('WET-01', 'EVENT_DELAYED', 'MINOR', 'RESOLVED', '事件延遲 66 秒才送達', 12100, 12075, 'operator-03', 12060, 'operator-03', '網路壅塞，已恢復正常'),
    ('CVD-01', 'EQUIPMENT_OFFLINE', 'MAJOR', 'RESOLVED', '超過 30 秒沒有回報', 8730, NULL, NULL, 8726, 'system', '設備已恢復回報'),
    ('PVD-01', 'EQUIPMENT_OFFLINE', 'MAJOR', 'RESOLVED', '超過 30 秒沒有回報', 5760, 5758, 'operator-01', 5751, 'system', '設備已恢復回報'),
    ('LITHO-01', 'EQUIPMENT_OFFLINE', 'MAJOR', 'RESOLVED', '超過 30 秒沒有回報', 2880, NULL, NULL, 2877, 'system', '設備已恢復回報'),
    ('CMP-01', 'STATUS_FLAPPING', 'MAJOR', 'ACKNOWLEDGED', '5 分鐘內在 RUN 與 DOWN 之間切換 7 次', 300, 290, 'operator-02', NULL, NULL, NULL),
    ('ETCH-03', 'PROCESS_OUT_OF_CONTROL', 'MAJOR', 'RESOLVED', '溫度 69.4，管制界限 61.4～68.6', 9420, 9411, 'operator-01', 9350, 'operator-01', '已校正溫度感測器並重新確認'),
    ('CVD-01', 'PROCESS_OUT_OF_CONTROL', 'MAJOR', 'OPEN', '壓力 13.4，管制界限 10.8～13.2', 130, NULL, NULL, NULL, NULL, NULL),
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
            ('WET-01', 7, 14),
            ('FURN-01', 3, 20),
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

-- 設備借用：時間的單位是幾小時前，負數是之後；actual 是實際開始與歸還的時間
-- 要寫在批次之前，批次的加工紀錄才會避開借出的設備
INSERT INTO equipment_loan (equipment_id, department_code, purpose, reason, planned_start, planned_end, status,
                            started_at, returned_at, created_at)
SELECT e.id, d.department, d.purpose, d.reason, t.now - d.planned_start * INTERVAL '1 hour',
       t.now - d.planned_end * INTERVAL '1 hour', d.status, t.now - d.actual_start * INTERVAL '1 hour',
       t.now - d.actual_end * INTERVAL '1 hour', t.now - greatest(d.planned_start + 20, 5) * INTERVAL '1 hour'
FROM (VALUES
    ('LITHO-02', 'RD', 'PROCESS_DEVELOPMENT', '測試新光阻的曝光條件', 640, 628, 'RETURNED', 640, 627.2),
    ('CVD-01', 'EE', 'PREVENTIVE_MAINTENANCE', '每月腔體清潔與更換耗材', 566, 560, 'RETURNED', 565.8, 560.5),
    ('ETCH-02', 'PIE', 'PRODUCT_DEVELOPMENT', '新產品試作批的閘極蝕刻', 498, 490, 'RETURNED', 497.5, 488.6),
    ('IMP-02', 'EE', 'EQUIPMENT_VERIFICATION', '更換離子源後確認劑量', 431, 427, 'RETURNED', 431, 426.4),
    ('CMP-02', 'RD', 'PROCESS_DEVELOPMENT', '比較兩種研磨液的移除速率', 352, 342, 'RETURNED', 351.6, 341),
    ('PVD-01', 'EE', 'PREVENTIVE_MAINTENANCE', '更換靶材', 290, 282, 'RETURNED', 290, 281.7),
    ('LITHO-03', 'PIE', 'PRODUCT_DEVELOPMENT', '新產品試作批的淺溝槽曝光', 214, 206, 'RETURNED', 213.5, 203.9),
    ('ETCH-01', 'RD', 'PROCESS_DEVELOPMENT', '淺溝槽蝕刻深度的實驗', 165, 155, 'REJECTED', NULL, NULL),
    ('ETCH-03', 'RD', 'PROCESS_DEVELOPMENT', '淺溝槽蝕刻深度的實驗', 141, 129, 'RETURNED', 141, 129.8),
    ('CVD-02', 'EE', 'PREVENTIVE_MAINTENANCE', '每月腔體清潔與更換耗材', 94, 88, 'RETURNED', 94, 87.5),
    ('LITHO-01', 'PIE', 'PRODUCT_DEVELOPMENT', '試作批改期', 60, 54, 'CANCELLED', NULL, NULL),
    ('LITHO-02', 'RD', 'PROCESS_DEVELOPMENT', '新光阻第二輪測試', 20, 11, 'RETURNED', 20, 10.2),
    ('ETCH-03', 'RD', 'PROCESS_DEVELOPMENT', '比較兩種蝕刻氣體比例', 3, -6, 'IN_USE', 3, NULL),
    ('PVD-02', 'EE', 'PREVENTIVE_MAINTENANCE', '更換靶材', -30, -38, 'APPROVED', NULL, NULL),
    ('WET-01', 'PIE', 'PRODUCT_DEVELOPMENT', '新產品試作批的爐管前清洗', -20, -24, 'REQUESTED', NULL, NULL)
) AS d(code, department, purpose, reason, planned_start, planned_end, status, actual_start, actual_end)
CROSS JOIN (SELECT date_trunc('second', CURRENT_TIMESTAMP) AS now) t
JOIN equipment e ON e.equipment_code = d.code
WHERE NOT EXISTS (SELECT 1 FROM equipment_loan)
  AND NOT EXISTS (SELECT 1 FROM equipment_event WHERE event_id NOT LIKE 'demo-%')
ORDER BY d.planned_start DESC;

INSERT INTO equipment_loan_log (loan_id, action, operator, note, acted_at)
SELECT l.id, a.action, a.operator, a.note, a.acted_at
FROM equipment_loan l
CROSS JOIN LATERAL (VALUES
    ('REQUEST', 'engineer-01', NULL, l.created_at, true),
    ('APPROVE', 'manager-01', '不影響交期', l.created_at + INTERVAL '40 minutes', l.status NOT IN ('REQUESTED', 'REJECTED')),
    ('REJECT', 'manager-01', '同時段產能不足，請改借 ETCH-03', l.created_at + INTERVAL '40 minutes', l.status = 'REJECTED'),
    ('CANCEL', 'engineer-01', '試作批延後', l.created_at + INTERVAL '6 hours', l.status = 'CANCELLED'),
    ('START', 'engineer-01', NULL, l.started_at, l.started_at IS NOT NULL),
    ('FINISH', 'engineer-01', NULL, l.returned_at - INTERVAL '40 minutes', l.returned_at IS NOT NULL),
    ('FAIL', 'operator-02', '測試片微粒數偏高，重新清潔', l.returned_at - INTERVAL '20 minutes', l.returned_at IS NOT NULL AND l.id % 4 = 0),
    ('PASS', 'operator-02', '測試片在規格內', l.returned_at, l.returned_at IS NOT NULL)
) AS a(action, operator, note, acted_at, happened)
WHERE a.happened
  AND NOT EXISTS (SELECT 1 FROM equipment_loan_log)
  AND NOT EXISTS (SELECT 1 FROM equipment_event WHERE event_id NOT LIKE 'demo-%')
ORDER BY l.id, a.acted_at;

-- 批次：每 80 分鐘投入一批，大多數順利完成，少數被扣留
INSERT INTO lot (lot_code, status, current_step_no, hold_reason, hold_message, disposition, disposed_by, disposition_note,
                 started_at, last_progress_at)
SELECT 'DEMO-' || LPAD(n::TEXT, 4, '0'), COALESCE(d.status, 'COMPLETED'), COALESCE(d.step_no, 16), d.reason, d.message,
       d.disposition, d.operator, d.note, t.started_at, t.started_at
FROM generate_series(1, 130) AS n
CROSS JOIN LATERAL (
    SELECT date_trunc('second', CURRENT_TIMESTAMP) - (120 + (130 - n) * 80) * INTERVAL '1 minute' AS started_at
) t
LEFT JOIN (VALUES
    -- step_no 是被扣留時等待或正在進行的步驟
    (17, 'CLOSED', 11, 'QUEUE_TIME_EXCEEDED', '超過 10 分鐘還沒開始第 11 步（閘極氧化）', 'SCRAP', 'operator-02', '表面已生成原生氧化層，閘極氧化層厚度無法保證'),
    (58, 'CLOSED', 14, 'MISPROCESS', '第 14 步的配方應該是 ETCH-GATE，實際使用 ETCH-STI', 'SCRAP', 'operator-03', '閘極蝕刻深度錯誤，無法重工'),
    (83, 'CLOSED', 2, 'QUEUE_TIME_EXCEEDED', '超過 10 分鐘還沒開始第 2 步（墊氧化層成長）', 'USE_AS_IS', 'operator-02', '量測氧化層厚度在規格內'),
    (102, 'CLOSED', 7, 'STALLED', '第 7 步超過 30 分鐘沒有進度，請確認晶圓實際的位置', 'USE_AS_IS', 'operator-01', '晶圓在設備旁等待，已確認數量正確'),
    (124, 'HOLD', 9, 'MISPROCESS', '第 9 步的配方應該是 IMP-WELL，實際使用 IMP-TEST', NULL, NULL, NULL),
    (128, 'HOLD', 11, 'QUEUE_TIME_EXCEEDED', '超過 10 分鐘還沒開始第 11 步（閘極氧化）', NULL, NULL, NULL)
) AS d(lot_no, status, step_no, reason, message, disposition, operator, note) ON d.lot_no = n
WHERE NOT EXISTS (SELECT 1 FROM lot)
  AND NOT EXISTS (SELECT 1 FROM equipment_event WHERE event_id NOT LIKE 'demo-%')
ORDER BY n;

-- 批次加工紀錄：真實的 1 小時縮成 1 分鐘，步驟之間等待 1 到 5 分鐘；同種設備輪流使用，優先選擇當時正在運轉的
INSERT INTO lot_step (lot_id, step_no, equipment_id, recipe, started_at, ended_at, due_at)
SELECT l.id, p.step_no, e.id,
       CASE WHEN l.hold_reason = 'MISPROCESS' AND p.step_no = l.current_step_no
            THEN split_part(l.hold_message, '實際使用 ', 2) ELSE p.recipe END,
       t.started_at, t.ended_at, t.ended_at
FROM lot l
JOIN (SELECT *, sum(standard_minutes) OVER (ORDER BY step_no) - standard_minutes AS minutes_before FROM process_step) p
  ON p.step_no < l.current_step_no OR l.status = 'COMPLETED' OR l.hold_reason = 'MISPROCESS' AND p.step_no = l.current_step_no
CROSS JOIN LATERAL (
    SELECT b.started_at, b.started_at + p.standard_minutes * INTERVAL '1 second' AS ended_at
    FROM (SELECT l.started_at + p.minutes_before * INTERVAL '1 second'
                 + ((p.step_no - 1) * 3 + l.id * p.step_no % 3
                    -- 這一批在第 4 步後重工，後面的步驟往後延
                    + CASE WHEN l.lot_code = 'DEMO-0041' AND p.step_no > 4 THEN 56 ELSE 0 END) * INTERVAL '1 minute' AS started_at) b
) t
CROSS JOIN LATERAL (
    SELECT q.id FROM equipment q
    LEFT JOIN equipment_status_history h ON h.equipment_id = q.id AND h.started_at <= t.started_at
                                            AND (h.ended_at IS NULL OR h.ended_at > t.started_at)
    WHERE q.equipment_code LIKE p.equipment_group || '-%'
      AND NOT EXISTS (SELECT 1 FROM equipment_loan b
                      WHERE b.equipment_id = q.id AND b.started_at < t.ended_at
                        AND (b.returned_at IS NULL OR b.returned_at > t.started_at))
    ORDER BY h.new_status = 'RUN' DESC NULLS LAST, (q.id + l.id + p.step_no) % 3, q.id
    LIMIT 1
) e
WHERE l.lot_code LIKE 'DEMO-%'
  AND NOT EXISTS (SELECT 1 FROM lot_step)
ORDER BY t.started_at;

-- 重工：曝光後太久沒有蝕刻，去除光阻後重新曝光
WITH rework AS (
    INSERT INTO lot_rework (lot_id, step_no, hold_reason, held_at, operator, note, reworked_at)
    SELECT s.lot_id, s.step_no, 'QUEUE_TIME_EXCEEDED', s.ended_at + INTERVAL '11 minutes', 'operator-01', '去除光阻後重新曝光', s.ended_at + INTERVAL '40 minutes'
    FROM lot_step s JOIN lot l ON l.id = s.lot_id
    WHERE l.lot_code = 'DEMO-0041' AND l.status = 'COMPLETED' AND s.step_no = 4 AND NOT EXISTS (SELECT 1 FROM lot_rework)
    RETURNING lot_id, step_no, reworked_at
)
INSERT INTO lot_step (lot_id, step_no, equipment_id, recipe, started_at, ended_at, due_at)
SELECT s.lot_id, s.step_no, s.equipment_id, s.recipe, t.started_at, t.ended_at, t.ended_at
FROM rework r JOIN lot_step s ON s.lot_id = r.lot_id AND s.step_no = r.step_no
CROSS JOIN LATERAL (SELECT r.reworked_at + INTERVAL '10 minutes' AS started_at,
                           r.reworked_at + INTERVAL '10 minutes' + (s.ended_at - s.started_at) AS ended_at) t;

-- 光阻：每 8 小時換一個批號；三天前的其中一批後來發現不合格
INSERT INTO material_lot (code, first_used_at)
SELECT m.code, min(s.started_at)
FROM lot_step s
JOIN lot l ON l.id = s.lot_id AND l.lot_code LIKE 'DEMO-%'
JOIN process_step p ON p.step_no = s.step_no AND p.equipment_group = 'LITHO'
CROSS JOIN LATERAL (
    SELECT 'PR-' || to_char(s.started_at AT TIME ZONE 'UTC', 'YYMMDD') || '-'
           || (extract(hour FROM s.started_at AT TIME ZONE 'UTC')::INTEGER / 8 + 1) AS code
) m
WHERE NOT EXISTS (SELECT 1 FROM material_lot)
GROUP BY m.code;

UPDATE lot_step s
SET material_code = m.code
FROM material_lot m, lot l, process_step p
WHERE l.id = s.lot_id AND l.lot_code LIKE 'DEMO-%' AND p.step_no = s.step_no AND p.equipment_group = 'LITHO'
  AND s.material_code IS NULL
  AND m.code = 'PR-' || to_char(s.started_at AT TIME ZONE 'UTC', 'YYMMDD') || '-'
               || (extract(hour FROM s.started_at AT TIME ZONE 'UTC')::INTEGER / 8 + 1);

UPDATE material_lot
SET blocked_at = date_trunc('second', CURRENT_TIMESTAMP) - INTERVAL '2 days', blocked_by = 'operator-03',
    block_reason = '供應商通知這一批的光阻成分不合格'
WHERE code = 'PR-' || to_char((CURRENT_TIMESTAMP - INTERVAL '3 days') AT TIME ZONE 'UTC', 'YYMMDD') || '-2'
  AND NOT EXISTS (SELECT 1 FROM material_lot WHERE blocked_at IS NOT NULL)
  AND EXISTS (SELECT 1 FROM lot WHERE lot_code LIKE 'DEMO-%' AND last_progress_at = started_at);

-- 依加工紀錄補上批次的完成、扣留與判定時間
UPDATE lot l
SET last_progress_at = CASE WHEN l.hold_reason = 'MISPROCESS' THEN s.started_at ELSE s.ended_at END,
    completed_at     = CASE WHEN l.status = 'COMPLETED' THEN s.ended_at END,
    queue_deadline   = CASE WHEN l.hold_reason = 'QUEUE_TIME_EXCEEDED' THEN s.ended_at + INTERVAL '10 minutes' END,
    held_at          = h.held_at,
    disposed_at      = CASE WHEN l.status = 'CLOSED' THEN h.held_at + INTERVAL '35 minutes' END
FROM (SELECT DISTINCT ON (lot_id) lot_id, started_at, ended_at FROM lot_step ORDER BY lot_id, step_no DESC) s
CROSS JOIN LATERAL (
    SELECT CASE hold_reason WHEN 'MISPROCESS' THEN s.started_at
                                    WHEN 'QUEUE_TIME_EXCEEDED' THEN s.ended_at + INTERVAL '11 minutes'
                                    WHEN 'STALLED' THEN s.ended_at + INTERVAL '30 minutes' END AS held_at
    FROM lot WHERE id = s.lot_id
) h
WHERE s.lot_id = l.id AND l.lot_code LIKE 'DEMO-%' AND l.last_progress_at = l.started_at;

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

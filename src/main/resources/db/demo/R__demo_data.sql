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

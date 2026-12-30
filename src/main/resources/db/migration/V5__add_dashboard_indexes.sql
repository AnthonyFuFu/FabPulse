-- 儀表板：最近一段時間收到的事件，以及所有設備最近的狀態變化
CREATE INDEX ix_equipment_event_received_at ON equipment_event (received_at DESC);
CREATE INDEX ix_status_history_started_at ON equipment_status_history (started_at DESC, id DESC);

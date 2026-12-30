package com.fabpulse.support;

import org.springframework.jdbc.core.simple.JdbcClient;

public final class TestDatabase {

	private TestDatabase() {
	}

	/** 清掉事件與警報（包含示範資料），設備回到剛登記的狀態。 */
	public static void reset(JdbcClient jdbc) {
		jdbc.sql("TRUNCATE alarm, equipment_status_history, equipment_event, rejected_message").update();
		jdbc.sql("""
				UPDATE equipment SET current_status = 'UNKNOWN', last_event_at = NULL, last_received_at = NULL,
				                     last_sequence = NULL
				""").update();
	}

}

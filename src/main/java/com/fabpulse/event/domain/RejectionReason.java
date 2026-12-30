package com.fabpulse.event.domain;

public enum RejectionReason {

	/** 不是有效的 JSON。 */
	INVALID_JSON,
	/** 缺少必要欄位或欄位值無效。 */
	INVALID_FIELD,
	/** 訊息內容的產線或設備與 topic 不一致。 */
	TOPIC_MISMATCH,
	/** 產線上沒有登記這台設備。 */
	UNKNOWN_EQUIPMENT,
	/** 格式正確，但資料庫無法保存內容。 */
	UNSTORABLE_CONTENT

}

package com.fabpulse.event.mqtt;

/** 事件 topic：fabpulse/line/{lineId}/equipment/{equipmentId}/events。 */
record EquipmentTopic(String lineId, String equipmentId) {

	static final String FILTER = "fabpulse/line/+/equipment/+/events";

	/** 訂閱條件已保證層數與固定文字，這裡只取出代碼。 */
	static EquipmentTopic parse(String topic) {
		String[] levels = topic.split("/", -1);
		return new EquipmentTopic(levels[2], levels[4]);
	}

}

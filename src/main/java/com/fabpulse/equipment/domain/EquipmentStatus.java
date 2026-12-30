package com.fabpulse.equipment.domain;

public enum EquipmentStatus {

	RUN, IDLE, DOWN,
	/** 由系統判定（尚未收到資料或超過回報期限），設備不能自行回報。 */
	UNKNOWN

}

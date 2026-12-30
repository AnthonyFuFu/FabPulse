package com.fabpulse.lot.domain;

import java.time.Duration;
import java.time.Instant;

import com.fabpulse.equipment.domain.Equipment;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** 製程流程的一步；內容由 fabpulse.sql 建立，程式只讀取。 */
@Entity
@Table(name = "process_step")
public class ProcessStep {

	@Id
	private Integer stepNo;

	@Column(nullable = false, length = 100)
	private String name;

	@Column(nullable = false, length = 20)
	private String equipmentGroup;

	@Column(nullable = false, length = 50)
	private String recipe;

	private Integer maxQueueMinutes;

	/** 真實工廠加工一批的標準時間。 */
	@Column(nullable = false)
	private Integer standardMinutes;

	protected ProcessStep() {
	}

	/** 設備代碼的開頭就是設備種類，例如 ETCH-01。 */
	public boolean accepts(Equipment equipment) {
		return equipment.getEquipmentCode().startsWith(equipmentGroup + "-");
	}

	/** 最晚開始這一步的時間；沒有限制時是 null。 */
	public Instant deadlineAfter(Instant previousEndedAt) {
		return maxQueueMinutes == null ? null : previousEndedAt.plus(Duration.ofMinutes(maxQueueMinutes));
	}

	/** 依標準時間應該完成的時間；hourLength 是標準時間的 1 小時在系統裡代表多久。 */
	public Instant dueAfter(Instant startedAt, Duration hourLength) {
		return startedAt.plus(hourLength.multipliedBy(standardMinutes).dividedBy(60));
	}

	public Integer getStepNo() {
		return stepNo;
	}

	public String getName() {
		return name;
	}

	public String getEquipmentGroup() {
		return equipmentGroup;
	}

	public int getStandardMinutes() {
		return standardMinutes;
	}

	public String getRecipe() {
		return recipe;
	}

}

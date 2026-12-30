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

	public Integer getStepNo() {
		return stepNo;
	}

	public String getName() {
		return name;
	}

	public String getEquipmentGroup() {
		return equipmentGroup;
	}

	public String getRecipe() {
		return recipe;
	}

}

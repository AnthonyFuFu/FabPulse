package com.fabpulse.lot.domain;

import java.time.Instant;

import com.fabpulse.equipment.domain.Equipment;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/** 批次實際做過的一步，用來追查哪些批次經過哪一台設備。 */
@Entity
@Table(name = "lot_step")
public class LotStep {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "lot_id")
	private Lot lot;

	@Column(nullable = false)
	private int stepNo;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "equipment_id")
	private Equipment equipment;

	/** 設備回報實際使用的配方。 */
	@Column(nullable = false, length = 50)
	private String recipe;

	/** 使用的原料批號；沒有回報原料時是 null。 */
	@Column(length = 50)
	private String materialCode;

	@Column(nullable = false)
	private Instant startedAt;

	private Instant endedAt;

	/** 依標準時間應該完成的時間；加入計時之前的紀錄是 null。 */
	private Instant dueAt;

	protected LotStep() {
	}

	public LotStep(Lot lot, int stepNo, Equipment equipment, String recipe, String materialCode, Instant startedAt,
			Instant dueAt) {
		this.lot = lot;
		this.stepNo = stepNo;
		this.equipment = equipment;
		this.recipe = recipe;
		this.materialCode = materialCode;
		this.startedAt = startedAt;
		this.dueAt = dueAt;
	}

	public void end(Instant at) {
		endedAt = at;
	}

	public Lot getLot() {
		return lot;
	}

	public int getStepNo() {
		return stepNo;
	}

}

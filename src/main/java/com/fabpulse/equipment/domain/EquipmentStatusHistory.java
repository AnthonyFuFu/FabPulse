package com.fabpulse.equipment.domain;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/** 設備的一段狀態；endedAt 是空的代表目前仍是這個狀態。 */
@Entity
@Table(name = "equipment_status_history")
public class EquipmentStatusHistory {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "equipment_id")
	private Equipment equipment;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private EquipmentStatus previousStatus;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private EquipmentStatus newStatus;

	/** 造成改變的事件；由系統判定失聯時是空的。 */
	private Long eventId;

	@Column(nullable = false)
	private Instant startedAt;

	private Instant endedAt;

	protected EquipmentStatusHistory() {
	}

	public EquipmentStatusHistory(Equipment equipment, EquipmentStatus previousStatus, EquipmentStatus newStatus,
			Long eventId, Instant startedAt) {
		this.equipment = equipment;
		this.previousStatus = previousStatus;
		this.newStatus = newStatus;
		this.eventId = eventId;
		this.startedAt = startedAt;
	}

	public void end(Instant at) {
		endedAt = at;
	}

	public EquipmentStatus getPreviousStatus() {
		return previousStatus;
	}

	public EquipmentStatus getNewStatus() {
		return newStatus;
	}

	public Instant getStartedAt() {
		return startedAt;
	}

	public Instant getEndedAt() {
		return endedAt;
	}

}

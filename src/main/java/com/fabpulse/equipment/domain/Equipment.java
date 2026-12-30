package com.fabpulse.equipment.domain;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.UpdateTimestamp;

@Entity
@Table(name = "equipment")
public class Equipment {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, unique = true, length = 50)
	private String equipmentCode;

	@Column(nullable = false, length = 100)
	private String name;

	@Column(nullable = false, length = 50)
	private String lineId;

	@Column(length = 100)
	private String location;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private EquipmentStatus currentStatus;

	private Instant lastEventAt;

	private Instant lastReceivedAt;

	private Long lastSequence;

	@UpdateTimestamp
	private Instant updatedAt;

	protected Equipment() {
	}

	/**
	 * 事件是否比目前狀態的依據更新。
	 *
	 * <p>
	 * 序號與時間都沒有比較新才算舊事件。只有其中一個較小時仍然採用，避免設備重設序號或校正時鐘後，所有事件都被當成舊的。
	 */
	public boolean isNewer(Instant occurredAt, long sequence) {
		return lastEventAt == null || lastSequence == null || sequence > lastSequence || occurredAt.isAfter(lastEventAt);
	}

	/** 收到任何有效訊息都代表設備在線，即使是遲到的舊事件。 */
	public void recordReceived(Instant receivedAt) {
		if (lastReceivedAt == null || receivedAt.isAfter(lastReceivedAt)) {
			lastReceivedAt = receivedAt;
		}
	}

	public void recordApplied(Instant occurredAt, long sequence) {
		lastEventAt = occurredAt;
		lastSequence = sequence;
	}

	public void changeStatus(EquipmentStatus status) {
		currentStatus = status;
	}

	public Long getId() {
		return id;
	}

	public String getEquipmentCode() {
		return equipmentCode;
	}

	public String getName() {
		return name;
	}

	public String getLineId() {
		return lineId;
	}

	public String getLocation() {
		return location;
	}

	public EquipmentStatus getCurrentStatus() {
		return currentStatus;
	}

	public Instant getLastEventAt() {
		return lastEventAt;
	}

	public Instant getLastReceivedAt() {
		return lastReceivedAt;
	}

}

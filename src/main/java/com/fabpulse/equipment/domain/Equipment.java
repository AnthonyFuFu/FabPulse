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

	protected Equipment() {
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

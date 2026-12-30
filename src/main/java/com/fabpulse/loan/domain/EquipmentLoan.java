package com.fabpulse.loan.domain;

import java.time.Instant;

import com.fabpulse.equipment.domain.Equipment;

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

/** 一個部門借用一台設備的申請與目前進度。 */
@Entity
@Table(name = "equipment_loan")
public class EquipmentLoan {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "equipment_id")
	private Equipment equipment;

	@Column(nullable = false, length = 20)
	private String departmentCode;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 30)
	private LoanPurpose purpose;

	@Column(nullable = false, length = 500)
	private String reason;

	@Column(nullable = false)
	private Instant plannedStart;

	@Column(nullable = false)
	private Instant plannedEnd;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private LoanStatus status = LoanStatus.REQUESTED;

	private Instant startedAt;

	private Instant returnedAt;

	protected EquipmentLoan() {
	}

	public EquipmentLoan(Equipment equipment, String departmentCode, LoanPurpose purpose, String reason,
			Instant plannedStart, Instant plannedEnd) {
		this.equipment = equipment;
		this.departmentCode = departmentCode;
		this.purpose = purpose;
		this.reason = reason;
		this.plannedStart = plannedStart;
		this.plannedEnd = plannedEnd;
	}

	public void apply(LoanAction action, Instant at) {
		status = action.result();
		if (status == LoanStatus.IN_USE) {
			startedAt = at;
		}
		else if (status == LoanStatus.RETURNED) {
			returnedAt = at;
		}
	}

	public Long getId() {
		return id;
	}

	public Equipment getEquipment() {
		return equipment;
	}

	public LoanPurpose getPurpose() {
		return purpose;
	}

	public Instant getPlannedStart() {
		return plannedStart;
	}

	public Instant getPlannedEnd() {
		return plannedEnd;
	}

	public LoanStatus getStatus() {
		return status;
	}

}

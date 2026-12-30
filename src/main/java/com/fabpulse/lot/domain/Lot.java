package com.fabpulse.lot.domain;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** 一批一起加工的晶圓。 */
@Entity
@Table(name = "lot")
public class Lot {

	private static final int WAFERS_PER_LOT = 25;

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, unique = true, length = 50)
	private String lotCode;

	@Column(nullable = false)
	private int waferCount = WAFERS_PER_LOT;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private LotStatus status = LotStatus.WAITING;

	/** 等待或正在進行的步驟。 */
	@Column(nullable = false)
	private int currentStepNo;

	private Instant queueDeadline;

	@Enumerated(EnumType.STRING)
	@Column(length = 30)
	private HoldReason holdReason;

	@Column(length = 500)
	private String holdMessage;

	private Instant heldAt;

	@Enumerated(EnumType.STRING)
	@Column(length = 20)
	private Disposition disposition;

	@Column(length = 100)
	private String disposedBy;

	private Instant disposedAt;

	@Column(length = 500)
	private String dispositionNote;

	@Column(nullable = false)
	private Instant startedAt;

	@Column(nullable = false)
	private Instant lastProgressAt;

	private Instant completedAt;

	protected Lot() {
	}

	public Lot(String lotCode, int firstStepNo, Instant startedAt) {
		this.lotCode = lotCode;
		this.currentStepNo = firstStepNo;
		this.startedAt = startedAt;
		this.lastProgressAt = startedAt;
	}

	public void startStep(int stepNo, Instant at) {
		status = LotStatus.PROCESSING;
		currentStepNo = stepNo;
		queueDeadline = null;
		lastProgressAt = at;
	}

	public void waitFor(ProcessStep next, Instant previousEndedAt) {
		status = LotStatus.WAITING;
		currentStepNo = next.getStepNo();
		queueDeadline = next.deadlineAfter(previousEndedAt);
		lastProgressAt = previousEndedAt;
	}

	public void complete(Instant at) {
		status = LotStatus.COMPLETED;
		lastProgressAt = at;
		completedAt = at;
	}

	public void hold(HoldReason reason, String message, Instant at) {
		status = LotStatus.HOLD;
		holdReason = reason;
		holdMessage = message;
		heldAt = at;
	}

	public void dispose(Disposition decision, String operator, String note, Instant at) {
		status = LotStatus.CLOSED;
		disposition = decision;
		disposedBy = operator;
		dispositionNote = note;
		disposedAt = at;
	}

	/** 回到指定的步驟重新等待；扣留的內容另外保存在 lot_rework。 */
	public void rework(ProcessStep step, Instant at) {
		waitFor(step, at);
		holdReason = null;
		holdMessage = null;
		heldAt = null;
	}

	public boolean isInProcess() {
		return status == LotStatus.WAITING || status == LotStatus.PROCESSING;
	}

	public Long getId() {
		return id;
	}

	public String getLotCode() {
		return lotCode;
	}

	public LotStatus getStatus() {
		return status;
	}

	public int getCurrentStepNo() {
		return currentStepNo;
	}

	public Instant getQueueDeadline() {
		return queueDeadline;
	}

	public HoldReason getHoldReason() {
		return holdReason;
	}

	public Instant getHeldAt() {
		return heldAt;
	}

	public Instant getLastProgressAt() {
		return lastProgressAt;
	}

}

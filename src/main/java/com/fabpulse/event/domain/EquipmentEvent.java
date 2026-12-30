package com.fabpulse.event.domain;

import java.time.Instant;

import com.fabpulse.equipment.domain.Equipment;
import com.fabpulse.equipment.domain.EquipmentStatus;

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

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "equipment_event")
public class EquipmentEvent {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, unique = true, length = 100)
	private String eventId;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "equipment_id")
	private Equipment equipment;

	@Column(nullable = false, length = 50)
	private String lineId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 30)
	private EventType eventType;

	@Enumerated(EnumType.STRING)
	@Column(length = 20)
	private EquipmentStatus reportedStatus;

	@Column(nullable = false)
	private Instant occurredAt;

	@Column(nullable = false)
	private Instant receivedAt;

	@Column(nullable = false)
	private long sequence;

	/** 收到的原始訊息。 */
	@JdbcTypeCode(SqlTypes.JSON)
	@Column(nullable = false)
	private String payloadJson;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private ProcessingStatus processingStatus;

	protected EquipmentEvent() {
	}

	public EquipmentEvent(Equipment equipment, String eventId, EventType eventType, EquipmentStatus reportedStatus,
			Instant occurredAt, Instant receivedAt, long sequence, String payloadJson,
			ProcessingStatus processingStatus) {
		this.equipment = equipment;
		this.lineId = equipment.getLineId();
		this.eventId = eventId;
		this.eventType = eventType;
		this.reportedStatus = reportedStatus;
		this.occurredAt = occurredAt;
		this.receivedAt = receivedAt;
		this.sequence = sequence;
		this.payloadJson = payloadJson;
		this.processingStatus = processingStatus;
	}

	public Long getId() {
		return id;
	}

	public String getEventId() {
		return eventId;
	}

	public EventType getEventType() {
		return eventType;
	}

	public EquipmentStatus getReportedStatus() {
		return reportedStatus;
	}

	public Instant getOccurredAt() {
		return occurredAt;
	}

	public Instant getReceivedAt() {
		return receivedAt;
	}

	public long getSequence() {
		return sequence;
	}

	public ProcessingStatus getProcessingStatus() {
		return processingStatus;
	}

	public String getPayloadJson() {
		return payloadJson;
	}

}

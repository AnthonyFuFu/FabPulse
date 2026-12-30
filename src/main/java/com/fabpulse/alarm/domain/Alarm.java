package com.fabpulse.alarm.domain;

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
import jakarta.persistence.Version;

import org.hibernate.annotations.UpdateTimestamp;

@Entity
@Table(name = "alarm")
public class Alarm {

	private static final int MAX_CODE_LENGTH = 50;

	private static final int MAX_MESSAGE_LENGTH = 500;

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "equipment_id")
	private Equipment equipment;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 30)
	private AlarmType alarmType;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private AlarmSeverity severity;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private AlarmStatus status = AlarmStatus.OPEN;

	@Column(length = MAX_CODE_LENGTH)
	private String alarmCode;

	@Column(nullable = false, length = MAX_MESSAGE_LENGTH)
	private String message;

	@Column(nullable = false)
	private Instant openedAt;

	private Instant acknowledgedAt;

	@Column(length = 100)
	private String acknowledgedBy;

	private Instant resolvedAt;

	@Column(length = 100)
	private String resolvedBy;

	@Column(length = 500)
	private String resolutionNote;

	@UpdateTimestamp
	private Instant updatedAt;

	/** 避免兩個人同時處理同一筆警報。 */
	@Version
	private long version;

	protected Alarm() {
	}

	public Alarm(Equipment equipment, AlarmType alarmType, String alarmCode, String message, Instant openedAt) {
		this.equipment = equipment;
		this.alarmType = alarmType;
		this.severity = alarmType.severity();
		this.alarmCode = shorten(alarmCode, MAX_CODE_LENGTH);
		this.message = shorten(message, MAX_MESSAGE_LENGTH);
		this.openedAt = openedAt;
	}

	public void acknowledge(String operator, Instant at) {
		status = AlarmStatus.ACKNOWLEDGED;
		acknowledgedBy = operator;
		acknowledgedAt = at;
	}

	public void resolve(String operator, String note, Instant at) {
		status = AlarmStatus.RESOLVED;
		resolvedBy = operator;
		resolutionNote = note;
		resolvedAt = at;
	}

	/** 代碼與說明來自設備訊息，長度不受控制。 */
	private static String shorten(String text, int maxLength) {
		return text == null || text.length() <= maxLength ? text : text.substring(0, maxLength);
	}

	public Long getId() {
		return id;
	}

	public Equipment getEquipment() {
		return equipment;
	}

	public AlarmType getAlarmType() {
		return alarmType;
	}

	public AlarmSeverity getSeverity() {
		return severity;
	}

	public AlarmStatus getStatus() {
		return status;
	}

	public String getAlarmCode() {
		return alarmCode;
	}

	public String getMessage() {
		return message;
	}

	public Instant getOpenedAt() {
		return openedAt;
	}

	public Instant getAcknowledgedAt() {
		return acknowledgedAt;
	}

	public String getAcknowledgedBy() {
		return acknowledgedBy;
	}

	public Instant getResolvedAt() {
		return resolvedAt;
	}

	public String getResolvedBy() {
		return resolvedBy;
	}

	public String getResolutionNote() {
		return resolutionNote;
	}

}

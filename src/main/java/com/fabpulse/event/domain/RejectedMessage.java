package com.fabpulse.event.domain;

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
@Table(name = "rejected_message")
public class RejectedMessage {

	private static final int MAX_TOPIC_LENGTH = 500;

	private static final int MAX_DETAIL_LENGTH = 500;

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, length = MAX_TOPIC_LENGTH)
	private String topic;

	@Column(nullable = false, columnDefinition = "text")
	private String payload;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 30)
	private RejectionReason reason;

	@Column(nullable = false, length = MAX_DETAIL_LENGTH)
	private String detail;

	@Column(nullable = false)
	private Instant receivedAt;

	protected RejectedMessage() {
	}

	public RejectedMessage(String topic, String payload, RejectionReason reason, String detail, Instant receivedAt) {
		this.topic = storable(topic, MAX_TOPIC_LENGTH);
		this.payload = storable(payload, Integer.MAX_VALUE);
		this.reason = reason;
		this.detail = storable(detail, MAX_DETAIL_LENGTH);
		this.receivedAt = receivedAt;
	}

	public RejectionReason getReason() {
		return reason;
	}

	public String getPayload() {
		return payload;
	}

	/** PostgreSQL 的文字欄位不能保存 NUL 字元。 */
	private static String storable(String text, int maxLength) {
		String cleaned = text.replace('\0', '\uFFFD');
		return cleaned.length() <= maxLength ? cleaned : cleaned.substring(0, maxLength);
	}

}

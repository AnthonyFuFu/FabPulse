package com.fabpulse.event.service;

import com.fabpulse.event.domain.RejectionReason;

/** 訊息本身有問題，重試也不會成功。 */
class RejectedMessageException extends RuntimeException {

	private final RejectionReason reason;

	RejectedMessageException(RejectionReason reason, String detail) {
		// 說明可能引用訊息原文，去掉換行等控制字元，避免偽造或弄亂 log
		super(detail.replaceAll("\\p{Cntrl}+", " "));
		this.reason = reason;
	}

	RejectionReason reason() {
		return reason;
	}

}

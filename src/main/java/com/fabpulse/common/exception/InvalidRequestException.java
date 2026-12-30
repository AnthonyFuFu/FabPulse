package com.fabpulse.common.exception;

/** 欄位格式都正確，但組合起來不合理，例如開始時間比結束時間晚。 */
public class InvalidRequestException extends RuntimeException {

	public InvalidRequestException(String message) {
		super(message);
	}

}

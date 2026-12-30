package com.fabpulse.common.exception;

/** 目前的狀態不允許這個操作；訊息會直接回傳給使用者。 */
public class ConflictException extends RuntimeException {

	public ConflictException(String message) {
		super(message);
	}

}

package com.fabpulse.common.exception;

/** 訊息會直接回傳給使用者。 */
public class ResourceNotFoundException extends RuntimeException {

	public ResourceNotFoundException(String message) {
		super(message);
	}

}

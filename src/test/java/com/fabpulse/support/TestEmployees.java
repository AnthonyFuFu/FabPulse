package com.fabpulse.support;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;

import com.fabpulse.employee.domain.SignedInEmployee;

import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** 測試時代表已經登入的員工。 */
public final class TestEmployees {

	/** 操作紀錄裡的人員。 */
	public static final String OPERATOR = "E901 測試員";

	private TestEmployees() {
	}

	public static RequestPostProcessor signedIn() {
		return user(new SignedInEmployee("E901", "測試員", "unused"));
	}

}

package com.fabpulse.employee.domain;

import java.util.List;

import org.springframework.security.core.userdetails.User;

/** 登入中的員工，存在伺服器的 session。 */
public class SignedInEmployee extends User {

	private static final long serialVersionUID = 1L;

	private final String name;

	public SignedInEmployee(String code, String name, String passwordHash) {
		super(code, passwordHash, List.of());
		this.name = name;
	}

	public String getName() {
		return name;
	}

	/** 寫進操作紀錄的人員；同名時靠員工編號分辨。 */
	public String label() {
		return getUsername() + " " + name;
	}

}

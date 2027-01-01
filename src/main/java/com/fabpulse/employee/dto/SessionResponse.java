package com.fabpulse.employee.dto;

import com.fabpulse.employee.domain.SignedInEmployee;

/** employee 是 null 代表還沒登入。 */
public record SessionResponse(Person employee) {

	public static SessionResponse of(SignedInEmployee employee) {
		return new SessionResponse(employee == null ? null : new Person(employee.getUsername(), employee.getName()));
	}

	public record Person(String employeeId, String name) {

	}

}

package com.fabpulse.employee.dto;

import java.util.List;

import com.fabpulse.employee.domain.Shift;
import com.fabpulse.employee.domain.Team;

/** 每一站由誰負責，以及現在輪到哪一組值班。 */
public record StationsResponse(Shift shift, List<Station> stations) {

	public record Station(String code, String name, String department, List<String> equipmentIds, List<Step> steps,
			List<Contact> contacts) {

	}

	public record Step(int stepNo, String name) {

	}

	/** team 是 null 代表不輪班。 */
	public record Contact(String employeeId, String name, String title, Team team, String extension, String email,
			boolean lead, boolean onDuty) {

	}

}

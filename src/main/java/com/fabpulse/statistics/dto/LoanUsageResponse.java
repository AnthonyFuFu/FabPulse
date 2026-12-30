package com.fabpulse.statistics.dto;

import java.time.Instant;
import java.util.List;

/** 一段時間內各部門借用設備的時間；equipmentSeconds 是全部設備在這段時間的總秒數。 */
public record LoanUsageResponse(Instant from, Instant to, long equipmentSeconds, long engineeringSeconds,
		long maintenanceSeconds, List<DepartmentUsage> departments) {

	public record DepartmentUsage(String department, long loanCount, long seconds) {

	}

}

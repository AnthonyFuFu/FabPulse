package com.fabpulse.employee.service;

import com.fabpulse.employee.domain.SignedInEmployee;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

/** 登入時依員工編號查詢帳號，不分大小寫。 */
@Service
public class EmployeeAccounts implements UserDetailsService {

	private final JdbcClient jdbc;

	public EmployeeAccounts(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public UserDetails loadUserByUsername(String employeeCode) {
		return jdbc.sql("SELECT code, name, password_hash FROM employee WHERE lower(code) = lower(:code)")
			.param("code", employeeCode.strip())
			.query((row, number) -> new SignedInEmployee(row.getString("code"), row.getString("name"),
					row.getString("password_hash")))
			.optional()
			.orElseThrow(() -> new UsernameNotFoundException("找不到員工"));
	}

}

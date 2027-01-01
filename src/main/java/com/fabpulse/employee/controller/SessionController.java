package com.fabpulse.employee.controller;

import com.fabpulse.employee.domain.SignedInEmployee;
import com.fabpulse.employee.dto.LoginRequest;
import com.fabpulse.employee.dto.SessionResponse;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;

import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 員工登入；登出由 Spring Security 處理，設定在 SecurityConfig。 */
@RestController
@RequestMapping("/api/v1/session")
public class SessionController {

	private final AuthenticationManager authenticationManager;

	private final SecurityContextRepository securityContextRepository;

	public SessionController(AuthenticationManager authenticationManager,
			SecurityContextRepository securityContextRepository) {
		this.authenticationManager = authenticationManager;
		this.securityContextRepository = securityContextRepository;
	}

	/** 沒有登入也回 200，網頁才能直接判斷要顯示登入或姓名。 */
	@GetMapping
	SessionResponse current(@AuthenticationPrincipal SignedInEmployee employee) {
		return SessionResponse.of(employee);
	}

	@PostMapping("/login")
	SessionResponse login(@Valid @RequestBody LoginRequest login, HttpServletRequest request,
			HttpServletResponse response) {
		Authentication authentication = authenticationManager
			.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(login.employeeId(), login.password()));
		// 登入後換一個 session 編號，登入前取得的編號不能繼續使用
		request.getSession();
		request.changeSessionId();
		SecurityContext context = SecurityContextHolder.createEmptyContext();
		context.setAuthentication(authentication);
		SecurityContextHolder.setContext(context);
		securityContextRepository.saveContext(context, request, response);
		return SessionResponse.of((SignedInEmployee) authentication.getPrincipal());
	}

}

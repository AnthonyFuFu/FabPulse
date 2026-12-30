package com.fabpulse.common.exception;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

class GlobalExceptionHandlerTest {

	private MockMvc mvc;

	@BeforeEach
	void setUp() {
		mvc = MockMvcBuilders.standaloneSetup(new FailingController())
			.setControllerAdvice(new GlobalExceptionHandler())
			.build();
	}

	@Test
	void unexpectedErrorReturnsProblemWithoutInternalMessage() throws Exception {
		mvc.perform(get("/fail"))
			.andExpect(status().isInternalServerError())
			.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.status").value(500))
			.andExpect(content().string(not(containsString("internal secret"))));
	}

	@Test
	void databaseOutageReturnsServiceUnavailable() throws Exception {
		mvc.perform(get("/database"))
			.andExpect(status().isServiceUnavailable())
			.andExpect(jsonPath("$.detail").value("資料庫暫時無法使用，請稍後再試。"));
	}

	@Test
	void unsupportedMethodUsesSameFormat() throws Exception {
		mvc.perform(post("/fail"))
			.andExpect(status().isMethodNotAllowed())
			.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.status").value(405));
	}

	@RestController
	static class FailingController {

		@GetMapping("/fail")
		String fail() {
			throw new IllegalStateException("internal secret");
		}

		@GetMapping("/database")
		String databaseUnavailable() {
			throw new CannotCreateTransactionException("connection refused");
		}

	}

}

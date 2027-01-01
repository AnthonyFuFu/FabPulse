package com.fabpulse.common.exception;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.InternalAuthenticationServiceException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.web.util.DisconnectedClientHelper;

/** 所有 API 的錯誤都以 RFC 9457 ProblemDetail 回傳；Spring MVC 內建的例外由父類別處理。 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

	private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

	@ExceptionHandler(ResourceNotFoundException.class)
	ProblemDetail handleNotFound(ResourceNotFoundException exception) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, exception.getMessage());
	}

	@ExceptionHandler(InvalidRequestException.class)
	ProblemDetail handleInvalidRequest(InvalidRequestException exception) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, exception.getMessage());
	}

	@ExceptionHandler(ConflictException.class)
	ProblemDetail handleConflict(ConflictException exception) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, exception.getMessage());
	}

	/** 沒有登入，或登入的資料不正確；不透露是員工編號還是密碼錯誤。 */
	@ExceptionHandler(AuthenticationException.class)
	ProblemDetail handleUnauthenticated(AuthenticationException exception) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED,
				exception instanceof BadCredentialsException ? "員工編號或密碼不正確。" : "請先登入再操作。");
	}

	@ExceptionHandler(OptimisticLockingFailureException.class)
	ProblemDetail handleConcurrentUpdate(OptimisticLockingFailureException exception) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "資料剛被其他人更新，請重新整理後再試。");
	}

	/** 資料庫中斷是暫時的（包含登入時查不到帳號資料），回傳 503 讓呼叫端與監控能和程式錯誤分開。 */
	@ExceptionHandler({ DataAccessResourceFailureException.class, CannotCreateTransactionException.class,
			InternalAuthenticationServiceException.class })
	ProblemDetail handleDatabaseUnavailable(Exception exception) {
		log.warn("Database unavailable: {}", exception.toString());
		return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, "資料庫暫時無法使用，請稍後再試。");
	}

	@ExceptionHandler(Exception.class)
	ProblemDetail handleUnexpected(Exception exception) {
		if (DisconnectedClientHelper.isClientDisconnectedException(exception)) {
			// 使用者關閉網頁造成的中斷，不是程式錯誤，也沒有人會收到回應
			return null;
		}
		log.error("Unhandled exception", exception);
		return ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, "系統發生錯誤，請稍後再試。");
	}

	@Override
	protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException exception,
			HttpHeaders headers, HttpStatusCode status, WebRequest request) {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, "輸入的內容不正確。");
		problem.setProperty("errors", exception.getFieldErrors().stream().map(InvalidField::from).toList());
		return handleExceptionInternal(exception, problem, headers, status, request);
	}

	record InvalidField(String field, String message) {

		static InvalidField from(FieldError error) {
			// 型別轉換失敗的預設訊息包含內部類別名稱，不能直接回傳
			return new InvalidField(error.getField(), error.isBindingFailure() ? "格式不正確" : error.getDefaultMessage());
		}

	}

}

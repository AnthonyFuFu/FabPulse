package com.fabpulse.loan.dto;

import java.time.Instant;

/** action 是 REQUEST 或 LoanAction 的名稱。 */
public record LoanLogResponse(String action, String operator, String note, Instant actedAt) {

}

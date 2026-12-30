package com.fabpulse.lot.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** lotId 由人員命名，可以用中文；LOT- 與 DEMO- 開頭保留給模擬器與示範資料。 */
public record ReleaseLotRequest(
		@NotNull @Pattern(regexp = "(?!(?i:LOT|DEMO)-)[\\p{L}\\p{N}][\\p{L}\\p{N}_-]{0,29}",
				message = "請用 1 到 30 個文字、數字、- 或 _，而且不能用 LOT- 或 DEMO- 開頭") String lotId,
		@NotBlank @Size(max = 100) String releasedBy) {

}

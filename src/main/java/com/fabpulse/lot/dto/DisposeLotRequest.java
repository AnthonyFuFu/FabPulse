package com.fabpulse.lot.dto;

import com.fabpulse.lot.domain.Disposition;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record DisposeLotRequest(@NotNull Disposition disposition, @NotBlank @Size(max = 100) String disposedBy,
		@NotBlank @Size(max = 500) String note) {

}

package com.fabpulse.loan.dto;

import java.util.List;

/** equipmentIds 是這個部門管理的設備。 */
public record DepartmentResponse(String code, String name, List<String> equipmentIds) {

}

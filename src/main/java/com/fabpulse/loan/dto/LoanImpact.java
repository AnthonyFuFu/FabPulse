package com.fabpulse.loan.dto;

/**
 * 借出一台設備對生產的影響，供核准時參考。
 *
 * @param otherAvailable 同種類還能生產的其他設備
 * @param lotsWaiting 正在等這種設備的批次
 */
public record LoanImpact(String equipmentId, String groupName, long otherAvailable, long lotsWaiting) {

}

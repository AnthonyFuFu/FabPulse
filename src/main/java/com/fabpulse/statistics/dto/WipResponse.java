package com.fabpulse.statistics.dto;

import java.time.Instant;
import java.util.List;

/**
 * 在製品（WIP）的現況與一段時間內的統計。平均值是 null 代表這段時間沒有完成的批次。
 *
 * @param averageWip 這段時間平均同時有幾批在製品，包含扣留中的批次
 * @param averageCycleSeconds 完成的批次從投片到完成的平均時間
 * @param averageProcessSeconds 完成的批次真正在設備上加工的平均時間
 * @param littleCycleSeconds 用 Little's Law（平均在製量除以產出速率）推算的生產週期
 */
public record WipResponse(
		Instant from,
		Instant to,
		long waiting,
		long processing,
		long onHold,
		double averageWip,
		long completedLots,
		Long averageCycleSeconds,
		Long averageProcessSeconds,
		Long littleCycleSeconds,
		Release release,
		List<Group> groups,
		List<TrendPoint> trend) {

	/** 依瓶頸站的負荷給的投片建議；本系統不控制投片。bottleneckGroup 是 null 代表這段時間沒有加工紀錄。 */
	public record Release(boolean advised, String bottleneckGroup, long bottleneckWip, int limit, String reason) {

	}

	/**
	 * 一種設備前面的在製品。
	 *
	 * @param available 目前可以生產的設備，不包含停機、失聯與借出的
	 * @param utilization 這段時間加工批次的時間占設備總時間的比例，0 到 1
	 */
	public record Group(String code, String name, long equipmentTotal, long available, long waiting, long processing,
			long onHold, double utilization) {

		public long active() {
			return waiting + processing;
		}

	}

	public record TrendPoint(Instant time, long lots) {

	}

}

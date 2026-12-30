package com.fabpulse.statistics.service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;

import com.fabpulse.equipment.domain.EquipmentStatus;
import com.fabpulse.statistics.dto.E10Times;
import com.fabpulse.statistics.dto.StatusSegment;

/** 把狀態歷史裁切到統計範圍，並由此計算各項時間。 */
final class StatusTimeline {

	private final TimeRange range;

	private final List<StatusPeriod> periods;

	private final List<StatusSegment> segments = new ArrayList<>();

	/** periods 要依開始時間由舊到新，而且與統計範圍重疊。 */
	StatusTimeline(TimeRange range, List<StatusPeriod> periods) {
		this.range = range;
		this.periods = periods;
		Instant covered = range.from();
		for (StatusPeriod period : periods) {
			Instant start = later(period.startedAt(), covered);
			Instant end = period.endedAt() == null || period.endedAt().isAfter(range.to()) ? range.to() : period.endedAt();
			addSegment(EquipmentStatus.UNKNOWN, covered, start);
			addSegment(period.status(), start, end);
			covered = later(end, covered);
		}
		// 還沒有任何紀錄的時間，設備狀態就是不明
		addSegment(EquipmentStatus.UNKNOWN, covered, range.to());
	}

	List<StatusSegment> segments() {
		return segments;
	}

	long secondsIn(EquipmentStatus status) {
		return segments.stream()
			.filter(segment -> segment.status() == status)
			.map(StatusSegment::duration)
			.reduce(Duration.ZERO, Duration::plus)
			.toSeconds();
	}

	/**
	 * 依 SEMI E10 的六種狀態重新分類；借用期間依用途算工程時間或計畫停機。本系統沒有排班資料，所以沒有非排程時間。
	 *
	 * <p>
	 * 同一台設備的借用不會重疊，所以每一段狀態可以逐筆扣除。
	 */
	E10Times e10Times(List<LoanPeriod> loans) {
		Map<EquipmentStatus, Duration> production = new EnumMap<>(EquipmentStatus.class);
		Duration engineering = Duration.ZERO;
		Duration scheduledDown = Duration.ZERO;
		for (StatusSegment segment : segments) {
			Duration remaining = segment.duration();
			for (LoanPeriod loan : loans) {
				Duration borrowed = overlap(segment, loan);
				if (loan.maintenance()) {
					scheduledDown = scheduledDown.plus(borrowed);
					remaining = remaining.minus(borrowed);
				}
				else if (segment.status() == EquipmentStatus.RUN || segment.status() == EquipmentStatus.IDLE) {
					engineering = engineering.plus(borrowed);
					remaining = remaining.minus(borrowed);
				}
			}
			production.merge(segment.status(), remaining, Duration::plus);
		}
		return new E10Times(seconds(production, EquipmentStatus.RUN), seconds(production, EquipmentStatus.IDLE),
				engineering.toSeconds(), scheduledDown.toSeconds(), seconds(production, EquipmentStatus.DOWN),
				seconds(production, EquipmentStatus.UNKNOWN));
	}

	private static long seconds(Map<EquipmentStatus, Duration> times, EquipmentStatus status) {
		return times.getOrDefault(status, Duration.ZERO).toSeconds();
	}

	private static Duration overlap(StatusSegment segment, LoanPeriod loan) {
		Instant start = later(segment.startedAt(), loan.startedAt());
		Instant end = loan.endedAt() == null || loan.endedAt().isAfter(segment.endedAt()) ? segment.endedAt()
				: loan.endedAt();
		return start.isBefore(end) ? Duration.between(start, end) : Duration.ZERO;
	}

	long changeCount() {
		return periods.stream().filter(this::startedInRange).count();
	}

	long downCount() {
		return periods.stream().filter(this::isDownStartedInRange).count();
	}

	/** 範圍內開始的停機，到下一次 RUN 的平均秒數；還沒恢復的不列入。 */
	OptionalDouble averageRecoverySeconds() {
		List<Duration> recoveries = new ArrayList<>();
		Instant downSince = null;
		for (StatusPeriod period : periods) {
			if (downSince == null && isDownStartedInRange(period)) {
				downSince = period.startedAt();
			}
			else if (downSince != null && period.status() == EquipmentStatus.RUN) {
				recoveries.add(Duration.between(downSince, period.startedAt()));
				downSince = null;
			}
		}
		return recoveries.stream().mapToLong(Duration::toSeconds).average();
	}

	private boolean isDownStartedInRange(StatusPeriod period) {
		return period.status() == EquipmentStatus.DOWN && startedInRange(period);
	}

	private boolean startedInRange(StatusPeriod period) {
		return !period.startedAt().isBefore(range.from());
	}

	private void addSegment(EquipmentStatus status, Instant start, Instant end) {
		if (start.isBefore(end)) {
			segments.add(new StatusSegment(status, start, end));
		}
	}

	private static Instant later(Instant first, Instant second) {
		return first.isAfter(second) ? first : second;
	}

	/** 設備借出的一段時間；endedAt 是 null 代表還沒歸還。 */
	record LoanPeriod(boolean maintenance, Instant startedAt, Instant endedAt) {

	}

	/** 狀態歷史的一筆；endedAt 是 null 代表目前仍是這個狀態。 */
	record StatusPeriod(EquipmentStatus status, Instant startedAt, Instant endedAt) {

	}

}

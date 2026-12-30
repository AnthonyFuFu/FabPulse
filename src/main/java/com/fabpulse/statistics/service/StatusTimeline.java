package com.fabpulse.statistics.service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalDouble;

import com.fabpulse.equipment.domain.EquipmentStatus;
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

	/** 狀態歷史的一筆；endedAt 是 null 代表目前仍是這個狀態。 */
	record StatusPeriod(EquipmentStatus status, Instant startedAt, Instant endedAt) {

	}

}

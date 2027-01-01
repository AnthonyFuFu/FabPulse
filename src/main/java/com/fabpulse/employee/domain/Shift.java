package com.fabpulse.employee.domain;

import java.time.Instant;

/** 現在值班的組別，以及下班時間。 */
public record Shift(Team team, Instant endsAt) {

}

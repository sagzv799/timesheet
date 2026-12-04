package io.github.sagzv799.timesheet.timer;

import org.springframework.data.jpa.repository.JpaRepository;

/** Keyed by user id: {@code findById(userId)} is "this person's running timer, if any". */
public interface TimerRepository extends JpaRepository<Timer, Long> {
}

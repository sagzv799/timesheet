package io.github.sagzv799.timesheet.lock;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface PeriodLockRepository extends JpaRepository<PeriodLock, Short> {

    /** The lock, if finance has set one. */
    default Optional<PeriodLock> current() {
        return findById(PeriodLock.SINGLETON_ID);
    }
}

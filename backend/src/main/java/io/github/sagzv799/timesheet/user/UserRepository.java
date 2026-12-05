package io.github.sagzv799.timesheet.user;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import jakarta.persistence.LockModeType;

public interface UserRepository extends JpaRepository<User, Long> {

    /** How a returning user is recognised at sign-in: the provider's id for them, not their email. */
    Optional<User> findByOidcIssuerAndOidcSubject(String oidcIssuer, String oidcSubject);

    Optional<User> findByEmailIgnoreCase(String email);

    List<User> findByActiveTrueOrderByNameAsc();

    /**
     * Loads the user and locks their row until the transaction ends (SELECT ... FOR UPDATE). Every
     * change to a person's time takes this first, so their changes happen one at a time: two entries
     * saved at once can't together push a day past 24 hours, and an edit can't slip into a week while
     * it's being submitted.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.id = :id")
    Optional<User> lockById(Long id);
}

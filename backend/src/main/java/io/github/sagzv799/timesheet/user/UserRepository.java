package io.github.sagzv799.timesheet.user;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface UserRepository extends JpaRepository<User, Long> {

    /** How a returning user is recognised at sign-in: the provider's id for them, not their email. */
    Optional<User> findByOidcIssuerAndOidcSubject(String oidcIssuer, String oidcSubject);

    Optional<User> findByEmailIgnoreCase(String email);

    List<User> findByActiveTrueOrderByNameAsc();
}

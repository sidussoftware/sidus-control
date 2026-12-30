package io.github.sidussoftware.siduscontrol.account;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

/** Each change is a single statement, so that parallel logins cannot get around the rules. */
interface AccountRepository extends JpaRepository<Account, UUID> {

  /** The database allows no more than one. */
  Optional<Account> findFirstBy();

  /** Uses up a code: returns 0 if it, or a later one, has been used or logins are blocked. */
  @Transactional
  @Modifying
  @Query(
      """
      UPDATE Account a SET a.lastTotpStep = :step, a.wrongCodes = 0, a.blockedUntil = null,
        a.updatedAt = :now
      WHERE a.id = :id AND a.lastTotpStep < :step
        AND (a.blockedUntil IS NULL OR a.blockedUntil <= :now)
      """)
  int useCode(UUID id, long step, Instant now);

  /**
   * Notes a failed login; the fifth wrong code in a row with the right password blocks every login.
   *
   * @param wrongCodes 1 if only the code was wrong, otherwise 0: the same write, so that the time
   *     taken does not tell that the password was right
   * @return whether this one started the block; empty if logins were already blocked
   */
  @Transactional
  @Query(
      nativeQuery = true,
      value =
          """
          UPDATE accounts SET wrong_codes = (wrong_codes + :wrongCodes) % 5,
            blocked_until =
              CASE WHEN wrong_codes + :wrongCodes = 5 THEN CAST(:blockEnd AS timestamptz) END,
            updated_at = :now
          WHERE id = :id AND (blocked_until IS NULL OR blocked_until <= :now)
          RETURNING blocked_until IS NOT NULL
          """)
  Optional<Boolean> countFailure(UUID id, int wrongCodes, Instant now, Instant blockEnd);

  @Transactional
  @Modifying
  @Query("UPDATE Account a SET a.language = :language, a.updatedAt = :now")
  void changeLanguage(String language, Instant now);
}

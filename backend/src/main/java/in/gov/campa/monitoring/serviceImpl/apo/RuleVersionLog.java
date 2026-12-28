package in.gov.campa.monitoring.serviceImpl.apo;

import java.sql.Timestamp;
import java.time.Instant;

import in.gov.campa.monitoring.config.ApoProperties;
import in.gov.campa.monitoring.constant.ApoEnums.RuleChangeType;
import in.gov.campa.monitoring.jpa.apo.RuleVersion;
import in.gov.campa.monitoring.repository.apo.RuleVersionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Append-only rule-version log. Rule changes are serialised by locking the newest version row
 * ({@code SELECT .. FOR UPDATE}); the unique "one active row per combination" key is the hard guarantee underneath.
 */
@Component
@RequiredArgsConstructor
public class RuleVersionLog {
    private final RuleVersionRepository versions;
    private final NamedParameterJdbcTemplate jdbc;
    private final ApoProperties props;

    /** Result of recording a version: the version and the states it scheduled for re-synchronisation. */
    public record Recorded(RuleVersion version, int statesMarked, int statesQueued) {}

    /** Locks the rule log for the current transaction and returns the newest version id (0 when empty). */
    @Transactional(propagation = Propagation.MANDATORY)
    public long lock() {
        return jdbc.query("select id from rule_versions order by id desc limit 1 for update", new MapSqlParameterSource(),
                rs -> rs.next() ? rs.getLong(1) : 0L);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public RuleVersion open(RuleChangeType type, Long groupId, String reason, Long actorId) {
        RuleVersion v = new RuleVersion();
        v.setChangeType(type);
        v.setRuleGroupId(groupId);
        v.setReason(reason == null || reason.isBlank() ? null : reason.trim());
        v.setCreatedBy(actorId);
        v.setCreatedAt(ApoTime.now());
        return versions.saveAndFlush(v);
    }

    /**
     * Completes the version. When coverage was added (records skipped earlier may match now) every state synchronised
     * before is flagged {@code resync_required}, and queued when auto re-sync is enabled: PARIVESH must be read again
     * because non-matching records were never stored locally.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Recorded close(RuleVersion v, boolean requiresResync, int added, int retired, String detail) {
        v.setRequiresResync(requiresResync);
        v.setCombinationsAdded(added);
        v.setCombinationsRetired(retired);
        v.setDetail(detail);
        versions.saveAndFlush(v);
        if (!requiresResync) return new Recorded(v, 0, 0);
        Timestamp now = ApoTime.nowTs();
        int marked = jdbc.update("update progress_sync_status set resync_required = true, updated_at = :t where last_success_at is not null",
                new MapSqlParameterSource("t", now));
        int queued = 0;
        if (props.sync().autoResyncOnRuleChange()) {
            queued = jdbc.update("update progress_sync_status set status = 'PENDING', attempts = 0, next_attempt_at = :t,"
                    + " trigger_type = 'RULE_CHANGE', requested_at = :t, requested_by = :u, last_error = null, updated_at = :t"
                    + " where resync_required = true and (status is null or status in ('COMPLETED', 'FAILED'))",
                    new MapSqlParameterSource("t", now).addValue("u", v.getCreatedBy()));
        }
        return new Recorded(v, marked, queued);
    }
}

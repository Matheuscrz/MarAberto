package com.maraberto.beaches.infra;

import com.maraberto.beaches.api.BathingAreaMapChanged;
import com.maraberto.beaches.api.RiskZoneChanged;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Atualiza {@code public_risk_zones_mv} após commit de mutações em zonas de
 * risco ou áreas de banho, usando {@code REFRESH MATERIALIZED VIEW CONCURRENTLY}
 * com advisory lock e coalescência (mesmo padrão de {@link BeachMapProjectionRefresher}).
 */
@Component
public class RiskZoneProjectionRefresher {

    private static final Logger log = LoggerFactory.getLogger(RiskZoneProjectionRefresher.class);
    private static final long REFRESH_LOCK_KEY = 0x525A4D56L; // "RZMV"

    private final JdbcTemplate jdbc;
    private final AtomicBoolean refreshPending = new AtomicBoolean(false);

    public RiskZoneProjectionRefresher(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onRiskZoneChanged(RiskZoneChanged event) {
        scheduleRefresh();
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onMapChanged(BathingAreaMapChanged event) {
        scheduleRefresh();
    }

    private void scheduleRefresh() {
        refreshPending.set(true);
        drainRefreshes();
    }

    private void drainRefreshes() {
        while (refreshPending.compareAndSet(true, false)) {
            Boolean acquired = jdbc.queryForObject(
                    "SELECT pg_try_advisory_lock(?)", Boolean.class, REFRESH_LOCK_KEY);
            if (!Boolean.TRUE.equals(acquired)) {
                log.debug("Refresh concorrente de public_risk_zones_mv já em curso em outra sessão; ignorando duplicata");
                return;
            }
            try {
                jdbc.execute("REFRESH MATERIALIZED VIEW CONCURRENTLY public_risk_zones_mv");
            } finally {
                jdbc.queryForObject("SELECT pg_advisory_unlock(?)", Boolean.class, REFRESH_LOCK_KEY);
            }
        }
    }
}

package com.maraberto.beaches.infra;

import com.maraberto.beaches.api.BathingAreaMapChanged;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Atualiza a projeção materializada do mapa público depois que o lote comitou.
 *
 * <p>O refresh é {@code CONCURRENTLY} para não bloquear leituras e protegido por
 * {@code pg_try_advisory_lock} + flag coalescida ({@code refreshPending}):
 * múltiplos eventos simultâneos não disputam lock exclusivo na mesma view e no
 * máximo uma nova passagem roda ao final da atualização corrente.
 */
@Component
public class BeachMapProjectionRefresher {

    private static final Logger log = LoggerFactory.getLogger(BeachMapProjectionRefresher.class);
    private static final long REFRESH_LOCK_KEY = 0x424D4150L; // "BMAP"

    private final JdbcTemplate jdbc;
    private final AtomicBoolean refreshPending = new AtomicBoolean(false);

    public BeachMapProjectionRefresher(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onMapChanged(BathingAreaMapChanged event) {
        refreshPending.set(true);
        drainRefreshes();
    }

    private void drainRefreshes() {
        while (refreshPending.compareAndSet(true, false)) {
            Boolean acquired = jdbc.queryForObject(
                    "SELECT pg_try_advisory_lock(?)", Boolean.class, REFRESH_LOCK_KEY);
            if (!Boolean.TRUE.equals(acquired)) {
                log.debug("Refresh concorrente de beach_map_features já em curso em outra sessão; ignorando duplicata");
                return;
            }
            try {
                jdbc.execute("REFRESH MATERIALIZED VIEW CONCURRENTLY beach_map_features");
            } finally {
                jdbc.queryForObject("SELECT pg_advisory_unlock(?)", Boolean.class, REFRESH_LOCK_KEY);
            }
        }
    }
}

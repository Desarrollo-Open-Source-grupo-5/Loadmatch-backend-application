package com.cargolinklabs.loadmatch.platform.freight.infrastructure.persistence;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Repairs load statuses left behind by earlier versions when a delayed trip resumed. */
@Component
public class LoadStatusReconciliation implements ApplicationRunner {
    private final JdbcTemplate jdbc;

    public LoadStatusReconciliation(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        jdbc.update("""
                UPDATE freight.load_requests l SET status = 'DELIVERED', updated_at = CURRENT_TIMESTAMP
                FROM trip.trips t
                WHERE t.load_request_id = l.id AND l.status IN ('ASSIGNED', 'IN_TRANSIT')
                  AND t.status IN ('DELIVERED', 'DISPUTED', 'COMPLETED')
                """);
        jdbc.update("""
                UPDATE freight.load_requests l SET status = 'IN_TRANSIT', updated_at = CURRENT_TIMESTAMP
                FROM trip.trips t
                WHERE t.load_request_id = l.id AND l.status = 'ASSIGNED'
                  AND (t.status IN ('CARGO_PICKED_UP', 'IN_TRANSIT')
                    OR (t.status IN ('DELAYED', 'EN_ROUTE_TO_PICKUP', 'AT_PICKUP_POINT') AND EXISTS (
                        SELECT 1 FROM trip.trip_status_histories h WHERE h.trip_id = t.id
                          AND h.new_status IN ('CARGO_PICKED_UP', 'IN_TRANSIT'))))
                """);
    }
}

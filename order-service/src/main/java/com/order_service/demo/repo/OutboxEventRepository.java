package com.order_service.demo.repo;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import com.order_service.demo.models.OutboxEvent;

@Repository
public interface OutboxEventRepository extends JpaRepository<OutboxEvent, Long> {

    // Locks the batch for the caller's transaction. SKIP LOCKED keeps concurrent relays from
    // publishing the same row twice, but per-order ordering assumes a single relaying
    // instance: a second relay could skip an order's locked event and send a later one
    // first. Aggregates with a parked (failed) event are left out, so their later events
    // stay behind it in order.
    @Query(value = """
            SELECT * FROM outbox_events o
            WHERE o.sent_at IS NULL AND o.failed_at IS NULL
              AND NOT EXISTS (
                SELECT 1 FROM outbox_events parked
                WHERE parked.failed_at IS NOT NULL
                  AND parked.aggregate_type = o.aggregate_type
                  AND parked.aggregate_id = o.aggregate_id)
            ORDER BY o.id
            LIMIT :limit
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<OutboxEvent> findUnsentForUpdate(int limit);
}

package com.order_service.demo.service;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.InvalidRecordException;
import org.apache.kafka.common.errors.RecordBatchTooLargeException;
import org.apache.kafka.common.errors.RecordTooLargeException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.order_service.demo.models.OutboxEvent;
import com.order_service.demo.repo.OutboxEventRepository;

// Publishes unsent outbox rows to Kafka and marks each one sent only after Kafka acks it.
// A row whose publish fails stays unsent and is retried on the next run, so an event is
// never lost while Kafka is down. Delivery is at least once: if the service dies between
// the ack and the commit, the row is published again, so consumers dedupe on eventId.
// A row Kafka rejects outright (for example, too large) is parked instead: retrying it can
// never succeed, and it must not block every other order's events behind it.
@Component
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    private final OutboxEventRepository outboxEventRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final String topic;
    private final int batchSize;
    private final Duration sendTimeout;

    public OutboxRelay(OutboxEventRepository outboxEventRepository, KafkaTemplate<String, String> kafkaTemplate,
            @Value("${outbox.relay.topic}") String topic,
            @Value("${outbox.relay.batch-size}") int batchSize,
            @Value("${outbox.relay.send-timeout}") Duration sendTimeout) {
        this.outboxEventRepository = outboxEventRepository;
        this.kafkaTemplate = kafkaTemplate;
        this.topic = topic;
        this.batchSize = batchSize;
        this.sendTimeout = sendTimeout;
    }

    private enum Outcome { SENT, RETRY_LATER, UNDELIVERABLE }

    @Scheduled(initialDelayString = "${outbox.relay.interval}", fixedDelayString = "${outbox.relay.interval}")
    @Transactional
    public void publishPending() {
        Set<String> parkedAggregates = new HashSet<>();
        for (OutboxEvent event : outboxEventRepository.findUnsentForUpdate(batchSize)) {
            String aggregate = event.getAggregateType() + ":" + event.getAggregateId();
            if (parkedAggregates.contains(aggregate)) {
                // An earlier event of this order was parked in this batch; keep its sequence.
                continue;
            }
            switch (publish(event)) {
                case SENT -> event.markSent(Instant.now());
                case UNDELIVERABLE -> parkedAggregates.add(aggregate);
                // Kafka is unavailable: stop, so nothing is published ahead of this event.
                case RETRY_LATER -> {
                    return;
                }
            }
        }
    }

    private Outcome publish(OutboxEvent event) {
        ProducerRecord<String, String> record = new ProducerRecord<>(topic, event.getAggregateId(), event.getPayload());
        record.headers()
                .add("eventId", event.getEventId().toString().getBytes(StandardCharsets.UTF_8))
                .add("eventType", event.getEventType().getBytes(StandardCharsets.UTF_8));
        try {
            kafkaTemplate.send(record).get(sendTimeout.toMillis(), TimeUnit.MILLISECONDS);
            return Outcome.SENT;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("Interrupted while publishing outbox event {}; will retry", event.getEventId());
        } catch (ExecutionException | TimeoutException | RuntimeException e) {
            Throwable rejection = recordRejection(e);
            if (rejection != null) {
                log.error("Kafka rejected outbox event {} ({}) for {} {}; parking it: {}", event.getEventId(),
                        event.getEventType(), event.getAggregateType(), event.getAggregateId(), rejection.toString());
                event.markFailed(Instant.now(), rejection.toString());
                return Outcome.UNDELIVERABLE;
            }
            log.warn("Could not publish outbox event {} ({}) to {}; will retry: {}",
                    event.getEventId(), event.getEventType(), topic, e.toString());
        }
        return Outcome.RETRY_LATER;
    }

    // Only errors about the record itself are permanent. Anything else (timeouts, an
    // unavailable broker, authorization or configuration problems) affects every event
    // and is retried, so a misconfiguration never parks the whole outbox.
    private static Throwable recordRejection(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof RecordTooLargeException || cause instanceof RecordBatchTooLargeException
                    || cause instanceof InvalidRecordException) {
                return cause;
            }
        }
        return null;
    }
}

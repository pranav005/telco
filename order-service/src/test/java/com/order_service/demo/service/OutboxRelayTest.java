package com.order_service.demo.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.KafkaException;
import org.apache.kafka.common.errors.RecordTooLargeException;
import org.apache.kafka.common.errors.TopicAuthorizationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaProducerException;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import com.order_service.demo.models.OutboxEvent;
import com.order_service.demo.repo.OutboxEventRepository;

@ExtendWith(MockitoExtension.class)
class OutboxRelayTest {

    private static final String TOPIC = "order-events";
    private static final int BATCH_SIZE = 50;

    @Mock
    OutboxEventRepository outboxEventRepository;

    @Mock
    KafkaTemplate<String, String> kafkaTemplate;

    OutboxRelay relay;

    @BeforeEach
    void createRelay() {
        relay = new OutboxRelay(outboxEventRepository, kafkaTemplate, TOPIC, BATCH_SIZE, Duration.ofMillis(200));
    }

    private static OutboxEvent unsent(String orderId, String eventType) {
        return new OutboxEvent(UUID.randomUUID(), "Order", orderId, eventType,
                "{\"orderId\":" + orderId + "}", Instant.now());
    }

    private static CompletableFuture<SendResult<String, String>> acked() {
        return CompletableFuture.completedFuture(null);
    }

    private static String header(ProducerRecord<String, String> record, String name) {
        return new String(record.headers().lastHeader(name).value(), StandardCharsets.UTF_8);
    }

    @Test
    void publishedEventsAreMarkedSent() {
        OutboxEvent placed = unsent("1", "OrderPlaced");
        OutboxEvent cancelled = unsent("1", "OrderCancelled");
        when(outboxEventRepository.findUnsentForUpdate(BATCH_SIZE)).thenReturn(List.of(placed, cancelled));
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(acked(), acked());

        relay.publishPending();

        assertTrue(placed.isSent());
        assertTrue(cancelled.isSent());
    }

    @SuppressWarnings("unchecked")
    @Test
    void eventsArePublishedInOrderKeyedByOrderWithTheirTypeAndId() {
        OutboxEvent placed = unsent("1", "OrderPlaced");
        OutboxEvent cancelled = unsent("1", "OrderCancelled");
        when(outboxEventRepository.findUnsentForUpdate(BATCH_SIZE)).thenReturn(List.of(placed, cancelled));
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(acked(), acked());

        relay.publishPending();

        ArgumentCaptor<ProducerRecord<String, String>> captor = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafkaTemplate, times(2)).send(captor.capture());
        ProducerRecord<String, String> first = captor.getAllValues().get(0);
        assertEquals(TOPIC, first.topic());
        assertEquals("1", first.key());
        assertEquals(placed.getPayload(), first.value());
        assertEquals("OrderPlaced", header(first, "eventType"));
        assertEquals(placed.getEventId().toString(), header(first, "eventId"));
        assertEquals("OrderCancelled", header(captor.getAllValues().get(1), "eventType"));
    }

    @Test
    void eventStaysUnsentWhenKafkaRejectsIt() {
        OutboxEvent event = unsent("1", "OrderPlaced");
        when(outboxEventRepository.findUnsentForUpdate(BATCH_SIZE)).thenReturn(List.of(event));
        when(kafkaTemplate.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.failedFuture(new KafkaException("broker down")));

        relay.publishPending();

        assertFalse(event.isSent());
    }

    @Test
    void eventStaysUnsentWhenKafkaCannotBeReached() {
        OutboxEvent event = unsent("1", "OrderPlaced");
        when(outboxEventRepository.findUnsentForUpdate(BATCH_SIZE)).thenReturn(List.of(event));
        when(kafkaTemplate.send(any(ProducerRecord.class)))
                .thenThrow(new KafkaException("Topic order-events not present in metadata after 5000 ms"));

        relay.publishPending();

        assertFalse(event.isSent());
    }

    @Test
    void eventStaysUnsentWhenTheAckDoesNotArriveInTime() {
        OutboxEvent event = unsent("1", "OrderPlaced");
        when(outboxEventRepository.findUnsentForUpdate(BATCH_SIZE)).thenReturn(List.of(event));
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(new CompletableFuture<>());

        relay.publishPending();

        assertFalse(event.isSent());
    }

    // Stopping at the first failure keeps an order's events in sequence: an OrderCancelled
    // must not reach consumers ahead of the OrderPlaced that is still waiting to be retried.
    @Test
    void laterEventsAreNotPublishedAfterAFailure() {
        OutboxEvent placed = unsent("1", "OrderPlaced");
        OutboxEvent cancelled = unsent("1", "OrderCancelled");
        when(outboxEventRepository.findUnsentForUpdate(BATCH_SIZE)).thenReturn(List.of(placed, cancelled));
        when(kafkaTemplate.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.failedFuture(new KafkaException("broker down")));

        relay.publishPending();

        verify(kafkaTemplate, times(1)).send(any(ProducerRecord.class));
        assertFalse(placed.isSent());
        assertFalse(cancelled.isSent());
    }

    @Test
    void eventsPublishedBeforeAFailureStayMarkedSent() {
        OutboxEvent first = unsent("1", "OrderPlaced");
        OutboxEvent second = unsent("2", "OrderPlaced");
        when(outboxEventRepository.findUnsentForUpdate(BATCH_SIZE)).thenReturn(List.of(first, second));
        when(kafkaTemplate.send(any(ProducerRecord.class)))
                .thenReturn(acked(), CompletableFuture.failedFuture(new KafkaException("broker down")));

        relay.publishPending();

        assertTrue(first.isSent());
        assertFalse(second.isSent());
    }

    // How KafkaTemplate reports a record the producer refuses (here, over max.request.size).
    private static CompletableFuture<SendResult<String, String>> rejectedAsTooLarge(OutboxEvent event) {
        return CompletableFuture.failedFuture(new KafkaProducerException(
                new ProducerRecord<>(TOPIC, event.getAggregateId(), event.getPayload()), "Failed to send",
                new RecordTooLargeException("The message is 2000020 bytes when serialized which is larger than 1048576")));
    }

    @Test
    void eventKafkaRejectsIsParkedAndOtherOrdersKeepFlowing() {
        OutboxEvent tooLarge = unsent("1", "OrderPlaced");
        OutboxEvent otherOrder = unsent("2", "OrderPlaced");
        when(outboxEventRepository.findUnsentForUpdate(BATCH_SIZE)).thenReturn(List.of(tooLarge, otherOrder));
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(rejectedAsTooLarge(tooLarge), acked());

        relay.publishPending();

        assertTrue(tooLarge.isFailed());
        assertFalse(tooLarge.isSent());
        assertTrue(tooLarge.getLastError().contains("RecordTooLargeException"));
        assertTrue(otherOrder.isSent());
    }

    // The parked event's order keeps its sequence: its later events are not published past it.
    @Test
    void laterEventsOfAParkedOrderAreHeldBack() {
        OutboxEvent placed = unsent("1", "OrderPlaced");
        OutboxEvent cancelled = unsent("1", "OrderCancelled");
        when(outboxEventRepository.findUnsentForUpdate(BATCH_SIZE)).thenReturn(List.of(placed, cancelled));
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(rejectedAsTooLarge(placed));

        relay.publishPending();

        verify(kafkaTemplate, times(1)).send(any(ProducerRecord.class));
        assertTrue(placed.isFailed());
        assertFalse(cancelled.isSent());
        assertFalse(cancelled.isFailed());
    }

    // A configuration problem affects every event, so it is retried rather than parking them all.
    @Test
    void authorizationFailureIsRetriedNotParked() {
        OutboxEvent event = unsent("1", "OrderPlaced");
        when(outboxEventRepository.findUnsentForUpdate(BATCH_SIZE)).thenReturn(List.of(event));
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(CompletableFuture.failedFuture(
                new KafkaProducerException(new ProducerRecord<>(TOPIC, "1", "{}"), "Failed to send",
                        new TopicAuthorizationException("Not authorized to access topics: [order-events]"))));

        relay.publishPending();

        assertFalse(event.isFailed());
        assertFalse(event.isSent());
    }
}

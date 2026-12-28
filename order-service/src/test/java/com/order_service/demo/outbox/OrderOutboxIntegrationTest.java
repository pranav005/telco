package com.order_service.demo.outbox;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.order_service.demo.dto.CatalogProduct;
import com.order_service.demo.dto.OrderItemRequest;
import com.order_service.demo.dto.OrderRequest;
import com.order_service.demo.exception.MixedCurrencyException;
import com.order_service.demo.exception.OrderStatusInvalidForCancellation;
import com.order_service.demo.models.OutboxEvent;
import com.order_service.demo.repo.OutboxEventRepository;
import com.order_service.demo.service.CatalogClient;
import com.order_service.demo.service.OrderService;
import com.order_service.demo.service.OutboxRelay;

// Runs the outbox against real Postgres (Flyway migrations, jsonb, SKIP LOCKED) and a real
// Kafka broker. The relay is driven by hand: its schedule is pushed out past the test run.
@SpringBootTest(properties = {
        "outbox.relay.interval=1h",
        "outbox.relay.send-timeout=8s",
        "spring.kafka.producer.properties.max.block.ms=2000",
        "spring.kafka.producer.properties.request.timeout.ms=2000",
        "spring.kafka.producer.properties.delivery.timeout.ms=3000",
})
@Testcontainers
class OrderOutboxIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");

    @Container
    @ServiceConnection
    static KafkaContainer kafka = new KafkaContainer("apache/kafka:4.0.0");

    @MockitoBean
    CatalogClient catalogClient;

    @MockitoSpyBean
    OutboxEventRepository outboxEventRepository;

    @Autowired
    OrderService orderService;

    @Autowired
    OutboxRelay outboxRelay;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    PlatformTransactionManager transactionManager;

    KafkaConsumer<String, String> consumer;

    @BeforeEach
    void startClean() {
        jdbc.execute("TRUNCATE outbox_events, order_items, orders");
        Properties props = new Properties();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers());
        props.put(ConsumerConfig.GROUP_ID_CONFIG, "test-" + UUID.randomUUID());
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        consumer = new KafkaConsumer<>(props, new StringDeserializer(), new StringDeserializer());
        consumer.subscribe(List.of("order-events"));
    }

    @AfterEach
    void closeConsumer() {
        consumer.close();
    }

    private void catalogHas(long productId, String currency) {
        when(catalogClient.getCatalogProduct(List.of(productId))).thenReturn(List.of(
                new CatalogProduct(productId, "product-" + productId, new java.math.BigDecimal("10.00"), currency, "ACTIVE")));
    }

    private static OrderRequest orderFor(long productId) {
        return new OrderRequest("customer-1", List.of(new OrderItemRequest(productId, 2)));
    }

    private int orderCount() {
        return jdbc.queryForObject("SELECT count(*) FROM orders", Integer.class);
    }

    private List<Map<String, Object>> outboxRows() {
        return jdbc.queryForList("SELECT * FROM outbox_events ORDER BY id");
    }

    private ConsumerRecord<String, String> consumeEvent(String eventId) {
        Instant deadline = Instant.now().plusSeconds(30);
        while (Instant.now().isBefore(deadline)) {
            for (ConsumerRecord<String, String> record : consumer.poll(Duration.ofMillis(500))) {
                String id = new String(record.headers().lastHeader("eventId").value(), StandardCharsets.UTF_8);
                if (id.equals(eventId)) {
                    return record;
                }
            }
        }
        throw new AssertionError("event " + eventId + " never reached order-events");
    }

    @Test
    void placedOrderCommitsWithAnUnsentOrderPlacedEvent() {
        catalogHas(1, "USD");

        Long orderId = orderService.createOrder(orderFor(1)).orderId();

        List<Map<String, Object>> rows = outboxRows();
        assertEquals(1, rows.size());
        assertEquals("OrderPlaced", rows.get(0).get("event_type"));
        assertEquals(orderId.toString(), rows.get(0).get("aggregate_id"));
        assertNull(rows.get(0).get("sent_at"));
    }

    @Test
    void rejectedOrderWritesNeitherTheOrderNorAnEvent() {
        catalogHas(1, null);

        assertThrows(MixedCurrencyException.class, () -> orderService.createOrder(orderFor(1)));

        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM orders", Integer.class));
        assertEquals(0, outboxRows().size());
    }

    @Test
    void cancelledOrderWritesAnOrderCancelledEvent() {
        catalogHas(1, "USD");
        Long orderId = orderService.createOrder(orderFor(1)).orderId();

        orderService.cancelOrder(orderId);

        List<Map<String, Object>> rows = outboxRows();
        assertEquals(List.of("OrderPlaced", "OrderCancelled"), rows.stream().map(r -> r.get("event_type")).toList());
    }

    @Test
    void relayPublishesTheEventToKafkaThenMarksItSent() {
        catalogHas(1, "USD");
        Long orderId = orderService.createOrder(orderFor(1)).orderId();
        String eventId = outboxRows().get(0).get("event_id").toString();

        outboxRelay.publishPending();

        ConsumerRecord<String, String> record = consumeEvent(eventId);
        assertEquals(orderId.toString(), record.key());
        assertEquals("OrderPlaced",
                new String(record.headers().lastHeader("eventType").value(), StandardCharsets.UTF_8));
        assertNotNull(outboxRows().get(0).get("sent_at"));
    }

    @Test
    void eventWaitsInTheOutboxWhileKafkaIsDownAndIsPublishedOnceItReturns() {
        catalogHas(1, "USD");
        orderService.createOrder(orderFor(1));
        String eventId = outboxRows().get(0).get("event_id").toString();

        String containerId = kafka.getContainerId();
        kafka.getDockerClient().pauseContainerCmd(containerId).exec();
        try {
            outboxRelay.publishPending();
            assertNull(outboxRows().get(0).get("sent_at"));
        } finally {
            kafka.getDockerClient().unpauseContainerCmd(containerId).exec();
        }

        outboxRelay.publishPending();

        consumeEvent(eventId);
        assertNotNull(outboxRows().get(0).get("sent_at"));
    }

    // The order and its event commit together: if the event cannot be written after the
    // order row is already inserted, the order must be rolled back with it.
    @Test
    void failedEventWriteRollsBackTheAlreadySavedOrder() {
        catalogHas(1, "USD");
        doThrow(new DataIntegrityViolationException("outbox insert failed"))
                .when(outboxEventRepository).save(any(OutboxEvent.class));

        assertThrows(DataIntegrityViolationException.class, () -> orderService.createOrder(orderFor(1)));

        assertEquals(0, orderCount());
        assertEquals(0, outboxRows().size());
    }

    @Test
    void failedEventWriteRollsBackTheCancellation() {
        catalogHas(1, "USD");
        Long orderId = orderService.createOrder(orderFor(1)).orderId();
        doThrow(new DataIntegrityViolationException("outbox insert failed"))
                .when(outboxEventRepository).save(any(OutboxEvent.class));

        assertThrows(DataIntegrityViolationException.class, () -> orderService.cancelOrder(orderId));

        assertEquals("PLACED", jdbc.queryForObject("SELECT status FROM orders WHERE id = ?", String.class, orderId));
        assertEquals(List.of("OrderPlaced"), outboxRows().stream().map(r -> r.get("event_type")).toList());
    }

    // A second cancel racing the first must wait for it and then see the order already
    // cancelled, so only one OrderCancelled event is ever written.
    @Test
    void concurrentCancelsOfOneOrderWriteASingleOrderCancelledEvent() throws Exception {
        catalogHas(1, "USD");
        Long orderId = orderService.createOrder(orderFor(1)).orderId();
        List<CompletableFuture<Void>> secondCancel = new java.util.ArrayList<>();

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            orderService.cancelOrder(orderId);
            secondCancel.add(CompletableFuture.runAsync(() -> orderService.cancelOrder(orderId)));
            assertThrows(TimeoutException.class, () -> secondCancel.get(0).get(1, TimeUnit.SECONDS),
                    "second cancel must wait while the first is uncommitted");
        });

        ExecutionException failure = assertThrows(ExecutionException.class,
                () -> secondCancel.get(0).get(10, TimeUnit.SECONDS));
        assertEquals(OrderStatusInvalidForCancellation.class, failure.getCause().getClass());
        assertEquals("CANCELLED", jdbc.queryForObject("SELECT status FROM orders WHERE id = ?", String.class, orderId));
        assertEquals(List.of("OrderPlaced", "OrderCancelled"), outboxRows().stream().map(r -> r.get("event_type")).toList());
    }

    // The catalog call can take seconds; it must not hold a pooled database connection
    // and an open transaction while it waits.
    @Test
    void catalogIsCalledOutsideTheDatabaseTransaction() {
        List<Boolean> transactionActiveDuringCall = new java.util.ArrayList<>();
        when(catalogClient.getCatalogProduct(List.of(1L))).thenAnswer(call -> {
            transactionActiveDuringCall.add(TransactionSynchronizationManager.isActualTransactionActive());
            return List.of(new CatalogProduct(1L, "product-1", new java.math.BigDecimal("10.00"), "USD", "ACTIVE"));
        });

        orderService.createOrder(orderFor(1));

        assertEquals(List.of(false), transactionActiveDuringCall);
        assertEquals(1, orderCount());
        assertEquals(1, outboxRows().size());
    }

    // An event Kafka will never accept (here: larger than the producer's 1 MB max.request.size)
    // must not block every event behind it. It is parked, later events of the same order wait
    // behind it to keep that order's sequence, and other orders keep flowing.
    @Test
    void undeliverableEventIsParkedWithoutBlockingOtherOrders() {
        String oversized = "{\"pad\":\"" + "x".repeat(2_000_000) + "\"}";
        insertOutboxRow("999", "OrderPlaced", oversized);
        insertOutboxRow("999", "OrderCancelled", "{\"orderId\":999}");
        catalogHas(1, "USD");
        orderService.createOrder(orderFor(1));
        List<Map<String, Object>> rows = outboxRows();
        String healthyEventId = rows.get(2).get("event_id").toString();

        outboxRelay.publishPending();

        consumeEvent(healthyEventId);
        rows = outboxRows();
        assertNotNull(rows.get(2).get("sent_at"), "other orders keep flowing");
        assertNull(rows.get(0).get("sent_at"));
        assertNotNull(rows.get(0).get("failed_at"), "undeliverable event is parked");
        assertNotNull(rows.get(0).get("last_error"));
        assertNull(rows.get(1).get("sent_at"), "same order's later event waits behind it");
        assertNull(rows.get(1).get("failed_at"));

        outboxRelay.publishPending();

        assertNull(outboxRows().get(1).get("sent_at"), "still waiting on the next run");
        assertFalse(consumer.poll(Duration.ofSeconds(2)).iterator().hasNext(), "nothing else was published");
    }

    private void insertOutboxRow(String orderId, String eventType, String payload) {
        jdbc.update("""
                INSERT INTO outbox_events (event_id, aggregate_type, aggregate_id, event_type, payload, created_at)
                VALUES (?, 'Order', ?, ?, ?::jsonb, now())
                """, UUID.randomUUID(), orderId, eventType, payload);
    }
}

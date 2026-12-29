package com.order_service.demo;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

// Boots the whole application against its own Postgres, so the test needs only Docker and
// runs the same on a laptop and in CI. Kafka is not needed to start the context; the outbox
// relay's schedule is pushed out so it does not try to publish while the test runs.
@SpringBootTest(properties = "outbox.relay.interval=1h")
@Testcontainers
class OrderServiceApplicationTests {

	@Container
	@ServiceConnection
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");

	@Test
	void contextLoads() {
	}

}

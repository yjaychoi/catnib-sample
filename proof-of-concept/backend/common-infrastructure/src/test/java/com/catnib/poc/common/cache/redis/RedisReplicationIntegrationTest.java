package com.catnib.poc.common.cache.redis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.catnib.poc.common.cache.exception.CacheReplicationException;
import com.catnib.poc.common.cache.model.CacheWriteOptions;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import io.lettuce.core.api.StatefulRedisConnection;
import java.time.Duration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

/**
 * Integration tests for Redis strong consistency (WAIT command) with actual replication.
 *
 * <p>Uses a master + replica setup to verify:
 *
 * <ul>
 *   <li>WAIT command blocks until data is replicated
 *   <li>Reads from replica may miss recent writes without WAIT
 *   <li>WAIT fails when replica is unavailable
 * </ul>
 *
 * <p>Note: Containers are managed manually (not with @Container) to ensure proper network
 * configuration before startup.
 */
@Testcontainers
@SuppressWarnings("resource")
class RedisReplicationIntegrationTest {

  private static final int REDIS_PORT = 6379;
  private static final DockerImageName REDIS_IMAGE = DockerImageName.parse("redis:8.4.0");

  // Manually managed containers (not using @Container to control startup order)
  private static Network network;
  private static GenericContainer<?> masterContainer;
  private static GenericContainer<?> replicaContainer;

  private static LettuceConnectionFactory masterConnectionFactory;
  private static RedisClient masterClient;
  private static RedisClient replicaClient;
  private static ObjectMapper objectMapper;

  @BeforeAll
  static void setUpContainers() {
    // Create network FIRST
    network = Network.newNetwork();

    // Create and configure master container
    masterContainer =
        new GenericContainer<>(REDIS_IMAGE)
            .withNetwork(network)
            .withNetworkAliases("redis-master")
            .withExposedPorts(REDIS_PORT)
            .waitingFor(Wait.forLogMessage(".*Ready to accept connections.*", 1));

    // Start master first
    masterContainer.start();

    // Create and configure replica container to replicate from master
    replicaContainer =
        new GenericContainer<>(REDIS_IMAGE)
            .withNetwork(network)
            .withNetworkAliases("redis-replica")
            .withExposedPorts(REDIS_PORT)
            .withCommand("redis-server", "--replicaof", "redis-master", "6379")
            .waitingFor(Wait.forLogMessage(".*MASTER <-> REPLICA sync: Finished.*", 1));

    // Start replica after master is ready
    replicaContainer.start();

    // Create connection factory for master (used by RedisCacheStore)
    masterConnectionFactory =
        new LettuceConnectionFactory(
            masterContainer.getHost(), masterContainer.getMappedPort(REDIS_PORT));
    masterConnectionFactory.afterPropertiesSet();

    // Create native clients for direct access
    masterClient =
        RedisClient.create(
            RedisURI.create(masterContainer.getHost(), masterContainer.getMappedPort(REDIS_PORT)));
    replicaClient =
        RedisClient.create(
            RedisURI.create(
                replicaContainer.getHost(), replicaContainer.getMappedPort(REDIS_PORT)));

    objectMapper = new ObjectMapper();
  }

  @AfterAll
  static void tearDownContainers() {
    if (masterClient != null) {
      masterClient.shutdown();
    }
    if (replicaClient != null) {
      replicaClient.shutdown();
    }
    if (masterConnectionFactory != null) {
      masterConnectionFactory.destroy();
    }
    if (replicaContainer != null) {
      replicaContainer.stop();
    }
    if (masterContainer != null) {
      masterContainer.stop();
    }
    if (network != null) {
      network.close();
    }
  }

  @BeforeEach
  void setUp() {
    // Ensure replication is active (in case previous test paused it)
    ensureReplicationActive();

    // Clear any existing keys on master
    try (StatefulRedisConnection<String, String> conn = masterClient.connect()) {
      conn.sync().flushdb();
    }

    // Wait for flush to propagate to replica
    waitForReplication();
  }

  /** Ensure replica is connected to master - waits for full sync if needed. */
  private void ensureReplicationActive() {
    try (StatefulRedisConnection<String, String> conn = replicaClient.connect()) {
      // Check if replica is connected
      String info = conn.sync().info("replication");
      if (!info.contains("master_link_status:up")) {
        // Reconnect and wait for full sync
        conn.sync().replicaof("redis-master", 6379);
        // Wait longer for full sync after reconnect
        try {
          Thread.sleep(500);
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
        }
      }
    }
  }

  private void waitForReplication() {
    // Small delay to allow replication to complete
    try {
      Thread.sleep(100);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private String getFromReplica(String key) {
    try (StatefulRedisConnection<String, String> conn = replicaClient.connect()) {
      return conn.sync().get(key);
    }
  }

  private String getFromMaster(String key) {
    try (StatefulRedisConnection<String, String> conn = masterClient.connect()) {
      return conn.sync().get(key);
    }
  }

  /** Pause replication by disconnecting replica from master. */
  private void pauseReplication() {
    try (StatefulRedisConnection<String, String> conn = replicaClient.connect()) {
      conn.sync().replicaofNoOne();
    }
  }

  /** Resume replication by reconnecting replica to master. */
  private void resumeReplication() {
    try (StatefulRedisConnection<String, String> conn = replicaClient.connect()) {
      conn.sync().replicaof("redis-master", 6379);
    }
    // Wait for replica to reconnect and sync
    waitForReplication();
  }

  // === Replication Paused Tests (Rigorous) ===

  @Nested
  @DisplayName("Replication Paused (Rigorous Tests)")
  class ReplicationPausedTests {

    @Test
    @DisplayName("When replication paused, replica returns stale data (proves need for WAIT)")
    void whenReplicationPaused_replicaReturnsStaleData() {
      try {
        // Pause replication - replica will not receive new writes
        pauseReplication();

        // Write to master WITHOUT WAIT
        var properties =
            RedisCacheProperties.withDefaultPrefixInvalidation(
                Duration.ofHours(1), 0, Duration.ofSeconds(5));
        var store = new RedisCacheStore(masterConnectionFactory, objectMapper, properties);
        store.put("stale-test-key", "new-value", CacheWriteOptions.DEFAULT);

        // Verify data is on master
        assertThat(getFromMaster("stale-test-key"))
            .as("Master should have the data")
            .contains("new-value");

        // Replica should NOT have the data (stale!) because replication is paused
        assertThat(getFromReplica("stale-test-key"))
            .as("Replica should NOT have data when replication is paused - THIS PROVES STALE READS")
            .isNull();

        store.destroy();
      } finally {
        // Always resume replication for other tests
        resumeReplication();
      }
    }

    @Test
    @DisplayName("When replication paused, WAIT times out (proves WAIT waits for replica)")
    void whenReplicationPaused_waitTimesOut() {
      try {
        // Pause replication - replica is disconnected
        pauseReplication();

        // Create store requiring 1 replica with short timeout
        var properties =
            RedisCacheProperties.withDefaultPrefixInvalidation(
                Duration.ofHours(1), 1, Duration.ofMillis(200));
        var store = new RedisCacheStore(masterConnectionFactory, objectMapper, properties);

        // putStrong() should FAIL because replica is unavailable
        long startTime = System.currentTimeMillis();
        assertThatThrownBy(
                () -> store.putStrong("wait-timeout-key", "value", CacheWriteOptions.DEFAULT))
            .isInstanceOf(CacheReplicationException.class)
            .hasMessageContaining("replicas");
        long elapsed = System.currentTimeMillis() - startTime;

        // Should have timed out after configured timeout
        assertThat(elapsed)
            .as("WAIT should time out when replica is disconnected")
            .isBetween(150L, 500L);

        // Data should still be on master (write succeeded, just WAIT failed)
        assertThat(getFromMaster("wait-timeout-key"))
            .as("Data should be on master even though WAIT failed")
            .contains("value");

        // Replica should NOT have the data
        assertThat(getFromReplica("wait-timeout-key"))
            .as("Replica should NOT have data when disconnected")
            .isNull();

        store.destroy();
      } finally {
        // Always resume replication for other tests
        resumeReplication();
      }
    }
  }

  // === WAIT Command Behavior Tests ===

  @Nested
  @DisplayName("WAIT Command Behavior")
  class WaitCommandBehaviorTests {

    @Test
    @DisplayName("putStrong() with WAIT ensures data is immediately available on replica")
    void putStrong_withWait_dataAvailableOnReplica() {
      // Create store requiring 1 replica
      var properties =
          RedisCacheProperties.withDefaultPrefixInvalidation(
              Duration.ofHours(1), 1, Duration.ofSeconds(5));
      var storeWithReplica = new RedisCacheStore(masterConnectionFactory, objectMapper, properties);

      // Write with strong consistency
      storeWithReplica.putStrong("wait-key", "wait-value", CacheWriteOptions.DEFAULT);

      // Data should be immediately available on replica (WAIT blocks until replicated)
      String replicaValue = getFromReplica("wait-key");
      assertThat(replicaValue)
          .as("Data should be on replica immediately after WAIT returns")
          .contains("wait-value");

      storeWithReplica.destroy();
    }

    @Test
    @DisplayName("putAllStrong() with WAIT ensures all data is replicated")
    void putAllStrong_withWait_allDataAvailableOnReplica() {
      var properties =
          RedisCacheProperties.withDefaultPrefixInvalidation(
              Duration.ofHours(1), 1, Duration.ofSeconds(5));
      var storeWithReplica = new RedisCacheStore(masterConnectionFactory, objectMapper, properties);

      // Bulk write with strong consistency
      storeWithReplica.putAllStrong(
          java.util.Map.of("bulk-1", "value-1", "bulk-2", "value-2"), CacheWriteOptions.DEFAULT);

      // All data should be immediately available on replica
      assertThat(getFromReplica("bulk-1")).contains("value-1");
      assertThat(getFromReplica("bulk-2")).contains("value-2");

      storeWithReplica.destroy();
    }
  }

  // === Replication Lag Tests ===

  @Nested
  @DisplayName("Replication Lag (Without WAIT)")
  class ReplicationLagTests {

    @Test
    @DisplayName("put() without WAIT - data on master but may lag on replica")
    void put_withoutWait_dataOnMasterImmediately() {
      // Create store with 0 required replicas (no WAIT)
      var properties =
          RedisCacheProperties.withDefaultPrefixInvalidation(
              Duration.ofHours(1), 0, Duration.ofSeconds(5));
      var testStore = new RedisCacheStore(masterConnectionFactory, objectMapper, properties);

      // Write without strong consistency
      testStore.put("lag-test-key", "lag-test-value", CacheWriteOptions.DEFAULT);

      // Data should be on master immediately
      String masterValue = getFromMaster("lag-test-key");
      assertThat(masterValue)
          .as("Data should be on master immediately after put()")
          .contains("lag-test-value");

      // Note: We can't reliably test that replica DOESN'T have data (replication is fast)
      // But we CAN verify the master has it, proving the write succeeded

      testStore.destroy();
    }

    @Test
    @DisplayName(
        "Regular put() vs putStrong() - both write data but putStrong() guarantees replication")
    void put_vs_putStrong_bothWriteData() {
      var propertiesWithReplica =
          RedisCacheProperties.withDefaultPrefixInvalidation(
              Duration.ofHours(1), 1, Duration.ofSeconds(5));
      var storeWithReplica =
          new RedisCacheStore(masterConnectionFactory, objectMapper, propertiesWithReplica);

      // Regular put (no WAIT guarantee)
      storeWithReplica.put("regular-put", "value1", CacheWriteOptions.DEFAULT);

      // Strong put (WAIT guarantees replication)
      storeWithReplica.putStrong("strong-put", "value2", CacheWriteOptions.DEFAULT);

      // Both should exist on master
      assertThat(getFromMaster("regular-put")).contains("value1");
      assertThat(getFromMaster("strong-put")).contains("value2");

      // After putStrong, we KNOW strong-put is on replica
      assertThat(getFromReplica("strong-put"))
          .as("putStrong guarantees data is on replica")
          .contains("value2");

      storeWithReplica.destroy();
    }
  }

  // === Failure Condition Tests ===

  @Nested
  @DisplayName("Failure Conditions")
  class FailureConditionTests {

    @Test
    @DisplayName("putStrong() fails when required replicas not available")
    void putStrong_failsWhenReplicasNotAvailable() {
      // Require 5 replicas (we only have 1)
      var properties =
          RedisCacheProperties.withDefaultPrefixInvalidation(
              Duration.ofHours(1), 5, Duration.ofMillis(100));
      var storeRequiring5Replicas =
          new RedisCacheStore(masterConnectionFactory, objectMapper, properties);

      assertThatThrownBy(
              () ->
                  storeRequiring5Replicas.putStrong(
                      "fail-key", "fail-value", CacheWriteOptions.DEFAULT))
          .isInstanceOf(CacheReplicationException.class)
          .hasMessageContaining("5")
          .hasMessageContaining("replicas");

      storeRequiring5Replicas.destroy();
    }

    @Test
    @DisplayName("putStrong() succeeds when exactly required replicas available")
    void putStrong_succeedsWhenExactlyRequiredReplicasAvailable() {
      // Require exactly 1 replica (we have 1)
      var properties =
          RedisCacheProperties.withDefaultPrefixInvalidation(
              Duration.ofHours(1), 1, Duration.ofSeconds(5));
      var storeRequiring1Replica =
          new RedisCacheStore(masterConnectionFactory, objectMapper, properties);

      // Should succeed without throwing
      storeRequiring1Replica.putStrong("success-key", "success-value", CacheWriteOptions.DEFAULT);

      // Verify data is on both master and replica
      assertThat(getFromMaster("success-key")).contains("success-value");
      assertThat(getFromReplica("success-key")).contains("success-value");

      storeRequiring1Replica.destroy();
    }
  }

  // === Configuration Verification Tests ===

  @Nested
  @DisplayName("Configuration Verification")
  class ConfigurationTests {

    @Test
    @DisplayName("Verify replica is connected to master")
    void verifyReplicaConnectedToMaster() {
      try (StatefulRedisConnection<String, String> conn = replicaClient.connect()) {
        String info = conn.sync().info("replication");
        assertThat(info)
            .as("Replica should report role:slave or role:replica")
            .satisfiesAnyOf(
                i -> assertThat(i).contains("role:slave"),
                i -> assertThat(i).contains("role:replica"));
      }
    }

    @Test
    @DisplayName("Verify master has replica connected")
    void verifyMasterHasReplicaConnected() {
      try (StatefulRedisConnection<String, String> conn = masterClient.connect()) {
        String info = conn.sync().info("replication");
        assertThat(info).as("Master should have at least 1 connected slave").contains("slave0:");
      }
    }
  }
}

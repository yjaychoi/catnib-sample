package com.catnib.poc.realtime.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.catnib.poc.contracts.events.RealtimeEnvelope;
import com.catnib.poc.contracts.events.RealtimeEventType;
import com.catnib.poc.contracts.events.RealtimeFanoutDeadLetterEvent;
import com.catnib.poc.contracts.events.TranslationUnitCreatedRealtimePayload;
import com.catnib.poc.platform.authz.ResourceType;
import com.catnib.poc.platform.desktop.DesktopRuntimeProperties;
import com.google.protobuf.util.JsonFormat;
import com.google.protobuf.util.Timestamps;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

@SuppressWarnings("NullAway.Init")
class DesktopFileFanoutDeadLetterSinkTest {

  @TempDir Path tempDir;

  @Test
  void appendsJsonlDeadLetterRecords() throws Exception {
    Path path = tempDir.resolve("fanout-dead-letter.jsonl");
    DesktopFileFanoutDeadLetterSink sink =
        new DesktopFileFanoutDeadLetterSink(
            properties(path, 16_384L, 10), desktopRuntimeProperties(tempDir));

    sink.publish(deadLetterEvent("tm-1", "tu-1", "first"));
    sink.publish(deadLetterEvent("tm-2", "tu-2", "second"));

    List<String> lines = Files.readAllLines(path);
    assertThat(lines).hasSize(2);
    assertThat(parse(lines.get(0)).getEnvelope().getTranslationUnitCreated().getTmId())
        .isEqualTo("tm-1");
    assertThat(parse(lines.get(1)).getEnvelope().getTranslationUnitCreated().getTmId())
        .isEqualTo("tm-2");
  }

  @Test
  void trimsOldestRecordsWhenRecordCapIsExceeded() throws Exception {
    Path path = tempDir.resolve("fanout-dead-letter.jsonl");
    DesktopFileFanoutDeadLetterSink sink =
        new DesktopFileFanoutDeadLetterSink(
            properties(path, 16_384L, 2), desktopRuntimeProperties(tempDir));

    sink.publish(deadLetterEvent("tm-1", "tu-1", "first"));
    sink.publish(deadLetterEvent("tm-2", "tu-2", "second"));
    sink.publish(deadLetterEvent("tm-3", "tu-3", "third"));

    List<String> lines = Files.readAllLines(path);
    assertThat(lines).hasSize(2);
    assertThat(parse(lines.get(0)).getEnvelope().getTranslationUnitCreated().getTmId())
        .isEqualTo("tm-2");
    assertThat(parse(lines.get(1)).getEnvelope().getTranslationUnitCreated().getTmId())
        .isEqualTo("tm-3");
  }

  @Test
  void rejectsSingleRecordLargerThanConfiguredFileCap() {
    Path path = tempDir.resolve("fanout-dead-letter.jsonl");
    DesktopFileFanoutDeadLetterSink sink =
        new DesktopFileFanoutDeadLetterSink(
            properties(path, 32L, 10), desktopRuntimeProperties(tempDir));

    assertThatThrownBy(
            () ->
                sink.publish(
                    deadLetterEvent(
                        "tm-1",
                        "tu-1",
                        "this record is intentionally too large for the configured cap")))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("exceeds configured max size");
  }

  @Test
  void usesCanonicalDesktopDataDirWhenNoExplicitDeadLetterPathIsConfigured() throws Exception {
    TranslationUnitFanoutProperties properties = new TranslationUnitFanoutProperties();
    DesktopRuntimeProperties desktopRuntimeProperties =
        desktopRuntimeProperties(tempDir.resolve("desktop-root"));
    DesktopFileFanoutDeadLetterSink sink =
        new DesktopFileFanoutDeadLetterSink(properties, desktopRuntimeProperties);

    sink.publish(deadLetterEvent("tm-1", "tu-1", "fallback"));

    assertThat(desktopRuntimeProperties.realtimeFanoutDeadLetterPath()).exists();
  }

  private TranslationUnitFanoutProperties properties(Path path, long maxBytes, int maxRecords) {
    TranslationUnitFanoutProperties properties = new TranslationUnitFanoutProperties();
    properties.setDesktopDeadLetterPath(path);
    properties.setDesktopDeadLetterMaxBytes(maxBytes);
    properties.setDesktopDeadLetterMaxRecords(maxRecords);
    return properties;
  }

  private DesktopRuntimeProperties desktopRuntimeProperties(Path dataDir) {
    DesktopRuntimeProperties properties = new DesktopRuntimeProperties();
    properties.setDataDir(dataDir);
    return properties;
  }

  private RealtimeFanoutDeadLetterEvent deadLetterEvent(
      String tmId, String tuId, String sourceSeg) {
    RealtimeEnvelope envelope =
        RealtimeEnvelope.newBuilder()
            .setTimestamp(Timestamps.fromMillis(1_741_478_400_000L))
            .setResourceType(ResourceType.TRANSLATION_MEMORY.toProto())
            .setResourceId(tmId)
            .setEventType(RealtimeEventType.TRANSLATION_UNIT_CREATED)
            .setTranslationUnitCreated(
                TranslationUnitCreatedRealtimePayload.newBuilder()
                    .setTmId(tmId)
                    .setTuId(tuId)
                    .setSourceLang("en")
                    .setSourceSeg(sourceSeg)
                    .build())
            .build();
    return RealtimeFanoutDeadLetterEvent.newBuilder()
        .setEnvelope(envelope)
        .setDestination("/topic/tm/" + tmId)
        .setAttemptCount(3)
        .setFailureClassification("SEND_FAILURE")
        .setFailureMessage("synthetic failure")
        .setFirstFailureAt(Timestamps.fromMillis(1_741_478_400_000L))
        .setLastFailureAt(Timestamps.fromMillis(1_741_478_401_000L))
        .setHubInstanceId("hub-test")
        .build();
  }

  private RealtimeFanoutDeadLetterEvent parse(String json) throws Exception {
    RealtimeFanoutDeadLetterEvent.Builder builder = RealtimeFanoutDeadLetterEvent.newBuilder();
    JsonFormat.parser().merge(json, builder);
    return builder.build();
  }
}

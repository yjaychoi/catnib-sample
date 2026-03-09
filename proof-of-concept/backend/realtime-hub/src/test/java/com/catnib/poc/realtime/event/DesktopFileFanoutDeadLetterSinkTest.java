package com.catnib.poc.realtime.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.catnib.poc.contracts.events.TranslationUnitCreatedEvent;
import com.catnib.poc.contracts.events.TranslationUnitFanoutDeadLetterEvent;
import com.google.protobuf.util.JsonFormat;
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
        new DesktopFileFanoutDeadLetterSink(properties(path, 16_384L, 10));

    sink.publish(deadLetterEvent("tm-1", "tu-1", "first"));
    sink.publish(deadLetterEvent("tm-2", "tu-2", "second"));

    List<String> lines = Files.readAllLines(path);
    assertThat(lines).hasSize(2);
    assertThat(parse(lines.get(0)).getOriginalEvent().getTmId()).isEqualTo("tm-1");
    assertThat(parse(lines.get(1)).getOriginalEvent().getTmId()).isEqualTo("tm-2");
  }

  @Test
  void trimsOldestRecordsWhenRecordCapIsExceeded() throws Exception {
    Path path = tempDir.resolve("fanout-dead-letter.jsonl");
    DesktopFileFanoutDeadLetterSink sink =
        new DesktopFileFanoutDeadLetterSink(properties(path, 16_384L, 2));

    sink.publish(deadLetterEvent("tm-1", "tu-1", "first"));
    sink.publish(deadLetterEvent("tm-2", "tu-2", "second"));
    sink.publish(deadLetterEvent("tm-3", "tu-3", "third"));

    List<String> lines = Files.readAllLines(path);
    assertThat(lines).hasSize(2);
    assertThat(parse(lines.get(0)).getOriginalEvent().getTmId()).isEqualTo("tm-2");
    assertThat(parse(lines.get(1)).getOriginalEvent().getTmId()).isEqualTo("tm-3");
  }

  @Test
  void rejectsSingleRecordLargerThanConfiguredFileCap() {
    Path path = tempDir.resolve("fanout-dead-letter.jsonl");
    DesktopFileFanoutDeadLetterSink sink =
        new DesktopFileFanoutDeadLetterSink(properties(path, 32L, 10));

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

  private TranslationUnitFanoutProperties properties(Path path, long maxBytes, int maxRecords) {
    TranslationUnitFanoutProperties properties = new TranslationUnitFanoutProperties();
    properties.setDesktopDeadLetterPath(path);
    properties.setDesktopDeadLetterMaxBytes(maxBytes);
    properties.setDesktopDeadLetterMaxRecords(maxRecords);
    return properties;
  }

  private TranslationUnitFanoutDeadLetterEvent deadLetterEvent(
      String tmId, String tuId, String sourceSeg) {
    TranslationUnitCreatedEvent originalEvent =
        TranslationUnitCreatedEvent.newBuilder()
            .setTmId(tmId)
            .setTuId(tuId)
            .setSourceLang("en")
            .setSourceSeg(sourceSeg)
            .setTenantId("tenant-1")
            .build();
    return TranslationUnitFanoutDeadLetterEvent.newBuilder()
        .setOriginalEvent(originalEvent)
        .setDestination("/topic/tm/" + tmId)
        .setAttemptCount(3)
        .setFailureClassification("SEND_FAILURE")
        .setFailureMessage("synthetic failure")
        .setFirstFailureAt("2026-03-09T00:00:00Z")
        .setLastFailureAt("2026-03-09T00:00:01Z")
        .setHubInstanceId("hub-test")
        .build();
  }

  private TranslationUnitFanoutDeadLetterEvent parse(String json) throws Exception {
    TranslationUnitFanoutDeadLetterEvent.Builder builder =
        TranslationUnitFanoutDeadLetterEvent.newBuilder();
    JsonFormat.parser().merge(json, builder);
    return builder.build();
  }
}

package com.catnib.poc.realtime.event;

import com.catnib.poc.contracts.events.RealtimeFanoutDeadLetterEvent;
import com.catnib.poc.platform.DesktopCondition;
import com.catnib.poc.platform.desktop.DesktopPathSecurity;
import com.catnib.poc.platform.desktop.DesktopRuntimeProperties;
import com.google.protobuf.util.JsonFormat;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Service;

/**
 * Desktop dead-letter sink that persists bounded JSONL records under the desktop data directory.
 */
@Service
@Conditional(DesktopCondition.class)
public class DesktopFileFanoutDeadLetterSink implements FanoutDeadLetterSink {

  private static final JsonFormat.Printer JSON_PRINTER =
      JsonFormat.printer().omittingInsignificantWhitespace();

  private final Path deadLetterPath;
  private final long maxBytes;
  private final int maxRecords;

  public DesktopFileFanoutDeadLetterSink(
      TranslationUnitFanoutProperties properties,
      DesktopRuntimeProperties desktopRuntimeProperties) {
    this.deadLetterPath =
        properties.getDesktopDeadLetterPath() != null
            ? properties.getDesktopDeadLetterPath().toAbsolutePath().normalize()
            : desktopRuntimeProperties.realtimeFanoutDeadLetterPath();
    this.maxBytes = properties.getDesktopDeadLetterMaxBytes();
    this.maxRecords = properties.getDesktopDeadLetterMaxRecords();
  }

  @Override
  public synchronized void publish(RealtimeFanoutDeadLetterEvent event) throws Exception {
    Path parent = deadLetterPath.toAbsolutePath().getParent();
    if (parent != null) {
      DesktopPathSecurity.ensureOwnerOnlyDirectory(parent);
    }

    List<String> records = new ArrayList<>();
    if (Files.exists(deadLetterPath)) {
      records.addAll(Files.readAllLines(deadLetterPath, StandardCharsets.UTF_8));
    }
    records.add(JSON_PRINTER.print(event));
    trimToBounds(records);
    writeAtomically(records);
  }

  private void trimToBounds(List<String> records) {
    while (records.size() > maxRecords) {
      records.remove(0);
    }
    while (!records.isEmpty() && serializedSize(records) > maxBytes) {
      if (records.size() == 1) {
        throw new IllegalStateException(
            "Dead-letter record exceeds configured max size of " + maxBytes + " bytes");
      }
      records.remove(0);
    }
  }

  private long serializedSize(List<String> records) {
    long size = 0L;
    for (String record : records) {
      size += record.getBytes(StandardCharsets.UTF_8).length + 1L;
    }
    return size;
  }

  private void writeAtomically(List<String> records) throws IOException {
    Path parent = deadLetterPath.getParent();
    String fileName = deadLetterPath.getFileName().toString();
    Path tempFile = Files.createTempFile(parent, fileName, ".tmp");
    try {
      String payload = String.join("\n", records) + "\n";
      Files.writeString(
          tempFile,
          payload,
          StandardCharsets.UTF_8,
          StandardOpenOption.TRUNCATE_EXISTING,
          StandardOpenOption.WRITE);
      DesktopPathSecurity.hardenOwnerOnlyFile(tempFile);
      Files.move(tempFile, deadLetterPath, StandardCopyOption.REPLACE_EXISTING);
      DesktopPathSecurity.hardenOwnerOnlyFile(deadLetterPath);
    } finally {
      Files.deleteIfExists(tempFile);
    }
  }
}

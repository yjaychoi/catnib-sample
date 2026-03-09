package com.catnib.poc.realtime.event;

import com.catnib.poc.common.DesktopCondition;
import com.catnib.poc.contracts.events.TranslationUnitFanoutDeadLetterEvent;
import com.google.protobuf.util.JsonFormat;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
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
  private static final Set<PosixFilePermission> DIRECTORY_PERMISSIONS =
      PosixFilePermissions.fromString("rwx------");
  private static final Set<PosixFilePermission> FILE_PERMISSIONS =
      PosixFilePermissions.fromString("rw-------");

  private final Path deadLetterPath;
  private final long maxBytes;
  private final int maxRecords;

  public DesktopFileFanoutDeadLetterSink(TranslationUnitFanoutProperties properties) {
    this.deadLetterPath = properties.getDesktopDeadLetterPath().toAbsolutePath();
    this.maxBytes = properties.getDesktopDeadLetterMaxBytes();
    this.maxRecords = properties.getDesktopDeadLetterMaxRecords();
  }

  @Override
  public synchronized void publish(TranslationUnitFanoutDeadLetterEvent event) throws Exception {
    Path parent = deadLetterPath.toAbsolutePath().getParent();
    if (parent != null) {
      Files.createDirectories(parent);
      applyOwnerOnlyPermissions(parent, DIRECTORY_PERMISSIONS);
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
      applyOwnerOnlyPermissions(tempFile, FILE_PERMISSIONS);
      Files.move(tempFile, deadLetterPath, StandardCopyOption.REPLACE_EXISTING);
      applyOwnerOnlyPermissions(deadLetterPath, FILE_PERMISSIONS);
    } finally {
      Files.deleteIfExists(tempFile);
    }
  }

  private static void applyOwnerOnlyPermissions(Path path, Set<PosixFilePermission> permissions)
      throws IOException {
    PosixFileAttributeView attributeView =
        Files.getFileAttributeView(path, PosixFileAttributeView.class);
    if (attributeView != null) {
      Files.setPosixFilePermissions(path, permissions);
    }
  }
}

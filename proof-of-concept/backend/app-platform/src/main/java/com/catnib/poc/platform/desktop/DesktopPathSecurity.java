package com.catnib.poc.platform.desktop;

import java.io.IOException;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Shared owner-only filesystem hardening for desktop runtime paths. */
public final class DesktopPathSecurity {

  private static final Logger log = LoggerFactory.getLogger(DesktopPathSecurity.class);
  private static final Set<PosixFilePermission> DIRECTORY_PERMISSIONS =
      PosixFilePermissions.fromString("rwx------");
  private static final Set<PosixFilePermission> FILE_PERMISSIONS =
      PosixFilePermissions.fromString("rw-------");
  private static final Set<String> loggedUnsupportedFileStores = ConcurrentHashMap.newKeySet();

  private DesktopPathSecurity() {}

  public static void ensureOwnerOnlyDirectory(Path path) throws IOException {
    Path normalizedPath = path.toAbsolutePath().normalize();
    List<Path> directoriesToHarden = new ArrayList<>();
    Path current = normalizedPath;
    while (current != null && !Files.exists(current)) {
      directoriesToHarden.add(0, current);
      current = current.getParent();
    }

    Files.createDirectories(normalizedPath);
    if (directoriesToHarden.isEmpty()) {
      hardenPath(normalizedPath, DIRECTORY_PERMISSIONS, "directory");
      return;
    }
    for (Path directory : directoriesToHarden) {
      hardenPath(directory, DIRECTORY_PERMISSIONS, "directory");
    }
  }

  public static void ensureOwnerOnlyDirectories(Path managedRoot, Path target) throws IOException {
    Path normalizedRoot = managedRoot.toAbsolutePath().normalize();
    Path normalizedTarget = target.toAbsolutePath().normalize();
    if (!normalizedTarget.startsWith(normalizedRoot)) {
      throw new IllegalArgumentException(
          "Desktop path hardening target must stay under managed root: "
              + normalizedRoot
              + " -> "
              + normalizedTarget);
    }

    Files.createDirectories(normalizedTarget);
    for (Path directory : directoriesBetween(normalizedRoot, normalizedTarget)) {
      hardenPath(directory, DIRECTORY_PERMISSIONS, "directory");
    }
  }

  public static void hardenOwnerOnlyFile(Path file) throws IOException {
    hardenPath(file.toAbsolutePath().normalize(), FILE_PERMISSIONS, "file");
  }

  private static Set<Path> directoriesBetween(Path managedRoot, Path target) {
    Set<Path> directories = new LinkedHashSet<>();
    directories.add(managedRoot);

    Path current = managedRoot;
    for (Path segment : managedRoot.relativize(target)) {
      current = current.resolve(segment.toString());
      directories.add(current);
    }
    return directories;
  }

  private static void hardenPath(Path path, Set<PosixFilePermission> permissions, String kind)
      throws IOException {
    PosixFileAttributeView attributeView =
        Files.getFileAttributeView(path, PosixFileAttributeView.class);
    if (attributeView == null) {
      logUnsupported(path, kind);
      return;
    }
    Files.setPosixFilePermissions(path, permissions);
  }

  private static void logUnsupported(Path path, String kind) {
    String fileStoreKey = fileStoreKey(path);
    if (loggedUnsupportedFileStores.add(fileStoreKey + ":" + kind)) {
      log.info(
          "POSIX owner-only hardening unavailable for desktop {} path {} (fileStore={}); continuing without permission changes",
          kind,
          path,
          fileStoreKey);
    }
  }

  private static String fileStoreKey(Path path) {
    try {
      FileStore fileStore = Files.getFileStore(path);
      return fileStore.name() + ":" + fileStore.type();
    } catch (IOException ignored) {
      return "unresolved:" + path.getRoot();
    }
  }
}

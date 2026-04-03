package com.catnib.poc.documentio.okapi;

import java.io.InputStream;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import net.sf.okapi.common.filters.FilterConfiguration;
import net.sf.okapi.common.filters.IFilterConfigurationMapper;
import net.sf.okapi.common.filters.ThreadSafeFilterConfigurationMapper;
import net.sf.okapi.common.resource.RawDocument;
import net.sf.okapi.filters.openxml.ConditionalParameters;
import net.sf.okapi.filters.openxml.OpenXMLFilter;
import net.sf.okapi.lib.segmentation.SRXDocument;
import net.sf.okapi.steps.common.FilterEventsWriterStep;
import net.sf.okapi.steps.common.RawDocumentToFilterEventsStep;
import org.springframework.stereotype.Component;

@Component
public class OkapiRuntimeSupport {

  public static final String OKAPI_VERSION = "1.48.0";
  public static final String FILTER_ID = "okf_openxml";
  public static final String FILTER_CONFIG_ID = "okf_openxml@minicat";

  private final String serializedParameters;
  private final String filterConfigFingerprint;
  private final String profileFingerprint;
  private final String artifactSignal;
  private final String artifactFingerprint;

  public OkapiRuntimeSupport() {
    ConditionalParameters params = new ConditionalParameters();
    params.setTranslatePowerpointNotes(false);
    params.setTranslatePowerpointMasters(false);
    params.setTranslateComments(false);
    params.setTranslatePowerpointComments(false);
    params.setTranslateWordHeadersFooters(false);
    params.setTranslateDocProperties(false);
    params.setTranslatePowerpointDocProperties(false);
    params.setTranslatePowerpointDiagramData(false);
    params.setTranslatePowerpointCharts(false);
    params.setTranslateWordGraphicName(false);
    params.setTranslateWordGraphicDescription(false);
    params.setTranslatePowerpointGraphicName(false);
    params.setTranslatePowerpointGraphicDescription(false);
    params.setTranslatePowerpointCachedChartStrings(false);
    params.setTranslatePowerpointCachedChartNumbers(false);
    params.setTranslatePowerpointHidden(false);
    params.setTranslateWordHidden(false);
    params.setTranslateExcelHidden(false);
    params.setTranslateExcelSheetNames(false);
    params.setTranslateExcelCellsCopied(true);
    params.setAddLineSeparatorCharacter(false);
    params.setLineSeparatorReplacement('\n');
    params.setCleanupAggressively(true);
    params.setIgnoreWhitespaceStyles(true);
    params.setAllowEmptyTargets(true);

    this.serializedParameters = params.toString();
    this.filterConfigFingerprint = filterConfigFingerprint(serializedParameters);
    this.profileFingerprint = Hashing.sha256(explicitProfileString());
    this.artifactSignal = runtimeArtifactSignal();
    this.artifactFingerprint = Hashing.sha256(artifactSignal);
  }

  public String serializedParameters() {
    return serializedParameters;
  }

  public String filterConfigFingerprint() {
    return filterConfigFingerprint;
  }

  public String filterConfigFingerprint(String serializedPayload) {
    return Hashing.sha256(canonicalizePayload(serializedPayload));
  }

  public String profileFingerprint() {
    return profileFingerprint;
  }

  public String artifactFingerprint() {
    return artifactFingerprint;
  }

  public IFilterConfigurationMapper createFrozenMapper() {
    return createFrozenMapper(serializedParameters);
  }

  public IFilterConfigurationMapper createFrozenMapper(String serializedPayload) {
    String effectivePayload = requireSerializedPayload(serializedPayload);
    Map<String, FilterConfiguration> configMap =
        new ThreadSafeFilterConfigurationMapper.ConfigBuilder()
            .addConfigurations(OpenXMLFilter.class)
            .addCustomConfiguration(FILTER_CONFIG_ID, effectivePayload)
            .build();
    return new FrozenFilterConfigurationMapper(configMap);
  }

  private String explicitProfileString() {
    Map<String, String> profile = new LinkedHashMap<>();
    profile.put("translatePowerpointNotes", "false");
    profile.put("translatePowerpointMasters", "false");
    profile.put("translateComments", "false");
    profile.put("translatePowerpointComments", "false");
    profile.put("translateWordHeadersFooters", "false");
    profile.put("translateDocProperties", "false");
    profile.put("translatePowerpointDocProperties", "false");
    profile.put("translatePowerpointDiagramData", "false");
    profile.put("translatePowerpointCharts", "false");
    profile.put("translateWordGraphicName", "false");
    profile.put("translateWordGraphicDescription", "false");
    profile.put("translatePowerpointGraphicName", "false");
    profile.put("translatePowerpointGraphicDescription", "false");
    profile.put("translatePowerpointCachedChartStrings", "false");
    profile.put("translatePowerpointCachedChartNumbers", "false");
    profile.put("translatePowerpointHidden", "false");
    profile.put("translateWordHidden", "false");
    profile.put("translateExcelHidden", "false");
    profile.put("translateExcelSheetNames", "false");
    profile.put("translateExcelCellsCopied", "true");
    profile.put("addLineSeparatorCharacter", "false");
    profile.put("lineSeparatorReplacement", "\\n");
    profile.put("cleanupAggressively", "true");
    profile.put("ignoreWhitespaceStyles", "true");
    profile.put("allowEmptyTargets", "true");
    return new TreeMap<>(profile).toString();
  }

  private String requireSerializedPayload(String serializedPayload) {
    if (serializedPayload == null || serializedPayload.isBlank()) {
      throw new IllegalArgumentException("serializedPayload must not be blank");
    }
    return serializedPayload;
  }

  private String canonicalizePayload(String payload) {
    requireSerializedPayload(payload);
    String[] parts = payload.replace("\r", "\n").split("\n");
    TreeMap<String, String> sorted = new TreeMap<>();
    for (String part : parts) {
      String trimmed = part.trim();
      if (trimmed.isEmpty()) {
        continue;
      }
      int idx = trimmed.indexOf('=');
      if (idx > 0) {
        sorted.put(trimmed.substring(0, idx).trim(), trimmed.substring(idx + 1).trim());
      } else {
        sorted.put(trimmed, "");
      }
    }
    return sorted.toString();
  }

  private String runtimeArtifactSignal() {
    TreeMap<String, String> signals = new TreeMap<>();
    signals.put("okapi-core", artifactSignal(RawDocument.class));
    signals.put("okapi-lib-segmentation", artifactSignal(SRXDocument.class));
    signals.put("okapi-filter-openxml", artifactSignal(OpenXMLFilter.class));
    signals.put("okapi-step-common", artifactSignal(RawDocumentToFilterEventsStep.class));
    signals.put("okapi-step-common-writer", artifactSignal(FilterEventsWriterStep.class));

    StringBuilder builder = new StringBuilder();
    signals.forEach(
        (artifact, signal) -> builder.append(artifact).append("|").append(signal).append("\n"));
    return builder.toString();
  }

  private String artifactSignal(Class<?> type) {
    try {
      URL location = type.getProtectionDomain().getCodeSource().getLocation();
      String locationString = location == null ? "unknown" : location.toString();
      Path path = toPath(location);
      if (path != null && Files.isRegularFile(path)) {
        return "location="
            + path.toAbsolutePath().normalize()
            + "|sha256="
            + Hashing.sha256(Files.readAllBytes(path));
      }

      String classResource = type.getName().replace('.', '/') + ".class";
      try (InputStream stream = type.getClassLoader().getResourceAsStream(classResource)) {
        if (stream != null) {
          return "location="
              + locationString
              + "|fallbackClassSha256="
              + Hashing.sha256(stream.readAllBytes());
        }
      }
      return "location=" + locationString + "|sha256=unavailable";
    } catch (Exception e) {
      return "error=" + e.getClass().getSimpleName();
    }
  }

  private Path toPath(URL location) {
    if (location == null) {
      return null;
    }
    try {
      return Paths.get(location.toURI());
    } catch (Exception e) {
      return null;
    }
  }
}

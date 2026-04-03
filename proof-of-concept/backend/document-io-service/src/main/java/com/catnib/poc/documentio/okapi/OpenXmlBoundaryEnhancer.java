package com.catnib.poc.documentio.okapi;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

@Component
public class OpenXmlBoundaryEnhancer {

  private static final String PROVENANCE_IMPORT_ENHANCER = "IMPORT_ENHANCER";
  private static final String AVAILABILITY_RESOLVED = "RESOLVED";
  private static final String AVAILABILITY_UNAVAILABLE = "UNAVAILABLE";
  private static final String AVAILABILITY_UNRESOLVED = "UNRESOLVED";

  public Map<String, Map<String, SignalState>> enhance(
      String formatKind, Path skeletonPath, List<CapturedTextUnit> capturedTextUnits) {
    if (skeletonPath == null
        || formatKind == null
        || capturedTextUnits == null
        || capturedTextUnits.isEmpty()) {
      return Map.of();
    }

    String normalizedFormat = formatKind.trim().toLowerCase(Locale.ROOT);
    if (!"pptx".equals(normalizedFormat) && !"docx".equals(normalizedFormat)) {
      return Map.of();
    }

    Set<String> relevantSubdocuments = relevantSubdocuments(normalizedFormat, capturedTextUnits);
    List<ScopeRecord> scopeRecords =
        "pptx".equals(normalizedFormat)
            ? parsePptx(skeletonPath, relevantSubdocuments)
            : parseDocx(skeletonPath, relevantSubdocuments);
    return assign(normalizedFormat, capturedTextUnits, scopeRecords);
  }

  private Set<String> relevantSubdocuments(
      String formatKind, List<CapturedTextUnit> capturedTextUnits) {
    Set<String> subdocuments = new TreeSet<>();
    for (CapturedTextUnit captured : capturedTextUnits) {
      String subdocumentName = captured.subdocumentName();
      if (subdocumentName == null || subdocumentName.isBlank()) {
        continue;
      }
      if ("pptx".equals(formatKind)
          && subdocumentName.startsWith("ppt/")
          && subdocumentName.endsWith(".xml")) {
        subdocuments.add(subdocumentName);
      }
      if ("docx".equals(formatKind)
          && subdocumentName.startsWith("word/")
          && subdocumentName.endsWith(".xml")) {
        subdocuments.add(subdocumentName);
      }
    }
    return subdocuments;
  }

  private Map<String, Map<String, SignalState>> assign(
      String formatKind, List<CapturedTextUnit> capturedTextUnits, List<ScopeRecord> scopeRecords) {
    Map<String, List<ScopeRecord>> recordsBySubdocument =
        scopeRecords.stream()
            .collect(
                Collectors.groupingBy(
                    ScopeRecord::subdocumentName, LinkedHashMap::new, Collectors.toList()));
    Map<String, List<CapturedScope>> capturedBySubdocument =
        capturedBySubdocument(capturedTextUnits);

    Map<String, Map<String, SignalState>> signalsByAnchorKey = new LinkedHashMap<>();
    for (Map.Entry<String, List<CapturedScope>> entry : capturedBySubdocument.entrySet()) {
      List<ScopeRecord> records = recordsBySubdocument.getOrDefault(entry.getKey(), List.of());
      for (CapturedScope capture : entry.getValue()) {
        List<ScopeRecord> candidates = matchingCandidates(records, capture);
        signalsByAnchorKey.put(capture.anchorKey(), signalStatesFor(formatKind, candidates));
      }
    }
    return signalsByAnchorKey;
  }

  private Map<String, List<CapturedScope>> capturedBySubdocument(
      List<CapturedTextUnit> capturedTextUnits) {
    Map<String, List<CapturedScope>> grouped = new LinkedHashMap<>();
    for (CapturedTextUnit captured : capturedTextUnits) {
      grouped
          .computeIfAbsent(captured.subdocumentName(), ignored -> new ArrayList<>())
          .add(baseCapturedScope(captured));
    }

    Map<String, List<CapturedScope>> contextualized = new LinkedHashMap<>();
    for (Map.Entry<String, List<CapturedScope>> entry : grouped.entrySet()) {
      List<CapturedScope> captures = entry.getValue();
      List<CapturedScope> withContext = new ArrayList<>(captures.size());
      for (int i = 0; i < captures.size(); i++) {
        CapturedScope capture = captures.get(i);
        String previousFingerprint = i > 0 ? captures.get(i - 1).matchFingerprint() : null;
        String nextFingerprint =
            i + 1 < captures.size() ? captures.get(i + 1).matchFingerprint() : null;
        withContext.add(capture.withContext(previousFingerprint, nextFingerprint));
      }
      contextualized.put(entry.getKey(), withContext);
    }
    return contextualized;
  }

  private CapturedScope baseCapturedScope(CapturedTextUnit captured) {
    String matchText = normalizeCapturedText(captured.sourcePlainText());
    return new CapturedScope(
        anchorKey(captured),
        captured.subdocumentName(),
        captured.tuId(),
        captured.parentId(),
        captured.parentResourceType(),
        captured.referent(),
        captured.sourceFingerprint(),
        matchText,
        fingerprint(matchText),
        null,
        null);
  }

  private List<ScopeRecord> matchingCandidates(List<ScopeRecord> records, CapturedScope capture) {
    if (records.isEmpty() || capture.matchText().isBlank()) {
      return List.of();
    }

    List<ScopeRecord> exact =
        records.stream()
            .filter(record -> Objects.equals(record.textFingerprint(), capture.matchFingerprint()))
            .toList();
    List<ScopeRecord> candidates =
        exact.isEmpty()
            ? records.stream()
                .filter(record -> comparable(record.matchText(), capture.matchText()))
                .toList()
            : exact;
    if (candidates.isEmpty()) {
      return List.of();
    }

    int bestContext =
        candidates.stream()
            .mapToInt(candidate -> contextScore(records, capture, candidate))
            .max()
            .orElse(0);
    if (bestContext <= 0) {
      return candidates;
    }
    return candidates.stream()
        .filter(candidate -> contextScore(records, capture, candidate) == bestContext)
        .toList();
  }

  private int contextScore(
      List<ScopeRecord> records, CapturedScope capture, ScopeRecord candidate) {
    int score = 0;
    if (capture.previousFingerprint() != null
        && Objects.equals(previousFingerprint(records, candidate), capture.previousFingerprint())) {
      score++;
    }
    if (capture.nextFingerprint() != null
        && Objects.equals(nextFingerprint(records, candidate), capture.nextFingerprint())) {
      score++;
    }
    return score;
  }

  private String previousFingerprint(List<ScopeRecord> records, ScopeRecord candidate) {
    int previousIndex = candidate.sequence() - 1;
    if (previousIndex < 0 || previousIndex >= records.size()) {
      return null;
    }
    return records.get(previousIndex).textFingerprint();
  }

  private String nextFingerprint(List<ScopeRecord> records, ScopeRecord candidate) {
    int nextIndex = candidate.sequence() + 1;
    if (nextIndex < 0 || nextIndex >= records.size()) {
      return null;
    }
    return records.get(nextIndex).textFingerprint();
  }

  private Map<String, SignalState> signalStatesFor(
      String formatKind, List<ScopeRecord> candidates) {
    Map<String, SignalState> states = new LinkedHashMap<>();
    for (String signalName : signalNames(formatKind)) {
      if (candidates.isEmpty()) {
        states.put(signalName, unresolvedSignal());
        continue;
      }
      Set<String> distinctValues = new LinkedHashSet<>();
      for (ScopeRecord candidate : candidates) {
        String value = trimToNull(candidate.values().get(signalName));
        if (value != null) {
          distinctValues.add(value);
        }
      }
      if (distinctValues.size() == 1) {
        states.put(signalName, resolvedSignal(distinctValues.iterator().next()));
      } else if (distinctValues.isEmpty()) {
        states.put(signalName, unavailableSignal());
      } else {
        states.put(signalName, unresolvedSignal());
      }
    }
    return states;
  }

  private List<String> signalNames(String formatKind) {
    return switch (formatKind) {
      case "pptx" -> List.of("frameContainerKey");
      case "docx" -> List.of("docxCellScopeKey", "docxJoinScopeKey");
      default -> List.of();
    };
  }

  private SignalState resolvedSignal(String value) {
    return new SignalState(value, PROVENANCE_IMPORT_ENHANCER, AVAILABILITY_RESOLVED);
  }

  private SignalState unavailableSignal() {
    return new SignalState(null, PROVENANCE_IMPORT_ENHANCER, AVAILABILITY_UNAVAILABLE);
  }

  private SignalState unresolvedSignal() {
    return new SignalState(null, PROVENANCE_IMPORT_ENHANCER, AVAILABILITY_UNRESOLVED);
  }

  private List<ScopeRecord> parsePptx(Path skeletonPath, Set<String> relevantSubdocuments) {
    List<ScopeRecord> records = new ArrayList<>();
    try (ZipFile zipFile = new ZipFile(skeletonPath.toFile())) {
      for (String subdocumentName : relevantSubdocuments) {
        ZipEntry entry = zipFile.getEntry(subdocumentName);
        if (entry == null || entry.isDirectory()) {
          continue;
        }
        Document document = parseXml(zipFile, entry);
        Element root = document.getDocumentElement();
        if (root == null) {
          continue;
        }
        Deque<String> path = new ArrayDeque<>();
        path.addLast(localPathSegment(root.getLocalName(), 1));
        collectPptxScopeRecords(root, entry.getName(), path, records);
      }
    } catch (IOException e) {
      throw new BoundaryEnhancementException(
          "Failed to inspect OpenXML package for boundary enhancement", e);
    }
    return records;
  }

  private void collectPptxScopeRecords(
      Element element, String entryName, Deque<String> path, List<ScopeRecord> records) {
    emitPptxScopeRecord(element, entryName, path, records);

    Map<String, Integer> countsByLocalName = new HashMap<>();
    NodeList children = element.getChildNodes();
    for (int i = 0; i < children.getLength(); i++) {
      Node child = children.item(i);
      if (!(child instanceof Element childElement)) {
        continue;
      }
      String localName = childElement.getLocalName();
      if (localName == null) {
        continue;
      }
      int count = countsByLocalName.merge(localName, 1, Integer::sum);
      path.addLast(localPathSegment(localName, count));
      collectPptxScopeRecords(childElement, entryName, path, records);
      path.removeLast();
    }
  }

  private void emitPptxScopeRecord(
      Element element, String entryName, Deque<String> path, List<ScopeRecord> records) {
    String visibleText = null;
    if (directChild(element, "txBody") != null) {
      visibleText = normalizeXmlText(extractPptxText(element));
    } else if (hasPptxTableText(element)) {
      visibleText = normalizeXmlText(extractPptxText(element));
    }
    if (visibleText == null || visibleText.isBlank()) {
      return;
    }

    records.add(
        new ScopeRecord(
            entryName,
            sequenceFor(records, entryName),
            String.join("/", path),
            visibleText,
            fingerprint(visibleText),
            Map.of("frameContainerKey", entryName + "#" + String.join("/", path))));
  }

  private boolean hasPptxTableText(Element element) {
    if (!"graphicFrame".equals(element.getLocalName())) {
      return false;
    }
    Element graphic = directChild(element, "graphic");
    return graphic != null && firstDescendant(graphic, "tbl") != null;
  }

  private List<ScopeRecord> parseDocx(Path skeletonPath, Set<String> relevantSubdocuments) {
    List<ScopeRecord> records = new ArrayList<>();
    try (ZipFile zipFile = new ZipFile(skeletonPath.toFile())) {
      for (String subdocumentName : relevantSubdocuments) {
        ZipEntry entry = zipFile.getEntry(subdocumentName);
        if (entry == null || entry.isDirectory()) {
          continue;
        }
        Document document = parseXml(zipFile, entry);
        Element root = document.getDocumentElement();
        if (root == null) {
          continue;
        }
        Deque<String> path = new ArrayDeque<>();
        path.addLast(localPathSegment(root.getLocalName(), 1));
        collectDocxParagraphScopes(root, entry.getName(), path, records);
      }
    } catch (IOException e) {
      throw new BoundaryEnhancementException(
          "Failed to inspect OpenXML package for boundary enhancement", e);
    }
    return records;
  }

  private void collectDocxParagraphScopes(
      Element parent, String entryName, Deque<String> path, List<ScopeRecord> records) {
    Map<String, Integer> countsByLocalName = new HashMap<>();
    NodeList children = parent.getChildNodes();
    for (int i = 0; i < children.getLength(); i++) {
      Node child = children.item(i);
      if (!(child instanceof Element element)) {
        continue;
      }
      String localName = element.getLocalName();
      if (localName == null) {
        continue;
      }
      int count = countsByLocalName.merge(localName, 1, Integer::sum);
      path.addLast(localPathSegment(localName, count));
      if ("p".equals(localName)) {
        String visibleText = normalizeXmlText(extractDocxParagraphText(element));
        if (!visibleText.isBlank()) {
          String joinScopeKey = entryName + "#" + String.join("/", path);
          String cellScopeKey = cellScopeKey(entryName, path);
          Map<String, String> values = new LinkedHashMap<>();
          if (cellScopeKey != null) {
            values.put("docxCellScopeKey", cellScopeKey);
          }
          values.put("docxJoinScopeKey", joinScopeKey);
          records.add(
              new ScopeRecord(
                  entryName,
                  sequenceFor(records, entryName),
                  String.join("/", path),
                  visibleText,
                  fingerprint(visibleText),
                  values));
        }
      } else {
        collectDocxParagraphScopes(element, entryName, path, records);
      }
      path.removeLast();
    }
  }

  private String cellScopeKey(String entryName, Deque<String> path) {
    List<String> cellPath =
        path.stream()
            .filter(
                step -> step.startsWith("tbl[") || step.startsWith("tr[") || step.startsWith("tc["))
            .toList();
    if (cellPath.isEmpty() || cellPath.stream().noneMatch(step -> step.startsWith("tc["))) {
      return null;
    }
    return entryName + "#" + String.join("/", cellPath);
  }

  private String normalizeCapturedText(String text) {
    if (text == null || text.isBlank()) {
      return "";
    }
    StringBuilder visible = new StringBuilder(text.length());
    int index = 0;
    while (index < text.length()) {
      int nextTag = text.indexOf('<', index);
      if (nextTag < 0) {
        visible.append(text.substring(index));
        break;
      }
      visible.append(text, index, nextTag);
      var match = InlineTagCodec.parseTagAt(text, nextTag);
      if (match.isEmpty()) {
        visible.append('<');
        index = nextTag + 1;
        continue;
      }
      InlineTagCodec.InlineTag tag = match.get().tag();
      if (tag.kind() == InlineTagCodec.TagKind.PH
          && tag.shape() == InlineTagCodec.TagShape.SELF_CLOSING) {
        PlaceholderIdentityCodec.parseTagToken(tag.rawToken())
            .ifPresent(
                placeholder -> {
                  if (PlaceholderIdentityCodec.isLineBreakKind(placeholder.kind())) {
                    visible.append('\n');
                  } else if ("tab".equals(placeholder.kind())) {
                    visible.append('\t');
                  } else {
                    visible.append('\uFFFC');
                  }
                });
      }
      index = match.get().endIndex();
    }
    return normalizeXmlText(visible.toString());
  }

  private String normalizeXmlText(String text) {
    if (text == null || text.isBlank()) {
      return "";
    }
    String normalized = UnicodeOffsets.nfc(text).replace("\r", "");
    normalized = normalized.replaceAll("[\\t\\x0B\\f ]+", " ");
    normalized = normalized.replaceAll(" *\\n *", "\n");
    normalized = normalized.replaceAll("\\n{2,}", "\n");
    return normalized.trim();
  }

  private boolean comparable(String left, String right) {
    if (left == null || right == null || left.isBlank() || right.isBlank()) {
      return false;
    }
    return left.equals(right) || left.contains(right) || right.contains(left);
  }

  private String fingerprint(String text) {
    String normalized = trimToNull(text);
    return normalized == null ? "" : Hashing.sha256(normalized);
  }

  private String trimToNull(String value) {
    if (value == null) {
      return null;
    }
    String trimmed = value.trim();
    return trimmed.isEmpty() ? null : trimmed;
  }

  private String anchorKey(CapturedTextUnit captured) {
    return AnchorKeys.from(
        captured.subdocumentName(),
        captured.tuId(),
        captured.parentId(),
        captured.parentResourceType(),
        captured.referent());
  }

  private int sequenceFor(List<ScopeRecord> records, String entryName) {
    int sequence = 0;
    for (ScopeRecord record : records) {
      if (entryName.equals(record.subdocumentName())) {
        sequence++;
      }
    }
    return sequence;
  }

  private String localPathSegment(String localName, int count) {
    return (localName == null || localName.isBlank() ? "unknown" : localName) + "[" + count + "]";
  }

  private Document parseXml(ZipFile zipFile, ZipEntry entry) {
    try (InputStream inputStream = zipFile.getInputStream(entry)) {
      DocumentBuilderFactory factory = secureDocumentBuilderFactory();
      return factory.newDocumentBuilder().parse(inputStream);
    } catch (BoundaryEnhancementException ex) {
      throw ex;
    } catch (ParserConfigurationException e) {
      throw new BoundaryEnhancementException(
          "Secure XML parser unavailable for OpenXML boundary enhancement", e);
    } catch (SAXException | IOException e) {
      throw new BoundaryEnhancementException(
          "Failed to safely parse OpenXML part " + entry.getName(), e);
    }
  }

  private DocumentBuilderFactory secureDocumentBuilderFactory() {
    DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
    factory.setNamespaceAware(true);
    try {
      factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
      factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
      factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
      factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
      factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
      factory.setXIncludeAware(false);
      factory.setExpandEntityReferences(false);
      factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
      factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
    } catch (ParserConfigurationException
        | IllegalArgumentException
        | UnsupportedOperationException e) {
      throw new BoundaryEnhancementException(
          "Secure XML parser unavailable for OpenXML boundary enhancement", e);
    }
    return factory;
  }

  private Element firstDescendant(Element root, String localName) {
    if (root == null) {
      return null;
    }
    if (localName.equals(root.getLocalName())) {
      return root;
    }
    NodeList children = root.getChildNodes();
    for (int i = 0; i < children.getLength(); i++) {
      Node child = children.item(i);
      if (child instanceof Element element) {
        Element match = firstDescendant(element, localName);
        if (match != null) {
          return match;
        }
      }
    }
    return null;
  }

  private Element directChild(Element parent, String localName) {
    NodeList children = parent.getChildNodes();
    for (int i = 0; i < children.getLength(); i++) {
      Node child = children.item(i);
      if (child instanceof Element element && localName.equals(element.getLocalName())) {
        return element;
      }
    }
    return null;
  }

  private String extractPptxText(Element element) {
    StringBuilder builder = new StringBuilder();
    appendPptxText(builder, element);
    return builder.toString();
  }

  private void appendPptxText(StringBuilder builder, Element element) {
    String localName = element.getLocalName();
    if ("t".equals(localName)) {
      builder.append(element.getTextContent());
      return;
    }
    if ("br".equals(localName)) {
      builder.append('\n');
      return;
    }
    if ("tab".equals(localName)) {
      builder.append('\t');
      return;
    }
    NodeList children = element.getChildNodes();
    for (int i = 0; i < children.getLength(); i++) {
      Node child = children.item(i);
      if (child instanceof Element childElement) {
        appendPptxText(builder, childElement);
      }
    }
  }

  private String extractDocxParagraphText(Element paragraph) {
    StringBuilder builder = new StringBuilder();
    appendDocxText(builder, paragraph);
    return builder.toString();
  }

  private void appendDocxText(StringBuilder builder, Element element) {
    String localName = element.getLocalName();
    if ("t".equals(localName)) {
      builder.append(element.getTextContent());
      return;
    }
    if ("br".equals(localName) || "cr".equals(localName)) {
      builder.append('\n');
      return;
    }
    if ("tab".equals(localName)) {
      builder.append('\t');
      return;
    }
    NodeList children = element.getChildNodes();
    for (int i = 0; i < children.getLength(); i++) {
      Node child = children.item(i);
      if (child instanceof Element childElement) {
        appendDocxText(builder, childElement);
      }
    }
  }

  public record SignalState(String value, String provenance, String availability) {
    public Map<String, Object> toJsonMap() {
      Map<String, Object> json = new LinkedHashMap<>();
      if (value != null && !value.isBlank()) {
        json.put("value", value);
      }
      json.put("provenance", provenance);
      json.put("availability", availability);
      return json;
    }
  }

  public static final class BoundaryEnhancementException extends RuntimeException {
    public BoundaryEnhancementException(String message, Throwable cause) {
      super(message, cause);
    }
  }

  private record ScopeRecord(
      String subdocumentName,
      int sequence,
      String pathKey,
      String matchText,
      String textFingerprint,
      Map<String, String> values) {}

  private record CapturedScope(
      String anchorKey,
      String subdocumentName,
      String tuId,
      String parentResourceId,
      String parentResourceType,
      boolean referent,
      String sourceFingerprint,
      String matchText,
      String matchFingerprint,
      String previousFingerprint,
      String nextFingerprint) {

    private CapturedScope withContext(String previousFingerprint, String nextFingerprint) {
      return new CapturedScope(
          anchorKey,
          subdocumentName,
          tuId,
          parentResourceId,
          parentResourceType,
          referent,
          sourceFingerprint,
          matchText,
          matchFingerprint,
          previousFingerprint,
          nextFingerprint);
    }
  }
}

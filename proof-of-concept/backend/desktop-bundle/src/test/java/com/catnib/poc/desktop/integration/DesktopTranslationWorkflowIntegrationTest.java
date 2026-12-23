package com.catnib.poc.desktop.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.desktop.security.DesktopSecurityFilter;
import com.catnib.poc.desktop.test.BaseDesktopIntegrationTest;
import com.catnib.poc.desktop.test.SampleDocx;
import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.reactive.server.WebTestClient;
import tools.jackson.databind.JsonNode;

/** Runs import, translation and export against the real Okapi pipeline, with nothing mocked. */
@BaseDesktopIntegrationTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      "catnib.desktop.auth.mode=STRICT",
      "catnib.desktop.secret-negotiation.enabled=false"
    })
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class DesktopTranslationWorkflowIntegrationTest {

  private static final String DESKTOP_SECRET =
      "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
  private static final String DOCX_CONTENT_TYPE =
      "application/vnd.openxmlformats-officedocument.wordprocessingml.document";

  @LocalServerPort private int port;

  @Autowired private DesktopSecurityFilter desktopSecurityFilter;

  @Autowired
  @Qualifier("editorDataSource")
  private DataSource editorDataSource;

  private WebTestClient webClient;

  @BeforeEach
  void setUp() {
    desktopSecurityFilter.setExpectedSecret(DESKTOP_SECRET);
    webClient =
        WebTestClient.bindToServer()
            .baseUrl("http://localhost:" + port)
            .responseTimeout(Duration.ofSeconds(20))
            .defaultHeader("X-Catnib-Desktop-Auth", DESKTOP_SECRET)
            .build();
  }

  @Test
  void exportedDocumentContainsTranslationsAndKeepsFormatting() throws IOException {
    ImportedDocument document =
        importDocument(
            SampleDocx.run("고양이가 창가에 앉아 있다."),
            SampleDocx.run("이 문장에는 ") + SampleDocx.boldRun("굵은 글씨") + SampleDocx.run("가 있다."));
    List<JsonNode> rows = rows(document);
    assertThat(rows).hasSize(2);

    // Reuse the inline tags of the source row around the translated text.
    String taggedSource = rows.get(1).path("sourceText").asText();
    int opening = taggedSource.indexOf('<');
    int closing = taggedSource.lastIndexOf("</");
    String openingTag = taggedSource.substring(opening, taggedSource.indexOf('>') + 1);
    String closingTag = taggedSource.substring(closing, taggedSource.lastIndexOf('>') + 1);
    confirm(document, rows.get(0), "A cat sits by the window.");
    confirm(document, rows.get(1), "This has " + openingTag + "bold text" + closingTag + " in it.");

    String xml = SampleDocx.documentXml(handOffAndExport(document));

    assertThat(textOf(xml))
        .isEqualTo(List.of("A cat sits by the window.", "This has bold text in it."));
    assertThat(xml).containsPattern("<w:rPr><w:b\\s*/></w:rPr><w:t[^>]*>bold text</w:t>");
    assertThat(xml).doesNotContain("고양이", "굵은");
  }

  @Test
  void splitSegmentWithMetadataCanBeTranslatedAndExported() throws IOException {
    ImportedDocument document =
        importDocument(
            SampleDocx.run("The cat sat down. It rained."), SampleDocx.run("Second paragraph."));
    JsonNode segment = send(HttpMethod.GET, document.segments(), null).path("items").get(0);
    String segmentPath = document.segments() + "/" + segment.path("segmentId").asText();
    send(HttpMethod.PUT, segmentPath + "/annotation", Map.of("speaker", "Narrator"));

    JsonNode split =
        send(HttpMethod.POST, segmentPath + "/split", Map.of("afterSourceTokenId", "tok:12:17"));

    String splitSegments =
        document.path() + "/segmentations/" + split.path("segmentationId").asText() + "/segments";
    for (String side : List.of("leftSegmentId", "rightSegmentId")) {
      JsonNode annotation =
          send(
              HttpMethod.GET,
              splitSegments + "/" + split.path(side).asText() + "/annotation",
              null);
      assertThat(annotation.path("speaker").asText()).isEqualTo("Narrator");
    }

    List<JsonNode> rows = rows(document);
    assertThat(rows)
        .extracting(row -> row.path("sourceText").asText())
        .containsExactly("The cat sat down.", "It rained.", "Second paragraph.");
    confirm(document, rows.get(0), "고양이가 앉았다.");
    confirm(document, rows.get(1), "비가 왔다.");
    confirm(document, rows.get(2), "두 번째 문단.");

    assertThat(textOf(SampleDocx.documentXml(handOffAndExport(document))))
        .isEqualTo(List.of("고양이가 앉았다. 비가 왔다.", "두 번째 문단."));
  }

  @Test
  void joiningSplitSegmentsKeepsTheirMetadata() throws IOException {
    ImportedDocument document = importDocument(SampleDocx.run("The cat sat down. It rained."));
    JsonNode segment = send(HttpMethod.GET, document.segments(), null).path("items").get(0);
    String segmentPath = document.segments() + "/" + segment.path("segmentId").asText();
    send(HttpMethod.PUT, segmentPath + "/annotation", Map.of("speaker", "Narrator"));
    JsonNode split =
        send(HttpMethod.POST, segmentPath + "/split", Map.of("afterSourceTokenId", "tok:12:17"));

    JsonNode joined =
        send(
            HttpMethod.POST,
            document.path()
                + "/segmentations/"
                + split.path("segmentationId").asText()
                + "/segments/"
                + split.path("leftSegmentId").asText()
                + "/join-next",
            null);

    String joinedSegments =
        document.path() + "/segmentations/" + joined.path("segmentationId").asText() + "/segments";
    JsonNode items = send(HttpMethod.GET, joinedSegments, null).path("items");
    assertThat(items.valueStream().map(item -> item.path("sourceText").asText()))
        .containsExactly("The cat sat down. It rained.");
    JsonNode annotation =
        send(
            HttpMethod.GET,
            joinedSegments + "/" + items.get(0).path("segmentId").asText() + "/annotation",
            null);
    assertThat(annotation.path("speaker").asText()).isEqualTo("Narrator");
  }

  @Test
  void literalAngleBracketsSurviveImportAndExport() throws IOException {
    ImportedDocument document = importDocument(SampleDocx.run("Stop when a < b and c > d."));
    JsonNode row = rows(document).getFirst();
    assertThat(row.path("sourceText").asText()).isEqualTo("Stop when a < b and c > d.");

    confirm(document, row, "a < b 그리고 c > d이면 멈춘다.");

    assertThat(textOf(SampleDocx.documentXml(handOffAndExport(document))))
        .isEqualTo(List.of("a &lt; b 그리고 c &gt; d이면 멈춘다."));
  }

  @Test
  void corruptUploadIsRejectedAsBadRequest() {
    String projectId = createProject();
    upload(
        projectId,
        "incoming/broken.docx",
        "not a zip file".getBytes(java.nio.charset.StandardCharsets.UTF_8));

    webClient
        .post()
        .uri("/api/projects/" + projectId + "/document-imports")
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue(importCommand("incoming/broken.docx"))
        .exchange()
        .expectStatus()
        .isBadRequest()
        .expectBody()
        .jsonPath("$.message")
        .isEqualTo("Invalid or unreadable DOCX upload");
  }

  @Test
  void projectsCanBeListedFromAnyOffset() {
    for (int index = 0; index < 7; index += 1) {
      send(HttpMethod.POST, "/api/projects", Map.of("name", "Paging " + index));
    }

    for (int offset = 0; offset < 7; offset += 1) {
      JsonNode page =
          send(
              HttpMethod.GET,
              "/api/projects?search=Paging&sort=NAME&dir=ASC&limit=3&offset=" + offset,
              null);
      List<String> expected = new ArrayList<>();
      for (int index = offset; index < Math.min(offset + 3, 7); index += 1) {
        expected.add("Paging " + index);
      }
      assertThat(page.path("items").valueStream().map(item -> item.path("name").asText()))
          .as("offset %d", offset)
          .containsExactlyElementsOf(expected);
      assertThat(page.path("total").asInt()).isEqualTo(7);
    }
  }

  @Test
  void translationMemoryEntriesCanBeEditedAndStaySearchable() {
    String tmId =
        send(
                HttpMethod.POST,
                "/api/translation-memories",
                Map.of("name", "TM", "sourceLang", "en-US", "targetLangs", List.of("ko-KR")))
            .path("id")
            .asText();
    String units = "/api/translation-memories/" + tmId + "/translation-units";
    String unitId =
        send(
                HttpMethod.POST,
                units + "/single",
                Map.of(
                    "stringId", "greeting",
                    "sourceLang", "en-US",
                    "sourceSeg", "Hello world",
                    "variants", List.of(Map.of("targetLang", "ko-KR", "targetSeg", "안녕"))))
            .path("id")
            .asText();

    send(HttpMethod.PATCH, units + "/" + unitId, Map.of("sourceSeg", "Goodbye moon"));

    assertThat(send(HttpMethod.GET, units + "?search=Goodbye", null).path("total").asInt())
        .isEqualTo(1);
    assertThat(send(HttpMethod.GET, units + "?search=Hello", null).path("total").asInt()).isZero();
  }

  @Test
  void draftWithAnUnclosedTagIsKeptButCannotBeConfirmed() throws IOException {
    ImportedDocument document =
        importDocument(SampleDocx.run("이 ") + SampleDocx.boldRun("굵은 글씨") + SampleDocx.run(" 문장"));
    JsonNode row = rows(document).getFirst();
    String source = row.path("sourceText").asText();
    String unfinished = source.substring(source.indexOf('<'), source.indexOf('>') + 1) + "Bold te";
    String translation = document.step() + "/translations/" + row.path("sourceSegmentId").asText();

    send(HttpMethod.PATCH, translation, Map.of("targetText", unfinished));

    assertThat(rows(document).getFirst().path("targetText").asText()).isEqualTo(unfinished);
    webClient
        .put()
        .uri(URI.create("http://localhost:" + port + translation))
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue(Map.of("targetText", unfinished))
        .exchange()
        .expectStatus()
        .isBadRequest();
  }

  @Test
  void savingTranslationsDoesNotStoreExtraCopiesOfTheDocument() throws IOException {
    ImportedDocument document =
        importDocument(SampleDocx.run("하나"), SampleDocx.run("둘"), SampleDocx.run("셋"));
    List<JsonNode> rows = rows(document);
    int imported = storedSegments();

    for (JsonNode row : rows) {
      confirm(document, row, "First version");
      confirm(document, row, "Second version");
    }

    assertThat(storedSegments()).isEqualTo(imported);
  }

  @Test
  void pivotStepsFollowRepeatedUpstreamEditsWithoutStoringEveryVersion() throws IOException {
    ImportedDocument document = importDocument(SampleDocx.run("하나 둘"), SampleDocx.run("셋"));
    List<JsonNode> rows = rows(document);
    confirm(document, rows.get(0), "One two.");
    confirm(document, rows.get(1), "Three.");
    ImportedDocument following = createPivot(document, "fr-FR");
    ImportedDocument resegmented = createPivot(document, "ja-JP");
    assertThat(sourceTexts(following)).containsExactly("One two.", "Three.");

    JsonNode pivot = send(HttpMethod.GET, resegmented.step(), null);
    send(
        HttpMethod.POST,
        resegmented.step()
            + "/segmentations/"
            + pivot.path("step").path("sourceSegmentationId").asText()
            + "/segments/"
            + pivot.path("rows").get(0).path("sourceSegmentId").asText()
            + "/split",
        Map.of("afterSourceTokenId", "tok:0:3"));
    assertThat(sourceTexts(resegmented)).containsExactly("One", "two.", "Three.");
    confirm(resegmented, rows(resegmented).get(2), "三。");

    confirm(document, rows.get(1), "Three!");
    confirm(document, rows.get(0), "One two!");
    int afterFirstEdits = storedSegments();
    for (int edit = 0; edit < 5; edit++) {
      confirm(document, rows.get(0), "One two " + edit);
    }

    assertThat(storedSegments()).isEqualTo(afterFirstEdits);
    assertThat(sourceTexts(following)).containsExactly("One two 4", "Three!");
    assertThat(String.join(" ", sourceTexts(resegmented))).isEqualTo("One two 4 Three!");
    assertThat(rows(resegmented).getLast().path("targetText").asText()).isEqualTo("三。");
  }

  private ImportedDocument createPivot(ImportedDocument document, String targetLang) {
    String sourceBranchId =
        send(HttpMethod.GET, document.step(), null).path("step").path("targetBranchId").asText();
    String steps = document.path() + "/translation-steps";
    String stepId =
        send(
                HttpMethod.POST,
                steps,
                Map.of("sourceBranchId", sourceBranchId, "targetLang", targetLang))
            .path("stepId")
            .asText();
    return new ImportedDocument(document.path(), document.segments(), steps + "/" + stepId);
  }

  private List<String> sourceTexts(ImportedDocument document) {
    return rows(document).stream().map(row -> row.path("sourceText").asText()).toList();
  }

  private int storedSegments() {
    return Objects.requireNonNull(
        new JdbcTemplate(editorDataSource)
            .queryForObject("SELECT COUNT(*) FROM segments", Integer.class));
  }

  private ImportedDocument importDocument(String... paragraphs) throws IOException {
    String projectId = createProject();
    upload(projectId, "incoming/sample.docx", SampleDocx.withParagraphs(paragraphs));
    JsonNode summary =
        send(
            HttpMethod.POST,
            "/api/projects/" + projectId + "/document-imports",
            importCommand("incoming/sample.docx"));
    String path =
        "/api/projects/" + projectId + "/documents/" + summary.path("documentId").asText();
    return new ImportedDocument(
        path,
        path + "/segmentations/" + summary.path("activeSegmentationId").asText() + "/segments",
        path + "/translation-steps/" + summary.path("initialTranslationStepId").asText());
  }

  private String createProject() {
    return send(HttpMethod.POST, "/api/projects", Map.of("name", "Workflow")).path("id").asText();
  }

  private static Map<String, Object> importCommand(String blobPath) {
    return Map.of(
        "blobPath", blobPath,
        "documentName", "sample.docx",
        "sourceLang", "ko-KR",
        "targetLang", "en-US");
  }

  private void upload(String projectId, String blobPath, byte[] content) {
    JsonNode descriptor =
        send(
                HttpMethod.POST,
                "/api/projects/" + projectId + "/document-imports/upload",
                Map.of(
                    "blobPath", blobPath,
                    "contentType", DOCX_CONTENT_TYPE,
                    "contentLength", content.length))
            .path("descriptor");
    webClient
        .put()
        .uri(URI.create(descriptor.path("url").asText()))
        .headers(
            headers ->
                descriptor
                    .path("headers")
                    .properties()
                    .forEach(header -> headers.add(header.getKey(), header.getValue().asText())))
        .bodyValue(content)
        .exchange()
        .expectStatus()
        .isCreated();
  }

  private List<JsonNode> rows(ImportedDocument document) {
    return send(HttpMethod.GET, document.step(), null).path("rows").valueStream().toList();
  }

  private void confirm(ImportedDocument document, JsonNode row, String targetText) {
    send(
        HttpMethod.PUT,
        document.step() + "/translations/" + row.path("sourceSegmentId").asText(),
        Map.of("targetText", targetText));
  }

  private byte[] handOffAndExport(ImportedDocument document) {
    send(HttpMethod.POST, document.step() + "/handoff", null);
    String artifactId =
        send(HttpMethod.POST, document.step() + "/exports", Map.of("fileName", "translated.docx"))
            .path("exportArtifactId")
            .asText();
    JsonNode descriptor =
        send(HttpMethod.POST, document.step() + "/exports/" + artifactId + "/download", null)
            .path("descriptor");
    return Objects.requireNonNull(
        webClient
            .get()
            .uri(URI.create(descriptor.path("url").asText()))
            .exchange()
            .expectStatus()
            .isOk()
            .expectBody(byte[].class)
            .returnResult()
            .getResponseBody());
  }

  /** Text of each paragraph, still XML-escaped. */
  private static List<String> textOf(String documentXml) {
    List<String> paragraphs = new ArrayList<>();
    for (String paragraph : documentXml.split("</w:p>", -1)) {
      if (paragraph.contains("<w:t")) {
        paragraphs.add(
            paragraph.replaceAll("(?s)^.*?<w:p[ >]", "<w:p>").replaceAll("<[^>]+>", "").strip());
      }
    }
    return paragraphs;
  }

  private JsonNode send(
      HttpMethod method, String path, @org.jspecify.annotations.Nullable Object body) {
    WebTestClient.RequestBodySpec request =
        webClient.method(method).uri(URI.create("http://localhost:" + port + path));
    if (body != null) {
      request.contentType(MediaType.APPLICATION_JSON).bodyValue(body);
    }
    return Objects.requireNonNull(
        request
            .exchange()
            .expectStatus()
            .is2xxSuccessful()
            .expectBody(JsonNode.class)
            .returnResult()
            .getResponseBody());
  }

  private record ImportedDocument(String path, String segments, String step) {}
}

package com.catnib.poc.documentio.okapi;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;

class TargetInlineReinsertionCodecTest {

  @Test
  void acceptsSourceLegalCrossingFormatClosuresDuringExportSafetyValidation() {
    String sourceText =
        "하지만 <fmt:size=10.5pt>예산은 <fmt:fonts=\"Malgun Gothic\">아직 <fmt:bold><fmt:underline=single>확정되지"
            + "</fmt:size=10.5pt> 않았다</fmt:underline=single></fmt:bold></fmt:fonts=\"Malgun Gothic\">."
            + "<ph:linebreak;_id=1;_class=explicit-event/>";
    String targetText =
        "The <fmt:size=10.5pt>budget <fmt:fonts=\"Malgun Gothic\">sti<fmt:bold><fmt:underline=single>ll"
            + "</fmt:size=10.5pt> isn’t</fmt:underline=single></fmt:bold> approved"
            + "</fmt:fonts=\"Malgun Gothic\">.<ph:linebreak;_id=1;_class=explicit-event/>";

    List<SourceInlineTagBinding> bindings =
        List.of(
            new SourceInlineTagBinding(
                "<fmt:size=10.5pt>",
                SourceInlineTagBinding.Kind.FMT,
                SourceInlineTagBinding.Shape.OPENING,
                "size",
                "10.5pt",
                1),
            new SourceInlineTagBinding(
                "<fmt:fonts=\"Malgun Gothic\">",
                SourceInlineTagBinding.Kind.FMT,
                SourceInlineTagBinding.Shape.OPENING,
                "fonts",
                "Malgun Gothic",
                2),
            new SourceInlineTagBinding(
                "<fmt:bold>",
                SourceInlineTagBinding.Kind.FMT,
                SourceInlineTagBinding.Shape.OPENING,
                "bold",
                null,
                3),
            new SourceInlineTagBinding(
                "<fmt:underline=single>",
                SourceInlineTagBinding.Kind.FMT,
                SourceInlineTagBinding.Shape.OPENING,
                "underline",
                "single",
                4),
            new SourceInlineTagBinding(
                "<ph:linebreak;_id=1;_class=explicit-event/>",
                SourceInlineTagBinding.Kind.PH,
                SourceInlineTagBinding.Shape.SELF_CLOSING,
                null,
                null,
                5));

    assertThatCode(
            () ->
                TargetInlineReinsertionCodec.assertReinsertionSafeTargetText(
                    targetText, sourceText, bindings, true))
        .doesNotThrowAnyException();
  }

  @Test
  void rejectsTrueFormatMismatchDuringExportSafetyValidation() {
    String sourceText = "<fmt:size=10.5pt>예산</fmt:size=10.5pt><fmt:bold>강조</fmt:bold>";
    String targetText = "<fmt:size=10.5pt>Budget</fmt:bold>";

    List<SourceInlineTagBinding> bindings =
        List.of(
            new SourceInlineTagBinding(
                "<fmt:size=10.5pt>",
                SourceInlineTagBinding.Kind.FMT,
                SourceInlineTagBinding.Shape.OPENING,
                "size",
                "10.5pt",
                1),
            new SourceInlineTagBinding(
                "<fmt:bold>",
                SourceInlineTagBinding.Kind.FMT,
                SourceInlineTagBinding.Shape.OPENING,
                "bold",
                null,
                2));

    assertThatThrownBy(
            () ->
                TargetInlineReinsertionCodec.assertReinsertionSafeTargetText(
                    targetText, sourceText, bindings, true))
        .isInstanceOf(ReinsertionIntegrityException.class)
        .hasMessageContaining("Closing target format tag has no matching opening tag");
  }
}

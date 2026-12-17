package it.evadid.homepage.webElements.editor.code.EvaEditor

import com.raquo.airstream.ownership.ManualOwner
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.{English, German, HumanLanguage}
import it.evadid.core.datastructures.language.{AppLanguage, LanguageMap}
import it.evadid.homepage.webElements.basic.HtmlTabbedElement.Availability
import it.evadid.homepage.webElements.editor.code.EvaEditor.{EvaConversionFailure, EvaConversionTexts, EvaEditorLabels}
import it.evadid.homepage.webElements.editor.code.EvaEditor.program.ProgramAnalyzer.Status
import it.evadid.vm.code.errors.{ProgrammingConversionError, ProgrammingConversionKind}
import it.evadid.vm.conversion.{ConversionChange, ProgrammingStateConverter, TargetConversion}
import it.evadid.vm.conversion.layer.{
  PipelineDiagnosticKind, PipelineLayer, PipelineMessage, PipelineStepId, StructureDefinition, StructurePath,
  StructureType
}
import it.evadid.vm.conversion.layer.{PipelineLocation, SourceSpan}
import munit.FunSuite
import it.evadid.homepage.webElements.editor.code.EvaEditor
import it.evadid.workbook.interactions.programming.state.ProgrammingStateTextBased

class EvaConversionTextsSpec extends FunSuite {
  private val german = EvaConversionTexts("Nicht lesbar", "Nicht übertragbar", "Zeile {line}", "Mit Änderungen:", "Wird geprüft …",
    "Der Wechsel ändert:", "Beim Ausführen wird umgewandelt:")

  private val whileElse = PipelineMessage("Not supported: while-else", "Nicht unterstützt: while-else", "Non pris en charge : while-else")

  test("a failure reads as the localized cause, its line and the converter's message in the page language") {
    assertEquals(german.describe(EvaConversionFailure(ProgrammingConversionError(ProgrammingConversionKind.Unparsable, Some(3)),
      LanguageMap.universalMap[HumanLanguage]("expected ':'")), German), "Nicht lesbar (Zeile 3): expected ':'")
    assertEquals(german.describe(EvaConversionFailure(ProgrammingConversionError(ProgrammingConversionKind.UnsupportedConstruct, Some(2)), whileElse),
      German), "Nicht übertragbar (Zeile 2): Nicht unterstützt: while-else")
    assertEquals(german.describe(EvaConversionFailure(ProgrammingConversionError(ProgrammingConversionKind.UnsupportedConstruct),
      LanguageMap.universalMap[HumanLanguage]("")), German), "Nicht übertragbar")
  }

  test("a language tab is disabled while its conversion is analysed and when it is blocked, warned with its changes") {
    def change(message: String, path: Option[StructurePath]) = ConversionChange(PipelineLayer.Normalized, PipelineStepId("spec"),
      PipelineDiagnosticKind.Message, LanguageMap.mapBasedLanguageMap[HumanLanguage](Map(English -> message, German -> s"$message (de)")), path)

    val draw = StructurePath(Vector(StructureDefinition(StructureType.Class, "Main"), StructureDefinition(StructureType.Function, "draw", Some(Vector("int")))))
    assertEquals(german.availability(Status.Pending, German), Availability.Pending("Wird geprüft …"))
    assertEquals(german.availability(Status.Ready(TargetConversion.Lossless), German), Availability.Available)
    assertEquals(german.availability(Status.Failed("no worker"), German), Availability.Available, "a switch then reports its own failure")
    assertEquals(german.availability(Status.Ready(TargetConversion.Blocked(ProgrammingConversionError(ProgrammingConversionKind.UnsupportedConstruct,
      Some(2)), whileElse)), German), Availability.Disabled("Nicht übertragbar (Zeile 2): Nicht unterstützt: while-else"))
    assertEquals(german.availability(Status.Ready(TargetConversion.WithChanges(Vector(change("A loop counts", Some(draw)),
      change("A loop counts", Some(draw)), change("Main moves", Some(StructurePath.moduleCode)), change("Lost", None)))), German),
      Availability.Warned("Der Wechsel ändert:\n• Main.draw(int): A loop counts (de)\n• Main moves (de)\n• Lost (de)"))
    assertEquals(german.running(Seq(change("x += 2 becomes x = x + 2", Some(draw))), German),
      Some("Beim Ausführen wird umgewandelt:\n• Main.draw(int): x += 2 becomes x = x + 2 (de)"))
    assertEquals(german.running(Nil, German), None, "Run warns only where running changes code")
    val located = change("An increment i++ becomes i = i + 1", Some(draw))
      .copy(location = Some(PipelineLocation(None, SourceSpan(40, 44, 4, 4))))
    assertEquals(german.running(Seq(located), German, found => Option.when(found == located)("n++")),
      Some("Beim Ausführen wird umgewandelt:\n• Main.draw(int), Zeile 4: n++ – An increment i++ becomes i = i + 1 (de)"),
      "a located change names its line and quotes the code it changes")
  }

  test("a run's changes quote the code of the analysed answer they change") {
    val source = "public class Main {\n  public static void main(String[] args) {\n    int n = 0;\n    n++;\n    int i = 0;\n" +
      "    while (i < 3) {\n      i = i + 1;\n    }\n  }\n}"
    val state = ProgrammingStateTextBased.fromRaw(source,
      AppLanguage.Java)
    val analysed = EvaEditor.EvaConversionController.Analysed(state,
      ProgrammingStateConverter.conversionAnalysis(state, Seq(AppLanguage.Python)))
    assertEquals(analysed.running.map(analysed.code), Vector(Some("n++;"), Some("while (i < 3) {")))
    assertEquals(german.running(analysed.running, German, analysed.code).map(_.linesIterator.drop(1).map(_.takeWhile(_ != '–')).toSeq),
      Some(Seq("• Main.main(String[]), Zeile 4: n++; ", "• Main.main(String[]), Zeile 6: while (i < 3) { ")))
  }

  test("editors mark a failed conversion's position with its explanation in the page language") {
    val owner = ManualOwner()
    val failure = Var(Option.empty[EvaConversionFailure])
    val labels = EvaEditorLabels.fromContent(id => Val(id.entryKey match {
      case "evaeditor-conversionunsupported" => "Nicht übertragbar"
      case "evaeditor-conversionline" => "Zeile {line}"
      case other => other
    }))
    val diagnostics = EvaTestContext(labels, failure.signal, Val(German)).conversionDiagnostics.observe(using owner)
    assertEquals(diagnostics.now(), Nil)
    failure.set(Some(EvaConversionFailure(ProgrammingConversionError(ProgrammingConversionKind.UnsupportedConstruct, Some(2), Some(5)), whileElse)))
    assertEquals(diagnostics.now().map(d => (d.line, d.fromCh, d.toCh, d.severity, d.message)),
      Seq((2, Some(4), Some(5), "error", "Nicht übertragbar (Zeile 2): Nicht unterstützt: while-else")))
    owner.killSubscriptions()
  }
}

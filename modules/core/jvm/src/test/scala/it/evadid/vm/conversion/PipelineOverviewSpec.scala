package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.English
import it.evadid.core.datastructures.language.MapTexts
import it.evadid.vm.conversion.arduinocode.{ArduinoFrontend, ArduinoWriter}
import it.evadid.vm.conversion.javacode.{JavaFrontend, JavaWriter}
import it.evadid.vm.conversion.layer.{PipelineStepInfo, SyncPipeline}
import it.evadid.vm.conversion.project.{ArchiveLayout, ProgrammingProjectFormat}
import it.evadid.vm.conversion.pythoncode.{PythonFrontend, PythonWriter}
import it.evadid.vm.conversion.scalacode.{ScalaFrontend, ScalaWriter}
import it.evadid.vm.conversion.snapcode.{SnapFrontend, SnapWriter}
import it.evadid.vm.conversion.writing.ProjectLayout

import java.nio.file.{Files, Path}
import java.time.Instant

/** The pipeline overview (`docs/architecture/programming-pipeline-overview.html`) lists exactly the steps the pipelines report, each
  * at its layer, and exactly the reading and writing patterns with their relevance; each step is defined by one of its pipelines,
  * and each pipeline named after its code (`code`) holds, with the pipelines it includes, exactly that code's steps.
  */
class PipelineOverviewSpec extends munit.FunSuite {
  private val page = Files.readString(Path.of(sys.props("user.dir"), "docs", "architecture", "programming-pipeline-overview.html"))

  private def block(id: String): Vector[ujson.Value] =
    s"""(?s)<script type="application/json" id="$id">(.*?)</script>""".r
      .findFirstMatchIn(page).fold(fail(s"The overview has no $id block."))(found => ujson.read(found.group(1)).arr.toVector)

  private val listed = block("pipeline-steps")
  private val routes = block("pipeline-routes")
  private val routeById = routes.map(route => route("id").str -> route).toMap

  /** A route's sequence: the steps it defines (`Left`) and the pipelines it includes (`Right`), through alternatives. */
  private def items(sequence: ujson.Value): Vector[Either[String, String]] = sequence.arr.toVector.flatMap {
    case ujson.Str(step) => Vector(Left(step))
    case item if item.obj.contains("ref") => Vector(Right(item("ref").str))
    case item => item("rows").arr.toVector.flatMap(row => items(row("seq")))
  }

  private def defined(route: ujson.Value) = items(route("seq")).collect { case Left(step) => step }

  private def included(route: ujson.Value) = items(route("seq")).collect { case Right(id) => id }

  private def expanded(id: String): Set[String] = defined(routeById(id)).toSet ++ included(routeById(id)).flatMap(expanded)

  /** The pipelines routes are named after, with the steps they report; a [[Pipelines.TextReading]] member with both
    * readings' steps.
    */
  private def fragments: Vector[PipelineStepInfo] = LanguageProfile.all.flatMap(profile => WritingSteps.fragment(profile.language, English).toVector.flatMap(_.steps))

  private val pipelines: Map[String, Vector[PipelineStepInfo]] = {
    def ofReadings(member: Pipelines.TextReading[?, ?] => SyncPipeline[?, ?]) = Pipelines.textReadings.flatMap(reading => member(reading).steps)

    Map(
      "JavaFrontend.parse" -> JavaFrontend.parse.steps, "JavaFrontend.normalize" -> JavaFrontend.normalize.steps,
      "JavaFrontend.local" -> JavaFrontend.local.steps, "JavaFrontend.inProgram" -> JavaFrontend.inProgram.steps, "JavaFrontend.resolving" -> JavaFrontend.resolving.steps,
      "PythonFrontend.parse" -> PythonFrontend.parse.steps, "PythonFrontend.normalize" -> PythonFrontend.normalize.steps,
      "PythonFrontend.local" -> PythonFrontend.local.steps, "PythonFrontend.inProgram" -> PythonFrontend.inProgram.steps, "PythonFrontend.resolving" -> PythonFrontend.resolving.steps,
      "ScalaFrontend.parse" -> ScalaFrontend.parse.steps, "ScalaFrontend.normalize" -> ScalaFrontend.normalize.steps,
      "ScalaFrontend.local" -> ScalaFrontend.local.steps, "ScalaFrontend.resolving" -> ScalaFrontend.resolving.steps,
      "ArduinoFrontend.parse" -> ArduinoFrontend.parse.steps, "ArduinoFrontend.normalize" -> ArduinoFrontend.normalize.steps,
      "ArduinoFrontend.local" -> ArduinoFrontend.local.steps, "ArduinoFrontend.resolving" -> ArduinoFrontend.resolving.steps,
      "SnapFrontend.parse" -> SnapFrontend.parse.steps, "SnapFrontend.readXml" -> SnapFrontend.readXml(Set.empty).steps,
      "SnapFrontend.fromModules" -> SnapFrontend.fromModules.steps, "SnapFrontend.normalize" -> SnapFrontend.normalize.steps,
      "SnapFrontend.adjust" -> SnapFrontend.adjust.steps, "SnapFrontend.lower" -> SnapFrontend.lower.steps,
      "Pipelines.neutralReading" -> Pipelines.neutralReading.steps,
      "JavaWriter" -> JavaWriter.written(English).steps, "PythonWriter" -> PythonWriter.written(English).steps, "SnapWriter" -> SnapWriter.written(English).steps,
      "ScalaWriter" -> ScalaWriter.written(English).steps, "ArduinoWriter" -> ArduinoWriter.written(English).steps,
      "SnapWriter.document" -> SnapWriter.document(English).steps,
      "WritingSteps.fragment" -> fragments,
      "WritingSteps.pythonForExecution" -> WritingSteps.pythonForExecution.steps,
      "Pipelines.parse" -> Pipelines.parse.steps, "Pipelines.textToNeutral" -> Pipelines.textToNeutral.steps, "Pipelines.rawComparable" -> Pipelines.rawComparable.steps,
      "Pipelines.definitionPaths" -> Pipelines.definitionPaths.steps,
      "TextReading.declarations" -> ofReadings(_.declarations), "TextReading.sourceView" -> ofReadings(_.sourceView),
      "TextReading.formatting" -> ofReadings(_.formatting), "TextReading.scope" -> ofReadings(_.scope),
      "Pipelines.completions" -> Pipelines.completions.steps,
      "TextReading.umlDiagram" -> ofReadings(_.umlDiagram), "TextReading.normalize" -> ofReadings(_.normalize),
      "TextReading.local" -> ofReadings(_.local), "TextReading.toNeutral" -> ofReadings(_.toNeutral),
      "Pipelines.rawToBe" -> Pipelines.rawToBe.steps, "Pipelines.snapFromParsed" -> Pipelines.snapFromParsed.steps,
      "Pipelines.snapToBe" -> Pipelines.snapToBe.steps, "Pipelines.snapDocumentToBe" -> Pipelines.snapDocumentToBe.steps,
      "StateConversion.reading" -> StateConversion.reading.steps, "StateConversion.converting" -> StateConversion.converting.steps,
      "StateConversion.rewritten" -> AppLanguage.programmingLanguages.toVector.flatMap(StateConversion.rewritten(_).steps),
      "WritingSteps.module" -> Pipelines.textLanguages.flatMap(WritingSteps.module(_).steps),
      "MainEntry.starting" -> MainEntry.starting.steps,
      "ProjectLayout.packing" -> ProjectLayout.packing(ProgrammingProjectFormat.Archive(ArchiveLayout.default), Instant.EPOCH).steps,
      "ConvertibleReading.converting" -> ConvertibleReading.converting.steps,
      "ModuleConversion.converting" -> ModuleConversion.converting.steps,
      "ModuleConversion.merging" -> ModuleConversion.merging.steps)
  }

  private val reported = (Vector(
    StateConversion.converting.steps, ModuleConversion.converting.steps, ModuleConversion.merging.steps, Pipelines.parse.steps, Pipelines.rawComparable.steps, Pipelines.definitionPaths.steps,
    MainEntry.starting.steps, Pipelines.completions.steps, SourceSteps.snapStructure.steps, SourceSteps.snapDocument.steps) ++
    Pipelines.textReadings.flatMap(reading => Vector(reading.sourceView.steps, reading.umlDiagram.steps, reading.formatting.steps)) ++ Vector(
    fragments,
    WritingSteps.pythonForExecution.steps, snapcode.SnapWriter.written(English).steps,
    ProjectLayout.writing(ProgrammingProjectFormat.Archive(ArchiveLayout.default), English).steps,
    ProjectLayout.writing(ProgrammingProjectFormat.BlueJ("Program"), English).steps,
    ProjectLayout.packing(ProgrammingProjectFormat.Archive(ArchiveLayout.default), Instant.EPOCH).steps
  )).flatten.distinctBy(_.id)

  /** The step a member of [[ProgrammingStateConverter]] defines for itself (readState's language check). */
  private val ofConverterMembers = Set("state-language")

  test("the overview lists every step the pipelines report, and no other") {
    val ids = listed.map(_("id").str).toSet
    val known = reported.map(_.id.value).toSet ++ ofConverterMembers
    assertEquals(known -- ids, Set.empty[String], "steps missing from the overview")
    assertEquals(ids -- known, Set.empty[String], "steps the code does not have")
  }

  test("each step is listed at its layer") {
    val layers = listed.map(step => step("id").str -> step("layer").str).toMap
    reported.foreach(step => assertEquals(layers.get(step.id.value), Some(upickle.default.writeJs(step.layer).str), step.id.value))
  }

  test("the overview lists the reading and writing patterns with their relevance") {
    val shown = listed.flatMap { step =>
      step.obj.get("rel").map(relevant => step("id").str -> relevant.bool).toVector ++
        step.obj.get("pats").toVector.flatMap(_.arr.map(pattern => pattern(0).str -> pattern(1).bool))
    }.toSet
    val patterns = Seq(AppLanguage.Java, AppLanguage.Python, AppLanguage.Scala, AppLanguage.ArduinoC, AppLanguage.SnapLanguage)
      .flatMap(language => Pipelines.readingPatterns(language) ++ ProgrammingStateConverter.writingPatterns(language)).flatMap(_.patterns).map(pattern => pattern.id.value -> pattern.relevant).toSet
    assertEquals(shown, patterns)
  }

  test("every step and every pattern the pipelines report has an English text") {
    val patterns = Seq(AppLanguage.Java, AppLanguage.Python, AppLanguage.Scala, AppLanguage.ArduinoC, AppLanguage.SnapLanguage)
      .flatMap(language => Pipelines.readingPatterns(language) ++ ProgrammingStateConverter.writingPatterns(language)).flatMap(_.patterns)
    val missing = (reported.map(step => step.id.value -> step.description) ++ patterns.map(pattern => pattern.id.value -> pattern.description))
      .flatMap((id, description) => MapTexts.missing(description).map(entry => s"$id: ${entry.fullId}"))
    assertEquals(missing.distinct, Vector.empty[String])
  }

  test("each step is defined by exactly one pipeline, and each included pipeline is listed") {
    val owners = routes.flatMap(route => defined(route).distinct.map(_ -> route("id").str)).groupMap(_._1)(_._2)
    val ids = listed.map(_("id").str)
    assertEquals(ids.filterNot(id => owners.get(id).exists(_.size == 1)).map(id => id -> owners.getOrElse(id, Vector.empty)),
      Vector.empty, "steps not defined by exactly one pipeline")
    assertEquals(owners.keySet -- ids, Set.empty[String], "pipelines define steps the catalogue does not list")
    assertEquals(routes.flatMap(included).filterNot(routeById.contains), Vector.empty, "included pipelines not listed")
  }

  test("each pipeline named after its code holds exactly the steps that code reports") {
    val named = routes.flatMap(route => route.obj.get("code").map(code => code.str -> route("id").str))
    assertEquals(named.map(_._1).toSet, pipelines.keySet, "pipelines named and checked")
    named.foreach((code, id) => assertEquals(expanded(id), pipelines(code).map(_.id.value).toSet, code))
  }
}

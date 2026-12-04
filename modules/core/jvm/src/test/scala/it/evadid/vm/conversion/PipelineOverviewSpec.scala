package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.English
import it.evadid.vm.conversion.project.{ArchiveLayout, ProgrammingProjectFormat}
import it.evadid.vm.conversion.writing.ProjectLayout

import java.nio.file.{Files, Path}

/** The pipeline overview (`docs/programming-pipeline-overview.html`) lists exactly the steps the pipelines report, each
  * at its layer, and exactly the reading patterns with their relevance.
  */
class PipelineOverviewSpec extends munit.FunSuite {
  private val page = Files.readString(Path.of(sys.props("user.dir"), "docs", "programming-pipeline-overview.html"))

  private val listed: Vector[ujson.Value] = """(?s)<script type="application/json" id="pipeline-steps">(.*?)</script>""".r
    .findFirstMatchIn(page).fold(fail("The overview has no step catalogue."))(found => ujson.read(found.group(1)).arr.toVector)

  private val reported = Vector(
    StateConversion.converting.steps, Pipelines.parse.steps, Pipelines.java.comparable.steps, Pipelines.python.comparable.steps,
    MainEntry.step.steps, SourceSteps.snapStructure.steps, SourceSteps.snapDocument.steps, SourceSteps.javaSourceView.steps,
    SourceSteps.pythonSourceView.steps, SourceSteps.javaUmlDiagram.steps, SourceSteps.pythonUmlDiagram.steps,
    SourceSteps.rawModuleDeclarations.steps, WritingSteps.javaFragment(English).steps, WritingSteps.pythonFragment(English).steps,
    WritingSteps.pythonForExecution.steps, WritingSteps.snapWriting(English).steps,
    ProjectLayout.writing(ProgrammingProjectFormat.Archive(ArchiveLayout.default), English).steps,
    ProjectLayout.writing(ProgrammingProjectFormat.BlueJ("Program"), English).steps
  ).flatten.distinctBy(_.id)

  /** Steps that members of [[ProgrammingStateConverter]] define for themselves (readState, withEntry, toBytes). */
  private val ofConverterMembers = Set("state-language", "snap-state", "start-at-main", "write-project-bytes")

  test("the overview lists every step the pipelines report, and no other") {
    val ids = listed.map(_("id").str).toSet
    val known = reported.map(_.id.value).toSet ++ ofConverterMembers
    assertEquals(known -- ids, Set.empty[String], "steps missing from the overview")
    assertEquals(ids -- known, Set.empty[String], "steps the code does not have")
  }

  test("each step is listed at its layer") {
    val layers = listed.map(step => step("id").str -> step("layer").str).toMap
    reported.foreach(step => assertEquals(layers.get(step.id.value), Some(step.layer.id), step.id.value))
  }

  test("the overview lists the reading patterns with their relevance") {
    val shown = listed.flatMap { step =>
      step.obj.get("rel").map(relevant => step("id").str -> relevant.bool).toVector ++
        step.obj.get("pats").toVector.flatMap(_.arr.map(pattern => pattern(0).str -> pattern(1).bool))
    }.toSet
    val patterns = Seq(AppLanguage.Java, AppLanguage.Python, AppLanguage.SnapLanguage)
      .flatMap(Pipelines.readingPatterns).flatMap(_.patterns).map(pattern => pattern.id.value -> pattern.relevant).toSet
    assertEquals(shown, patterns)
  }
}

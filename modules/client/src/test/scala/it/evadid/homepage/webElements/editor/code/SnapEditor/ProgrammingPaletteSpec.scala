package it.evadid.homepage.webElements.editor.code.SnapEditor

import it.evadid.workbook.interactions.programming.{ProgramStructure, ProgrammingEditorConfig}

import it.evadid.vm.code.defining.BeCallableReference
import it.evadid.vm.conversion.dependencies.KnownDependencies
import munit.FunSuite

class ProgrammingPaletteSpec extends FunSuite {
  private def selectors(config: ProgrammingEditorConfig): Seq[String] =
    SnapCodeEditorConfig.forProgramming(config).libraryTabs.flatMap(_.selectableElements.map(_.id))

  test("permitted dependency methods and controls generate the drag-and-drop palette") {
    val config = ProgrammingEditorConfig(
      allowedDependencies = Seq(KnownDependencies.turtle),
      allowedStructures = Set(ProgramStructure.Repeat),
      allowedCommands = Some(Set(BeCallableReference.turtle("forward"), BeCallableReference.turtle("right"))))
    assertEquals(selectors(config), Seq("receiveGo", "doRepeat", "forward", "turn"))
    val tab = SnapCodeEditorConfig.forProgramming(config).libraryTabs.head
    assert(!tab.includeMakeBlockButton)
    assert(!tab.includeVariableControls)
    assert(!tab.useNativeCategory)
  }

  test("function and variable creation follow the same shared permissions") {
    val config = ProgrammingEditorConfig(allowedDependencies = Nil,
      allowedStructures = Set(ProgramStructure.Variables, ProgramStructure.Functions))
    val native = SnapCodeEditorConfig.forProgramming(config)
    assert(native.libraryTabs.head.includeMakeBlockButton)
    assert(native.libraryTabs.head.includeVariableControls)
    assert(!selectors(config).contains("forward"))
    assert(!selectors(config).contains("doRepeat"))
    assert(selectors(config).contains("doSetVar"))
  }

  test("console and web blocks are offered only for enabled dependencies") {
    val config = ProgrammingEditorConfig(allowedDependencies = Seq(KnownDependencies.system, KnownDependencies.fetchText),
      allowedStructures = Set.empty)
    assertEquals(selectors(config).toSet, Set("receiveGo", "bubble", "doThink", "reportURL"))
    assertEquals(selectors(config.copy(allowedDependencies = Nil)), Seq("receiveGo"))
  }

  private val turtleExercise = ProgrammingEditorConfig(allowedDependencies = Seq(KnownDependencies.turtle, KnownDependencies.system),
    allowedStructures = Set(ProgramStructure.Repeat, ProgramStructure.Operators, ProgramStructure.Variables,
      ProgramStructure.Functions, ProgramStructure.Collections))

  test("an ungrouped palette offers its blocks in one list without category tabs".tag(it.evadid.homepage.support.DesignDecision)) {
    val native = SnapCodeEditorConfig.forProgramming(turtleExercise)
    assertEquals(native.groupedBy(_ => fail("an ungrouped palette asks for no category")), native)
    assertEquals(native.libraryTabs.size, 1)
    assert(!native.parts.libraryCategories)
  }

  test("a grouped palette offers the same blocks in the categories Snap stores for them".tag(it.evadid.homepage.support.DesignDecision)) {
    val categories = Map("receiveGo" -> "control", "doRepeat" -> "control", "forward" -> "motion", "bubble" -> "looks",
      "reportNewList" -> "lists", "doSetVar" -> "variables", "down" -> "embroidery")
    val grouped = SnapCodeEditorConfig.forProgramming(turtleExercise.copy(groupedPalette = true)).groupedBy(categories.get)
    assert(grouped.parts.libraryCategories)
    assertEquals(grouped.libraryTabs.flatMap(_.selectableElements.map(_.id)).toSet, selectors(turtleExercise).toSet)
    def categoryOf(selector: String): String =
      grouped.libraryTabs.find(_.selectableElements.exists(_.id == selector)).map(_.id).getOrElse(fail(s"$selector is missing"))
    assertEquals(Seq("forward", "doRepeat", "bubble", "doSetVar", "down").map(categoryOf),
      Seq("motion", "control", "looks", "variables", "embroidery"))
    // Snap's palette shows list blocks, and blocks of no or the `other` category, under Variables.
    assertEquals(Seq("reportNewList", "reportVariadicSum").map(categoryOf), Seq("variables", "variables"))
    val creating = grouped.libraryTabs.filter(tab => tab.includeVariableControls || tab.includeMakeBlockButton)
    assertEquals(creating.map(_.id), Seq("variables"))
  }
}

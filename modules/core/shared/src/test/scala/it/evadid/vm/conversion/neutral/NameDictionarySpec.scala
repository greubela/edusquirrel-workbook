package it.evadid.vm.conversion.neutral

import it.evadid.core.datastructures.language.AppLanguage.{English, German, Java, Python, SnapLanguage}
import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import it.evadid.vm.naming.BeEntityName
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import munit.FunSuite

class NameDictionarySpec extends FunSuite {
  private val square = BeEntityName.fromMapInCodeNotation(Map(English -> "drawSquare", German -> "zeichneQuadrat"))
  private val environment = ProgrammingEnvironment.all.copy(names = Seq(square))
  private val german = ProgrammingState.fromRaw("from turtle import *\n\ndef zeichne_quadrat(seite: int):\n    forward(seite)\n\nzeichne_quadrat(10)\n", Python)

  private def converted(state: ProgrammingState, language: it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage,
      human: it.evadid.core.datastructures.language.AppLanguage.HumanLanguage) =
    state.inEnvironment(environment).convertToLanguage(language, human).finalState.getOrElse(fail("not converted")).toString

  test("a dictionary name prints in the selected human language, in each language's naming style") {
    assert(converted(german, Java, English).contains("static void drawSquare(int seite)"), converted(german, Java, English))
    assert(converted(german, Java, German).contains("static void zeichneQuadrat(int seite)"), converted(german, Java, German))
    assert(converted(german, Python, English).contains("def draw_square(seite: int):"), converted(german, Python, English))
    assert(converted(german, Python, English).contains("draw_square(10)"), converted(german, Python, English))
  }

  test("Snap shows dictionary names in the selected human language and reads them back as the same program") {
    def snap(human: it.evadid.core.datastructures.language.AppLanguage.HumanLanguage) =
      german.inEnvironment(environment).convertToLanguage(SnapLanguage, human).finalState.getOrElse(fail("not converted"))
    val (inGerman, inEnglish) = (snap(German), snap(English))
    def xml(state: ProgrammingState) = state.asInstanceOf[it.evadid.workbook.interactions.programming.state.ProgrammingStateSnapScalaModel].projectXml
    assert(xml(inGerman).contains("zeichne quadrat"), xml(inGerman))
    assert(xml(inEnglish).contains("draw square"), xml(inEnglish))
    def drawn(state: ProgrammingState) = state.inEnvironment(environment).expression.turtleCommandExecutionInfo.completedCommands.flatMap(_.args)
    assertEquals(drawn(inGerman), List(10.0))
    assertEquals(drawn(inEnglish), List(10.0))
  }

  test("any spelling of a dictionary name means it; names without an entry keep their spelling") {
    val mixed = ProgrammingState.fromRaw("from turtle import *\n\ndef zeichne_quadrat(seite: int):\n    forward(seite)\n\ndraw_square(10)\n", Python)
      .inEnvironment(environment)
    assertEquals(mixed.expression.turtleCommandExecutionInfo.completedCommands.flatMap(_.args), List(10.0))
    // Without the dictionary, the call names an undefined function.
    assert(!ProgrammingState.fromRaw("from turtle import *\n\ndef zeichne_quadrat(seite: int):\n    forward(seite)\n\ndraw_square(10)\n", Python)
      .toBeExpression.programExecution.completed)
  }

  test("environments without names are saved as before") {
    val saved = upickle.default.write(ProgrammingEnvironment.all)
    assertEquals(upickle.default.read[ProgrammingEnvironment](saved), ProgrammingEnvironment.all)
    assertEquals(upickle.default.read[ProgrammingEnvironment](upickle.default.write(environment)), environment)
  }
}

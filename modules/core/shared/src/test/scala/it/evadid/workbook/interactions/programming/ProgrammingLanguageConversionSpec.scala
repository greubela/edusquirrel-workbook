package it.evadid.workbook.interactions.programming

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}

import munit.FunSuite
import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.workbook.interactions.programming.state.*

class ProgrammingLanguageConversionSpec extends FunSuite {
  test("language routing chooses the requested representation rather than always Snap") {
    val python = ProgrammingState.fromRaw("forward(12)\nright(90)\n", Python)
    val sources = List[ProgrammingState](python, python.toJavaStructured, python.toSnapScalaModel)
    sources.foreach { source =>
      assertEquals(source.convertToLanguage(Python).finalState.get, source.toPythonStructured)
      assertEquals(source.convertToLanguage(Java).finalState.get, source.toJavaStructured)
      assertEquals(source.convertToLanguage(SnapLanguage).finalState.get, source.toSnapScalaModel.persistent)
      assertEquals(source.convertToLanguage(Python).finalState.get.associatedLanguage, Python)
      assertEquals(source.convertToLanguage(Java).finalState.get.associatedLanguage, Java)
      assertEquals(source.convertToLanguage(SnapLanguage).finalState.get.associatedLanguage, SnapLanguage)
    }
  }
  test("matching languages preserve incomplete source without invoking another parser") {
    val java = ProgrammingState.fromRaw("\r\n class Drawing {\t", Java)
    val python = ProgrammingState.fromRaw("\n def incomplete(\t", Python)
    assert(java.convertToLanguage(Java).finalState.get.toString.contains("class Drawing"))
    assert(python.convertToLanguage(Python).finalState.get.toString.contains("def incomplete("))
  }
  test("raw text becomes an explicit state of its language") {
    assert(ProgrammingState.fromRaw("forward(1);", Java).isInstanceOf[ProgrammingStateJavaStructured])
    assert(ProgrammingState.fromRaw("forward(1)", Python).isInstanceOf[ProgrammingStatePythonStructured])
    assertEquals(ProgrammingState.fromRaw(ProgrammingStateSnapScalaModel.mini.toSnapXml, SnapLanguage), ProgrammingStateSnapScalaModel.mini)
    assertEquals(ProgrammingState.fromRaw(" \n", SnapLanguage), ProgrammingStateSnapScalaModel.empty)
    intercept[it.evadid.vm.code.errors.ProgrammingConversionException](ProgrammingState.fromRaw("unfinished project", SnapLanguage))
    Seq(Lisp, SQL, EvaLanguage).foreach(language => intercept[IllegalArgumentException](ProgrammingState.fromRaw("(forward 1)", language)))
  }
  test("semantic expression tasks open in the block editor and convert to Snap") {
    val source = ProgrammingState.fromRaw("forward(12)", Python).toBeExpression
    assertEquals(source.associatedLanguage, EvaLanguage)
    assert(source.convertToLanguage(SnapLanguage).finalState.get.isInstanceOf[ProgrammingStateSnapScalaModel])
  }
  test("unsupported language conversion is explicit") {
    assert(ProgrammingState.fromRaw("forward(12)", Python).convertToLanguage(SQL).finalState.isEmpty)
  }
}

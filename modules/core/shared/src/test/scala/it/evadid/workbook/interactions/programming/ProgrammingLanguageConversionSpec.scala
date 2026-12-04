package it.evadid.workbook.interactions.programming

import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}

import munit.FunSuite
import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.workbook.interactions.programming.state.*

class ProgrammingLanguageConversionSpec extends FunSuite {
  test("language routing chooses the requested representation rather than always Snap") {
    val python = ProgrammingState.fromRaw("forward(12)\nright(90)\n", Python)
    val sources = List[ProgrammingState](python, python.toJavaState, python.toSnapScalaModel)
    sources.foreach { source =>
      assertEquals(ProgrammingStateConverter.convertToLanguage(source, Python).toOption.get, source.toPythonState)
      assertEquals(ProgrammingStateConverter.convertToLanguage(source, Java).toOption.get, source.toJavaState)
      assertEquals(ProgrammingStateConverter.convertToLanguage(source, SnapLanguage).toOption.get, source.toSnapScalaModel.persistent)
      assertEquals(ProgrammingStateConverter.convertToLanguage(source, Python).toOption.get.associatedLanguage, Python)
      assertEquals(ProgrammingStateConverter.convertToLanguage(source, Java).toOption.get.associatedLanguage, Java)
      assertEquals(ProgrammingStateConverter.convertToLanguage(source, SnapLanguage).toOption.get.associatedLanguage, SnapLanguage)
    }
  }
  test("matching languages preserve incomplete source without invoking another parser") {
    val java = ProgrammingState.fromRaw("\r\n class Drawing {\t", Java)
    val python = ProgrammingState.fromRaw("\n def incomplete(\t", Python)
    assert(ProgrammingStateConverter.convertToLanguage(java, Java).toOption.get.toString.contains("class Drawing"))
    assert(ProgrammingStateConverter.convertToLanguage(python, Python).toOption.get.toString.contains("def incomplete("))
  }
  test("raw text becomes an explicit state of its language") {
    assert(ProgrammingState.fromRaw("forward(1);", Java).isInstanceOf[ProgrammingStateInternalRepresentation])
    assert(ProgrammingState.fromRaw("forward(1)", Python).isInstanceOf[ProgrammingStateInternalRepresentation])
    assertEquals(ProgrammingState.fromRaw(ProgrammingStateSnapScalaModel.mini.toSnapXml, SnapLanguage), ProgrammingStateSnapScalaModel.mini)
    assertEquals(ProgrammingState.fromRaw(" \n", SnapLanguage), ProgrammingStateSnapScalaModel.empty)
    intercept[it.evadid.vm.code.errors.ProgrammingConversionException](ProgrammingState.fromRaw("unfinished project", SnapLanguage))
    Seq(Lisp, SQL, EvaLanguage).foreach(language => intercept[IllegalArgumentException](ProgrammingState.fromRaw("(forward 1)", language)))
  }
  test("semantic expression tasks open in the block editor and convert to Snap") {
    val source = ProgrammingState.fromRaw("forward(12)", Python).toBeExpression
    assertEquals(source.associatedLanguage, EvaLanguage)
    assert(ProgrammingStateConverter.convertToLanguage(source, SnapLanguage).toOption.get.isInstanceOf[ProgrammingStateSnapScalaModel])
  }
  test("unsupported language conversion is explicit") {
    assert(ProgrammingStateConverter.convertToLanguage(ProgrammingState.fromRaw("forward(12)", Python), SQL).toOption.isEmpty)
  }
}

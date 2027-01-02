package it.evadid.workbook.interactions.programming

import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}

import munit.FunSuite
import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.vm.state.*
import it.evadid.vm.code.errors.ProgrammingConversionException

class ProgrammingLanguageConversionSpec extends FunSuite {
  test("language routing chooses the requested representation rather than always Snap") {
    val python = ProgrammingState.fromRaw("from turtle import *\n\nforward(12)\nright(90)\n", Python)
    val sources = List[ProgrammingState](python, python.toJavaState, python.toSnapStructured)
    sources.foreach { source =>
      assertEquals(ProgrammingStateConverter.convertToLanguage(source, Python).toOption.get, source.toPythonState)
      assertEquals(ProgrammingStateConverter.convertToLanguage(source, Java).toOption.get, source.toJavaState)
      assertEquals(ProgrammingStateConverter.convertToLanguage(source, SnapLanguage).toOption.get, source.toSnapStructured.persistent)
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
    assert(ProgrammingState.fromRaw("forward(1);", Java).isInstanceOf[ProgrammingStateTextBased])
    assert(ProgrammingState.fromRaw("from turtle import *\n\nforward(1)", Python).isInstanceOf[ProgrammingStateTextBased])
    assertEquals(ProgrammingState.fromRaw(ProgrammingStateSnapStructured.mini.toSnapXml, SnapLanguage), ProgrammingStateSnapStructured.mini)
    assertEquals(ProgrammingState.fromRaw(" \n", SnapLanguage), ProgrammingStateSnapStructured.empty)
    intercept[ProgrammingConversionException](ProgrammingState.fromRaw("unfinished project", SnapLanguage))
    Seq(Lisp, SQL, EvaLanguage).foreach(language => intercept[IllegalArgumentException](ProgrammingState.fromRaw("(forward 1)", language)))
  }
  test("semantic expression tasks open in the block editor and convert to Snap") {
    val source = ProgrammingState.fromRaw("from turtle import *\n\nforward(12)", Python).toBeExpression
    assertEquals(source.associatedLanguage, EvaLanguage)
    assert(ProgrammingStateConverter.convertToLanguage(source, SnapLanguage).toOption.get.isInstanceOf[ProgrammingStateSnapStructured])
  }
  test("unsupported language conversion is explicit") {
    assert(ProgrammingStateConverter.convertToLanguage(ProgrammingState.fromRaw("from turtle import *\n\nforward(12)", Python), SQL).toOption.isEmpty)
  }
}

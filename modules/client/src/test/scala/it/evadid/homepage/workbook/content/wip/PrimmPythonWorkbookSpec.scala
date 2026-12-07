package it.evadid.homepage.workbook.content.wip

import it.evadid.core.datastructures.language.AppLanguage.Java
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.workbook.interactions.programming.ProgrammingExercise
import munit.FunSuite

import scala.scalajs.js

class PrimmPythonWorkbookSpec extends FunSuite {
  private lazy val workbook = CreatePrimmPythonWorkbook(null).createWorkbook

  private def usedKeys(value: Any): List[String] = value match {
    case id: LanguageMapContentId => if id.languageMapId == CreatePrimmPythonWorkbook.group.toLowerCase then List(id.entryKey) else Nil
    case values: IterableOnce[?] => values.iterator.toList.flatMap(usedKeys)
    case product: Product => product.productIterator.toList.flatMap(usedKeys)
    case _ => Nil
  }

  private lazy val germanMap: js.Dynamic = js.JSON.parse(js.Dynamic.global.require("fs")
    .readFileSync(s"resources/languageMaps/eva/${CreatePrimmPythonWorkbook.group}/map-de.json", "utf8").asInstanceOf[String])

  test("every language-map entry the workbook names exists in German") {
    val keys = js.Object.keys(germanMap.asInstanceOf[js.Object]).toSet.map(_.toLowerCase)
    assertEquals(usedKeys(workbook).distinct.filterNot(keys), Nil)
  }

  test("a worksheet's program is shown as the editors start from it") {
    PrimmPythonCourse.sheets.foreach { sheet =>
      val shown = germanMap.selectDynamic(s"${sheet.stem}Program").code.Python.asInstanceOf[String]
      assertEquals(shown + "\n", sheet.program, sheet.stem)
    }
  }

  test("element IDs are unique") {
    val ids = workbook.allChildrenFullSubtree.map(_.elementId)
    assertEquals(ids.diff(ids.distinct), Nil)
  }

  test("every program the editors start from can be represented in every language, unless its worksheet marks it as a ToDo") {
    val marked = PrimmPythonCourse.sheets.filter(_.todos.nonEmpty).map(sheet => s"primm-${sheet.stem}-")
    val programs = workbook.allChildrenFullSubtree.collect { case exercise: ProgrammingExercise => exercise.elementId -> exercise.initProgram }
      .filterNot((id, _) => marked.exists(id.startsWith))
    assert(programs.nonEmpty)
    val failures = programs.flatMap { (id, program) =>
      val result = ProgrammingStateConverter.convertToLanguage(program, Java)
      Option.when(result.toOption.isEmpty || result.losesFunctionality)(s"$id: ${result.messages}")
    }
    assertEquals(failures, Nil)
  }
}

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

  private def languageMap(name: String): js.Dynamic = js.JSON.parse(js.Dynamic.global.require("fs")
    .readFileSync(s"resources/languageMaps/eva/${CreatePrimmPythonWorkbook.group}/map-$name.json", "utf8").asInstanceOf[String])
  private lazy val universalMap = languageMap("universal")
  private def keys(map: js.Dynamic): Set[String] = js.Object.keys(map.asInstanceOf[js.Object]).toSet.map(_.toLowerCase)

  test("every language-map entry the workbook names exists in German or for all languages") {
    val keys = this.keys(languageMap("de")) ++ this.keys(universalMap)
    assertEquals(usedKeys(workbook).distinct.filterNot(keys), Nil)
  }

  test("a worksheet's program is shown as the editors start from it") {
    PrimmPythonCourse.sheets.foreach { sheet =>
      val shown = universalMap.selectDynamic(s"${sheet.stem}Program").code.Python.asInstanceOf[String]
      assertEquals(shown + "\n", sheet.program, sheet.stem)
    }
  }

  test("element IDs are unique") {
    val ids = workbook.allChildrenFullSubtree.map(_.elementId)
    assertEquals(ids.diff(ids.distinct), Nil)
  }

  test("every program the editors start from can be represented in every language") {
    val programs = workbook.allChildrenFullSubtree.collect { case exercise: ProgrammingExercise => exercise.elementId -> exercise.initProgram }
    assert(programs.nonEmpty)
    val failures = programs.flatMap { (id, program) =>
      val result = ProgrammingStateConverter.convertToLanguage(program, Java)
      Option.when(result.toOption.isEmpty || result.losesFunctionality)(s"$id: ${result.messages}")
    }
    assertEquals(failures, Nil)
  }
}

package it.evadid.workbook.content

import it.evadid.core.util.io.TestFiles
import it.evadid.workbook.support.LanguageMapUsage
import munit.FunSuite

class SharedSectionsSpec extends FunSuite {
  private val monks = CreateMonksWorkbook()
  private val embroidery = CreateEmbroideryWorkbook()
  private val shared = Seq(CreateSharedSections.kochCurve, CreateSharedSections.kochSnowflake())

  private def mapKeys(file: String): Seq[String] =
    ujson.read(TestFiles.read(s"resources/languageMaps/eva/sharedSections/map-$file.json")).obj.keys.toSeq.map(_.toLowerCase)

  test("both workbooks contain the interactions of the Koch exercises") {
    val exercises = shared.flatMap(_.allInteractionsInThisInstance)
    assertEquals(exercises.map(_.elementId.text), Seq("monks-k1", "monks-k4"))
    Seq(monks, embroidery).foreach(factory =>
      assertEquals(exercises.filterNot(factory.createWorkbook.allInteractionsInThisInstance.contains), Nil, factory.workbookId))
  }

  test("the shared texts exist in every language of the workbooks that contain them, in order of first use") {
    val used = LanguageMapUsage.keys(shared, "sharedSections").distinct
    val universal = mapKeys("universal")
    assertEquals(universal, used.filter(universal.contains))
    Seq(monks, embroidery).flatMap(_.languages.availableHumanLanguages).distinct.foreach(language =>
      assertEquals(mapKeys(language.localeCode), used.filterNot(universal.contains), language.name))
  }
}

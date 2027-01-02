package it.evadid.workbook.content

import it.evadid.core.datastructures.language.AppLanguage.ArduinoC
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.elements.display.SketchDownload
import munit.FunSuite

class SketchDownloadSpec extends FunSuite {
  test("every reference sketch of a workbook can be read, so that its button saves it") {
    val sketches = WorkbookRegister.pages.flatMap(_._2().createWorkbook.allChildrenFullSubtree)
      .collect { case SketchDownload(_, _, _, SketchDownload.Source.Reference(sketch, _)) => sketch }
    assert(sketches.nonEmpty)
    sketches.foreach(sketch => assertEquals(ProgrammingStateConverter.unreadable(ProgrammingState.fromRaw(sketch, ArduinoC)), Vector.empty, sketch))
  }
}

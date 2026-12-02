package it.evadid.vm.editing.tree

import it.evadid.vm.BeProgram
import it.evadid.vm.parsing.source.SourceParsing
import it.evadid.vm.parsing.source.SourceParsing.SourceLanguage
import it.evadid.vm.types.BeChildRole.{BodySequence, ExpressionInSequence}
import munit.FunSuite

class BeFreeScriptsSpec extends FunSuite {
  private def parse(source: String) = SourceParsing.parse(source, SourceLanguage.Python).parsed().program
  private def names(program: BeProgram) = BeFreeScripts.of(program).map(_._2.functionTypeInfo.displayName.universalInterpretation())
  private val main = BeFreeScripts.main

  test("detached statements become numbered unused_code functions that empty ones leave") {
    val program = parse("forward(1)\nright(2)\nleft(3)\n")
    val once = BeFreeScripts.detach(program, main / ExpressionInSequence(0)).toOption.get
    val twice = BeFreeScripts.detach(once, main / ExpressionInSequence(0)).toOption.get
    assertEquals(names(twice), Seq("unused_code", "unused_code_2"))
    val firstScript = BeFreeScripts.of(twice).head._1
    val emptied = BeProgramEditing.remove(twice, firstScript / BodySequence(0) / ExpressionInSequence(0)).toOption.get
    assertEquals(names(BeFreeScripts.tidy(emptied)), Seq("unused_code"))
  }

  test("unused_code functions written in Python are free scripts") {
    val program = parse("forward(1)\ndef unused_code():\n    right(2)\n")
    assertEquals(names(program), Seq("unused_code"))
    assertEquals(BeFreeScripts.of(BeFreeScripts.add(program, BeProgramEditing.find(program, main / ExpressionInSequence(0)).get).toOption.get).size, 2)
  }
}

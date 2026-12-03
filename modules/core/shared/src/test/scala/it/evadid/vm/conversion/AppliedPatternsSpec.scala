package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.workbook.interactions.programming.state.ProgrammingStateInternalRepresentation
import munit.FunSuite

class AppliedPatternsSpec extends FunSuite {
  test("reading Java reports the patterns it applied, at their first lines") {
    val state = ProgrammingStateInternalRepresentation.fromRaw(
      "class Main {\n  public static void main(String[] args) {\n    int i = 0;\n    while (i < 3) {\n      forward(10);\n      i++;\n    }\n    for (int j = 0; j < 2; j++) {\n      forward(5);\n    }\n  }\n}", Java)
    val applied = ProgrammingStateConverter.read(state.raw).orThrow.appliedPatterns.flatMap(pattern => pattern.span.map(pattern.patternId.value -> _.startLine))
    assert(applied.contains("java-move-main-methods-to-global-code" -> 2), applied)
    assert(applied.contains("java-increment" -> 6), applied)
    assert(applied.contains("neutral-while-to-counting-for" -> 4), applied)
    assert(!applied.exists((id, line) => id == "neutral-while-to-counting-for" && line == 8), "a for loop stays a for loop")
  }

  test("reading Python reports the patterns it applied in the state's text") {
    val state = ProgrammingStateInternalRepresentation.fromRaw("def main():\n    x = 1\n    x += 2\n    print(x)\n\nif __name__ == \"__main__\":\n    main()\n", Python)
    val applied = ProgrammingStateConverter.read(state.raw).orThrow.appliedPatterns.flatMap(pattern => pattern.span.map(pattern.patternId.value -> _.startLine))
    assert(applied.contains("python-augmented-assignment" -> 3), applied)
    assert(applied.exists(_._1 == "python-remove-main-guard"), applied)
  }
}

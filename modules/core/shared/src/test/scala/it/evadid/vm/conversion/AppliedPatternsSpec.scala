package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{ArduinoC, Java, Python}
import it.evadid.vm.state.ProgrammingStateTextBased
import munit.FunSuite

class AppliedPatternsSpec extends FunSuite {
  test("reading Java reports the patterns it applied, at their first lines") {
    val state = ProgrammingStateTextBased.fromRaw(
      "class Main {\n  public static void main(String[] args) {\n    int i = 0;\n    while (i < 3) {\n      forward(10);\n      i++;\n    }\n    for (int j = 0; j < 2; j++) {\n      forward(5);\n    }\n  }\n}", Java)
    val applied = ProgrammingStateConverter.read(state).orThrow.appliedPatterns.flatMap(pattern => pattern.span.map(pattern.patternId.value -> _.startLine))
    assert(applied.contains("java-move-main-methods-to-global-code" -> 2), applied)
    assert(applied.contains("java-increment" -> 6), applied)
    assert(applied.contains("neutral-while-to-counting-for" -> 4), applied)
    assert(!applied.exists((id, line) => id == "neutral-while-to-counting-for" && line == 8), "a for loop stays a for loop")
  }

  test("reading Python reports the patterns it applied in the state's text") {
    val state = ProgrammingStateTextBased.fromRaw("def main():\n    x = 1\n    x += 2\n    print(x)\n\nif __name__ == \"__main__\":\n    main()\n", Python)
    val applied = ProgrammingStateConverter.read(state).orThrow.appliedPatterns.flatMap(pattern => pattern.span.map(pattern.patternId.value -> _.startLine))
    assert(applied.contains("python-augmented-assignment" -> 3), applied)
    assert(applied.exists(_._1 == "python-remove-main-guard"), applied)
  }

  test("reading Arduino C reports a counting loop bound and a whole-number division it writes otherwise") {
    val state = ProgrammingStateConverter.readState(
      "void setup() {\n    int n = 7;\n    for (int i = 0; i <= 9; i = i + 1) {\n        delay(1);\n    }\n    double half = (double) n / 2;\n}\n",
      ArduinoC).orThrow.asInstanceOf[ProgrammingStateTextBased]
    val read = ProgrammingStateConverter.read(state).orThrow
    val applied = read.appliedPatterns.flatMap(pattern => pattern.span.map(pattern.patternId.value -> _.startLine))
    assert(applied.contains("arduino-counting-loop-bound" -> 3), applied)
    assert(applied.contains("arduino-whole-division-written-otherwise" -> 6), applied)
    val python = ProgrammingStateConverter.convertToLanguage(state.toBeExpression, Python).orThrow.toString
    assert(python.contains("n / 2"), python)
    assert(!python.contains("float(n)"), python)
  }
}

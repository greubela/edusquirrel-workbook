package it.evadid.vm.conversion.writing

import it.evadid.core.datastructures.language.AppLanguage.{English, German, Java, ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.vm.code.errors.BeSingleLineComment
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.javacode.JavaWritingPatterns
import it.evadid.vm.conversion.layer.{PipelineDiagnosticKind, PipelineLayer}
import it.evadid.vm.conversion.pythoncode.PythonWritingPatterns
import it.evadid.vm.conversion.snapcode.SnapWritingPatterns
import it.evadid.workbook.interactions.programming.state.{ProgrammingState, ProgrammingStateTextBased}
import munit.FunSuite

/** Each writer's patterns: listed per language, applied as their own Writing steps, reported with a message in English
  * and German that students see after a switch ([[it.evadid.vm.conversion.layer.PipelineResult.notices]]), and kept
  * when the written text is read back.
  */
class WritingPatternsSpec extends FunSuite {
  private def converted(state: ProgrammingState, language: ProgrammingLanguage) = ProgrammingStateConverter.convertToLanguage(state, language)
  private def applied(state: ProgrammingState, language: ProgrammingLanguage): Vector[String] =
    converted(state, language).stepDiagnostics.filter(_.step.layer == PipelineLayer.Writing).flatMap(_.diagnostics).collect {
      case diagnostic if diagnostic.kind.isInstanceOf[PipelineDiagnosticKind.AppliedPattern] => diagnostic.message.getInLanguage(English)
    }

  test("each language lists its writing patterns, in order, all relevant, described in English and German") {
    def ids(language: ProgrammingLanguage) = ProgrammingStateConverter.writingPatterns(language).flatMap(_.patterns).map(_.id.value)
    assertEquals(ids(Java), Vector("java-printed-values-joined"))
    assertEquals(ids(Python), Vector("python-overloads-renamed", "python-package-members-public", "python-class-visibility-dropped"))
    assertEquals(ids(SnapLanguage), Vector("snap-comments-without-block", "snap-program-variables-start-with-value"))
    val all = Seq(Java, Python, SnapLanguage).flatMap(ProgrammingStateConverter.writingPatterns)
    assert(all.forall(_.layer == PipelineLayer.Writing), all)
    all.flatMap(_.patterns).foreach { pattern =>
      assert(pattern.relevant, pattern)
      assertNotEquals(pattern.description.getInLanguage(German), pattern.description.getInLanguage(English), pattern.id)
    }
    // Each pattern is a step of its writer, before the writing step.
    assertEquals(LanguageWriter.forLanguage(Python).get.written(English).steps.map(_.id.value),
      Vector("python-overloads-renamed", "python-package-members-public", "python-class-visibility-dropped", "be-to-python"))
  }

  test("a pattern without its subject changes nothing and reports nothing") {
    val plain = ProgrammingState.fromRaw("x = 1\nprint(x)\n", Python).toBeExpression.expression
    (JavaWritingPatterns.all ++ PythonWritingPatterns.all ++ SnapWritingPatterns.all).foreach { pattern =>
      val rewritten = pattern.rewrite(plain, English)
      assert(rewritten.expression eq plain, pattern.id)
      assertEquals(rewritten.changes, Vector.empty, pattern.id)
    }
  }

  test("java-printed-values-joined: Java joins printed values into one text, reported, and it stays one text") {
    val python = ProgrammingState.fromRaw("a = 1\nprint(a, \"b\")\n", Python)
    val java = converted(python, Java)
    assertEquals(applied(python, Java),
      Vector("Java prints one value per call: the 2 printed values are written as one text joined with spaces and stay so."))
    assert(java.orThrow.toString.contains("System.out.println((a + \" \") + \"b\");"), java.orThrow.toString)
    assertEquals(java.notices.map(_.message.getInLanguage(English)), applied(python, Java))
    assertEquals(applied(converted(java.orThrow, Python).orThrow, Java), Vector.empty, "read back, the program prints one text")
  }

  test("python-overloads-renamed: Python writes overloads under their own names, and they stay so") {
    val java = ProgrammingState.fromRaw("class Main {\n    static void draw(int size) {\n        System.out.println(size);\n    }\n\n" +
      "    static void draw() {\n        draw(5);\n    }\n\n    public static void main(String[] args) {\n        draw();\n    }\n}", Java)
    assertEquals(applied(java, Python),
      Vector("Python defines one function per name: the overload draw(size) is written as draw_1 and stays so."))
    val python = converted(java, Python).orThrow.asInstanceOf[ProgrammingStateTextBased]
    assert(python.moduleTexts.head.contains("def draw_1(size: int):") && python.moduleTexts.head.contains("draw_1(5)"), python.moduleTexts.head)
    assertEquals(applied(python, Python), Vector.empty, "the written names need no renaming")
    assertEquals(python.toBeExpression.programExecution.stdout, java.toBeExpression.programExecution.stdout)
  }

  test("snap-comments-without-block: Snap leaves out each comment with no block after it, reported with its text") {
    val python = ProgrammingState.fromRaw("# count to two\nprint(1)\nprint(2)\n# done\n", Python)
    assertEquals(applied(python, SnapLanguage),
      Vector("Snap shows a comment on the block after it: the comment \"done\" has none and is not converted."))
    val snap = converted(python, SnapLanguage).orThrow
    assertEquals(snap.toBeExpression.expression.subtree.collect { case comment: BeSingleLineComment => comment.commentStr.getInLanguage(English).trim },
      Vector("count to two"))
    assertEquals(snap.toBeExpression.programExecution.stdout, "1\n2\n")
  }

  test("snap-program-variables-start-with-value: a program variable declared without a value starts with its default, reported") {
    val java = ProgrammingState.fromRaw("class Main {\n    static int count;\n\n    public static void main(String[] args) {\n" +
      "        System.out.println(count);\n        count = 2;\n        System.out.println(count);\n    }\n}\n", Java)
    assertEquals(applied(java, SnapLanguage), Vector("Snap's project variables always hold a value: count starts with 0."))
    val back = converted(converted(java, SnapLanguage).orThrow, Java).orThrow
    assert(back.toJavaState.toString.contains("static int count = 0;"), back.toJavaState.toString)
    assertEquals(back.toBeExpression.programExecution.stdout, java.toBeExpression.programExecution.stdout)
    // A first value written as a literal would be read as the declaration's own.
    val python = ProgrammingState.fromRaw("size: int\n\ndef main():\n    global size\n    size = 2\n    print(size)\n\nmain()\n", Python)
    assertEquals(applied(python, SnapLanguage), Vector("Snap's project variables always hold a value: size starts with 0."))
    val again = converted(converted(python, SnapLanguage).orThrow, Python).orThrow.toPythonState.toString
    assert(again.contains("size: int = 0") && again.contains("    size = 2"), again)
  }

  test("the notice after a switch holds the writing patterns, not the reading patterns") {
    val python = ProgrammingState.fromRaw("x = 1\nx += 1\nprint(x, x)\n", Python)
    val java = converted(python, Java)
    assert(java.appliedPatterns.exists(_.patternId.value == "python-augmented-assignment"), java.appliedPatterns)
    assertEquals(java.notices.flatMap(_.kind match {
      case PipelineDiagnosticKind.AppliedPattern(pattern, _) => Some(pattern.value)
      case _ => None
    }), Vector("java-printed-values-joined"))
  }
}

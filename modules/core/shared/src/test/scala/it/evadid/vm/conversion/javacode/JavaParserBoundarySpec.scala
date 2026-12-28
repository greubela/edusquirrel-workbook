package it.evadid.vm.conversion.javacode

import it.evadid.vm.conversion.cfamily.CFamilyInputLimits
import it.evadid.core.datastructures.language.MapTexts.english
import it.evadid.vm.conversion.layer.GenericAstElement
import it.evadid.vm.conversion.layer.Phase.Parsed
import munit.FunSuite
import scala.reflect.ClassTag

class JavaParserBoundarySpec extends FunSuite {
  private def program(body: String) = s"class Main { static void run() { $body } }"

  private def syntax(text: String): JavaCompilationUnit[Parsed] = JavaFrontend.parse(JavaFrontend.single(text)).orThrow.program.classDefinitions.head

  private def unreadable(text: String): Vector[JavaUnparsable[?]] = syntax(text).subtree.collect { case node: JavaUnparsable[?] => node }.toVector

  private def nodes(text: String): Vector[GenericAstElement] = syntax(text).subtree.toVector

  private def count[T](text: String)(using tag: ClassTag[T]): Int = nodes(text).count(tag.runtimeClass.isInstance)

  test("nested switch bodies are readable at the delimiter budget and located immediately beyond it") {
    def switches(count: Int) = (1 to count).foldLeft("result = 1;") { (body, _) =>
      s"switch (0) { default -> { $body } }"
    }

    val within = program("int result = 0; " + switches(7))
    assertEquals(CFamilyInputLimits.check(within), Right(()))
    assert(unreadable(within).isEmpty, unreadable(within).toString)
    assertEquals(count[JavaSwitch[?]](within), 7)

    val beyond = program("int result = 0; " + switches(8))
    val rejected = unreadable(beyond).head
    assert(rejected.reason.english.contains("nested delimiters"), rejected.reason.english)
    assertEquals(rejected.span.start, beyond.lastIndexOf("switch (") + "switch ".length)
  }

  test("unbraced statement nesting is bounded without losing the next declaration") {
    val within = program("if (true) " * 29 + "return; int after = 7;")
    assert(unreadable(within).isEmpty, unreadable(within).toString)
    assertEquals(count[JavaIf[?]](within), 29)

    val beyond = program("if (true) " * 30 + "return; int after = 7;")
    // This reaches the grammar's body budget, rather than the lexical delimiter/if limits.
    assertEquals(CFamilyInputLimits.check(beyond), Right(()))
    assert(unreadable(beyond).nonEmpty)
    assert(nodes(beyond).exists {
      case declaration: JavaVariableDeclaration[?] => declaration.name == "after"
      case _ => false
    })
  }

  test("unsupported expressions preserve nested source ranges through CRLF and Unicode comments") {
    val body =
      """// Größe: €
        |Runnable action = System.out::println;
        |Object data = new int[] {1, 2};
        |int result = switch (1) { default -> { yield 2; } };
        |int after = 3;
        |""".stripMargin.replace("\n", "\r\n")
    val text = program(body)
    assert(unreadable(text).isEmpty, unreadable(text).toString)
    val tree = nodes(text).collect { case node: JavaAstElement[?] => node }
    val expected = Seq[(JavaAstElement[?] => Boolean, String)](
      (_.isInstanceOf[JavaMethodReference[?]], "System.out::println"),
      (_.isInstanceOf[JavaArrayCreation[?]], "new int[] {1, 2}"),
      (_.isInstanceOf[JavaSwitchExpression[?]], "switch (1) { default -> { yield 2; } }"))
    expected.foreach { (matches, expectedText) =>
      val node = tree.find(matches).getOrElse(fail(s"Missing $expectedText"))
      assertEquals(node.span.text(text), expectedText)
      node.children.collect { case child: JavaAstElement[?] => child }.foreach { child =>
        assert(child.span.start >= node.span.start && child.span.end <= node.span.end)
      }
    }
    assert(tree.exists {
      case declaration: JavaVariableDeclaration[?] => declaration.name == "after"
      case _ => false
    })
  }

  test("a broken statement is located separately from a following valid unsupported expression") {
    val text = program("int broken = ;\nRunnable action = System.out::println;\nint after = 3;")
    val parsed = unreadable(text)
    assertEquals(parsed.size, 1)
    assertEquals(parsed.head.span.text(text), "int broken = ;")
    assert(nodes(text).exists(_.isInstanceOf[JavaMethodReference[?]]))
    assert(nodes(text).exists {
      case declaration: JavaVariableDeclaration[?] => declaration.name == "after"
      case _ => false
    })
  }

  test("mixed unbraced and braced bodies stop at the grammar depth limit") {
    Seq(
      "try { return; } finally { return; }",
      "switch (0) { default: switch (0) { default: return; } }").foreach { body =>
      val within = program("if (true) " * 28 + body)
      assert(unreadable(within).isEmpty, body)
      val beyond = program("if (true) " * 29 + body)
      assertEquals(CFamilyInputLimits.check(beyond), Right(()), body)
      assert(unreadable(beyond).nonEmpty, body)
    }
  }
}

package it.evadid.vm.parsing.source

import it.evadid.vm.parsing.java.clean.JavaSourceMap
import it.evadid.vm.parsing.java.clean.model.JavaAST
import it.evadid.vm.parsing.java.clean.model.JavaAST.*
import it.evadid.vm.parsing.source.SourceParsing.SourceLanguage
import munit.FunSuite

class JavaParserBoundarySpec extends FunSuite {
  private def program(body: String) = s"class Main { static void run() { $body } }"
  private def syntax(source: String): JavaSyntax =
    SourceParsing.parse(source, SourceLanguage.Java).syntax.fold(error => fail(error.toString), identity)
  private def nodes(node: JavaSourceMap.Node[JavaAST]): Vector[JavaSourceMap.Node[JavaAST]] =
    node +: node.children.flatMap(nodes)

  test("nested switch bodies are readable at the delimiter budget and located immediately beyond it") {
    def switches(count: Int) = (1 to count).foldLeft("result = 1;") { (body, _) =>
      s"switch (0) { default -> { $body } }"
    }
    val within = program("int result = 0; " + switches(7))
    assertEquals(JavaInputLimits.check(within), Right(()))
    val accepted = syntax(within)
    assert(accepted.unreadable.isEmpty, accepted.unreadable.toString)
    assertEquals(nodes(accepted.sourceMap.root).count(_.value.isInstanceOf[JavaSwitchStatement]), 7)

    val beyond = program("int result = 0; " + switches(8))
    val rejected = SourceParsing.parse(beyond, SourceLanguage.Java).syntax.swap.toOption.get
    assert(rejected.message.contains("nested delimiters"), rejected.message)
    assertEquals(rejected.offset, beyond.lastIndexOf("switch (") + "switch ".length)
  }

  test("unbraced statement nesting is bounded without losing the next declaration") {
    val within = program("if (true) " * 29 + "return; int after = 7;")
    val accepted = syntax(within)
    assert(accepted.unreadable.isEmpty, accepted.unreadable.toString)
    assertEquals(nodes(accepted.sourceMap.root).count(_.value.isInstanceOf[JavaIfStatement]), 29)

    val beyond = program("if (true) " * 30 + "return; int after = 7;")
    // This reaches the grammar's body budget, rather than the lexical delimiter/if limits.
    assertEquals(JavaInputLimits.check(beyond), Right(()))
    val recovered = syntax(beyond)
    assert(recovered.unreadable.nonEmpty)
    assert(nodes(recovered.sourceMap.root).exists(_.value match {
      case declaration: JavaVariableDeclaration => declaration.name == "after"
      case _ => false
    }))
    assert(recovered.readable.isLeft)
  }

  test("unsupported expressions preserve nested source ranges through CRLF and Unicode comments") {
    val body = """// Größe: €
      |Runnable action = System.out::println;
      |Object data = new int[] {1, 2};
      |int result = switch (1) { default -> { yield 2; } };
      |int after = 3;
      |""".stripMargin.replace("\n", "\r\n")
    val source = program(body)
    val parsed = syntax(source)
    assert(parsed.unreadable.isEmpty, parsed.unreadable.toString)
    val tree = nodes(parsed.sourceMap.root)
    val expected = Seq[(JavaAST => Boolean, String)](
      (_.isInstanceOf[JavaMethodReference], "System.out::println"),
      (_.isInstanceOf[JavaArrayCreation], "new int[] {1, 2}"),
      (_.isInstanceOf[JavaSwitchExpression], "switch (1) { default -> { yield 2; } }"))
    expected.foreach { (matches, text) =>
      val node = tree.find(node => matches(node.value)).getOrElse(fail(s"Missing $text"))
      assertEquals(source.substring(node.range.start, node.range.end), text)
      node.children.foreach { child =>
        assert(child.range.start >= node.range.start && child.range.end <= node.range.end)
      }
    }
    assert(tree.exists(_.value match {
      case declaration: JavaVariableDeclaration => declaration.name == "after"
      case _ => false
    }))
  }

  test("a broken statement is located separately from a following valid unsupported expression") {
    val source = program("int broken = ;\nRunnable action = System.out::println;\nint after = 3;")
    val parsed = syntax(source)
    assertEquals(parsed.unreadable.size, 1)
    val broken = parsed.unreadable.head
    assertEquals(source.substring(broken.range.start, broken.range.end), "int broken = ;")
    val tree = nodes(parsed.sourceMap.root)
    assert(tree.exists(_.value.isInstanceOf[JavaMethodReference]))
    assert(tree.exists(_.value match {
      case declaration: JavaVariableDeclaration => declaration.name == "after"
      case _ => false
    }))
  }

  test("mixed unbraced and braced bodies stop at the grammar depth limit") {
    Seq(
      "try { return; } finally { return; }",
      "switch (0) { default: switch (0) { default: return; } }").foreach { body =>
      val within = program("if (true) " * 28 + body)
      assert(syntax(within).readable.isRight, body)
      val beyond = program("if (true) " * 29 + body)
      assertEquals(JavaInputLimits.check(beyond), Right(()), body)
      val rejected = SourceParsing.parse(beyond, SourceLanguage.Java).syntax
      assert(rejected.isLeft || rejected.toOption.exists(_.readable.isLeft), body)
    }
  }
}

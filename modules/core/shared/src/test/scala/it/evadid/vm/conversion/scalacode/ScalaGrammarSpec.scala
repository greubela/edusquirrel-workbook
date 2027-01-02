package it.evadid.vm.conversion.scalacode

import it.evadid.vm.conversion.layer.Phase.Parsed
import it.evadid.vm.conversion.layer.{GenericAstElement, Origin, SourceSpan}
import it.evadid.vm.conversion.project.ModuleIdPathBased
import munit.FunSuite

/** What the Scala grammar reads: blocks with braces and by indentation alike, every text, and where it cannot go on. */
class ScalaGrammarSpec extends FunSuite {
  private def read(text: String): ScalaUnit[Parsed] = ScalaProgramParser.parseModule(ModuleIdPathBased("Main.scala"), text)

  /** The tree without where it stands. */
  private def shape(value: Any): String = value match {
    case _: Origin | _: SourceSpan => ""
    case values: Seq[?] => values.map(shape).filter(_.nonEmpty).mkString("[", " ", "]")
    case Some(inner) => shape(inner)
    case None | Vector() => "-"
    case node: GenericAstElement =>
      node.asInstanceOf[Product].productIterator.map(shape).filter(_.nonEmpty).mkString(node.asInstanceOf[Product].productPrefix.stripPrefix("Scala") + "(", " ", ")")
    case other => other.toString
  }

  private def unreadable(text: String): Seq[String] =
    read(text).subtree.toSeq.collect { case node: ScalaUnparsable[?] => text.substring(node.span.start, node.span.end) }

  private def sameTree(name: String)(first: String, second: String): Unit = test(name) {
    assertEquals(unreadable(first), Nil)
    assertEquals(unreadable(second), Nil)
    assertEquals(shape(read(first)), shape(read(second)))
  }

  sameTree("a class with methods, by indentation and with braces")(
    """class Hund(var name: String, alter: Int) extends Tier(name):
      |  private var hunger = 3
      |
      |  def belle(mal: Int): Unit =
      |    for i <- 1 to mal do
      |      println("Wuff " + i)
      |    // fertig
      |
      |  override def istSatt: Boolean = hunger == 0
      |
      |object Hund:
      |  val beine: Int = 4
      |
      |@main def main(): Unit =
      |  val rex = new Hund("Rex", 3)
      |  rex.belle(2)
      |""".stripMargin,
    """class Hund(var name: String, alter: Int) extends Tier(name) {
      |  private var hunger = 3
      |
      |  def belle(mal: Int): Unit = {
      |    for (i <- 1 to mal) {
      |      println("Wuff " + i)
      |    }
      |    // fertig
      |  }
      |
      |  override def istSatt: Boolean = hunger == 0
      |}
      |
      |object Hund {
      |  val beine: Int = 4
      |}
      |
      |@main
      |def main(): Unit = {
      |  val rex = new Hund("Rex", 3)
      |  rex.belle(2)
      |}
      |""".stripMargin)

  sameTree("branches, loops and errors")(
    """def f(x: Int): Int =
      |  var n = x
      |  while n > 0 do
      |    n -= 1
      |    if n == 3 then
      |      return n
      |    else if n == 2 then g()
      |    else
      |      h()
      |  try
      |    g()
      |  catch
      |    case e: RuntimeException =>
      |      println(e.getMessage)
      |      h()
      |    case _ => h()
      |  if n > 1 then 1
      |  else 2
      |""".stripMargin,
    """def f(x: Int): Int = {
      |  var n = x
      |  while (n > 0) {
      |    n -= 1
      |    if (n == 3) {
      |      return n
      |    } else if (n == 2) g()
      |    else {
      |      h()
      |    }
      |  }
      |  try {
      |    g()
      |  } catch {
      |    case e: RuntimeException =>
      |      println(e.getMessage)
      |      h()
      |    case _ => h()
      |  }
      |  if (n > 1) 1 else 2
      |}
      |""".stripMargin)

  test("an else belongs to the if of its own column") {
    val outer = read("if a then\n  if b then\n    f()\nelse\n  g()\n").statements.head.asInstanceOf[ScalaIf[Parsed]]
    assert(outer.elseBlock.nonEmpty)
    assert(outer.thenBlock.statements.head.asInstanceOf[ScalaIf[Parsed]].elseBlock.isEmpty)
  }

  test("a line break ends a statement unless the next line continues it") {
    assertEquals(read("val a = b\n  + c\nval d = a -\n  b\nf(a,\n  b)\n-a\n").statements.size, 4)
  }

  test("operators bind by their first character, methods between values loosest") {
    assertEquals(shape(read("a + b * c == d && e || 1 to n").statements.head).replaceAll("(Name|Literal|ExpressionStatement)", ""),
      "(Infix(Binary(Binary(Binary(Binary((a) + Binary((b) * (c))) == (d)) && (e)) || (Integer 1)) to (n)))")
  }

  test("texts with values, and what never has a shared form") {
    assertEquals(unreadable("val t = s\"Hallo ${xs(\"a\")} und $name, $$5\"\nval u = xs.map(x => x + 1)\nval (a, b) = (1, 2)\nval v = a match\n  case 1 => 2\n" +
      "  case _ => 3\nxs.foreach { x =>\n  println(x)\n}\nval w = for x <- xs yield x * 2\nval x = f\"$a%.2f\"\ntype T = Int\n"), Nil)
  }

  test("an unreadable statement ends with its line and its block") {
    assertEquals(unreadable("def f(): Unit =\n  val = 3\n  g()\nh(\n"), Seq("val = 3", "h("))
    assertEquals(unreadable("}\nf()\n"), Seq("}"))
  }
}

package it.evadid.vm.conversion.javacode

import it.evadid.vm.conversion.cfamily.CFamilyInputLimits
import it.evadid.core.datastructures.language.MapTexts.english
import it.evadid.core.datastructures.language.AppLanguage.Java
import it.evadid.vm.conversion.ProgrammingStateConverter
import munit.FunSuite

/** The bounds that keep the one Java grammar's work and recursion bounded ([[CFamilyInputLimits]]). */
class JavaInputLimitsSpec extends FunSuite {

  import CFamilyInputLimits.*

  private def program(main: String) = s"class Main { public static void main(String[] args) { $main } }"

  private def limit(source: String): Limit = check(source).swap.getOrElse(fail(s"accepted: ${source.take(80)}"))

  private def accepted(source: String): Unit = assertEquals(check(source), Right(()), source.take(80))

  test("source length is bounded before scanning") {
    val padded = program("forward(1);").padTo(MaxSourceCharacters, ' ')
    accepted(padded)
    assertEquals(limit(padded + " ").offset, MaxSourceCharacters)
  }

  test("names and numbers are bounded per token, literals are not") {
    accepted("int " + "x" * MaxTokenCharacters + ";")
    val source = "int value = " + "9" * (MaxTokenCharacters + 1) + ";"
    assertEquals(limit(source).offset, source.indexOf("9"))
    accepted("String text = \"" + "x" * (MaxTokenCharacters * 2) + "\";")
  }

  test("delimiter nesting is bounded, delimiters in comments and strings do not count") {
    def nested(count: Int) = "f(" + "(" * count + "1" + ")" * count + ");"

    accepted(nested(MaxNesting - 1))
    assert(limit(nested(MaxNesting)).reason.english.contains("nested"))
    accepted("/* " + "({[" * 64 + " */ \"((((((((((((((((((\";")
  }

  test("statement sections and the whole program are bounded in tokens") {
    accepted("x = " + "1 + " * ((MaxSegmentTokens - 4) / 2) + "1;")
    assert(limit("x = " + "1 + " * MaxSegmentTokens + "1;").reason.english.contains("smaller statements"))
    val statements = "x = 1;" * (MaxTokens / 4)
    accepted(statements)
    assert(limit(statements + "x = 1;").reason.english.contains("tokens"))
  }

  test("if statements are counted across the program") {
    accepted("if (a) {} " * MaxIfStatements)
    assert(limit("if (a) {} " * (MaxIfStatements + 1)).reason.english.contains("if statements"))
  }

  test("unclosed comments and literals are located at their start") {
    assertEquals(limit("x = 1; /* unfinished").offset, 7)
    assertEquals(limit("s = \"open;").offset, 4)
    assertEquals(limit("s = \"line\nbreak\";").offset, 4)
    accepted("s = \"escaped \\\" quote\"; // trailing \" comment")
  }

  test("an exceeded limit makes the source unreadable at that position") {
    val source = program("forward(" + "(" * MaxNesting + "1" + ")" * MaxNesting + ");")
    val failure = ProgrammingStateConverter.source(source, Java).unreadable.headOption.getOrElse(fail("parsed despite the limit"))
    assertEquals(failure.start, limit(source).offset)
    assert(ProgrammingStateConverter.source(program("forward(1);"), Java).unreadable.isEmpty)
  }
}

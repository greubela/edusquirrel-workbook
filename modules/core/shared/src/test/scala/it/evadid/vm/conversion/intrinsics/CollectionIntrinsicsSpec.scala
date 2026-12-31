package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python}
import it.evadid.vm.code.defining.BeIntrinsic
import it.evadid.vm.conversion.Pipelines
import it.evadid.vm.conversion.neutral.{NeutralCollectionOperation, NeutralExpression, NeutralOperator, NeutralProgram, NeutralType}
import it.evadid.vm.conversion.neutral.NeutralExpression as E
import it.evadid.vm.conversion.neutral.NeutralStatement as S
import it.evadid.vm.state.ProgramFixtures.javaMainSource
import munit.FunSuite

/** Reading sets and dictionaries into the neutral layer: literals, constructions and membership; their methods are
  * bound by the receiver's type ([[SetIntrinsics.methods]], [[DictIntrinsics.methods]]).
  */
class CollectionIntrinsicsSpec extends FunSuite {
  private def neutral(language: ProgrammingLanguage, source: String): NeutralProgram = {
    val reading = Pipelines.textReading(language).get
    val lowered = reading.toNeutral(reading.frontend.single(source)).toOption.get
    Pipelines.neutralReading(lowered).toOption.get
  }

  /** The values the program assigns, in order. */
  private def assigned(program: NeutralProgram): Seq[NeutralExpression] = program.subtree.collect {
    case S.Assign(_, _, value, _) => value
    case S.Declare(_, _, Some(value), _) => value
  }.toSeq

  private def java(main: String) = neutral(Java, javaMainSource(main))

  private val (one, two) = (E.Literal("1"), E.Literal("2"))
  private val (a, b) = (E.Literal("\"a\""), E.Literal("\"b\""))

  test("Python set and dict literals, set() and dict() are new sets and dictionaries") {
    val program = neutral(Python, "s = {1, 2}\ne = set()\nf = set([1, 2])\nd = {\"a\": 1, \"b\": 2}\ng = {}\nh = dict()\n")
    assertEquals(assigned(program), Seq(E.SetOf(Seq(one, two)), E.SetOf(Nil), E.SetOf(Seq(one, two)),
      E.DictOf(Seq(a -> one, b -> two)), E.DictOf(Nil), E.DictOf(Nil)))
  }

  test("Python type hints name sets and dictionaries") {
    val program = neutral(Python, "s: set[int] = set()\nd: dict[str, float] = {}\n")
    assertEquals(program.subtree.collect { case S.Assign(_, Some(hint), _, _) => hint }.toSeq,
      Seq(NeutralType.SetOf(NeutralType.Integer), NeutralType.DictOf(NeutralType.Text, NeutralType.Numeric)))
  }

  test("Python's in and not in are membership; the binder decides the collection's kind") {
    val program = neutral(Python, "s = {1}\nx = 1 in s\ny = 1 not in s\n")
    val membership = E.CollectionOperation(NeutralCollectionOperation.Contains, E.Name("s"), Seq(one))
    assertEquals(assigned(program).drop(1), Seq(membership, E.Unary(NeutralOperator.Not, membership)))
  }

  test("Python's d.pop(k, None) reads as d.pop(k)") {
    val program = neutral(Python, "d = {}\nd.pop(\"a\", None)\n")
    assert(program.subtree.exists {
      case E.Call(Seq("d", "pop"), Seq(key)) => key == a
      case _ => false
    }, program.toString)
  }

  test("a program's own set or dict function is renamed, its calls with it") {
    val program = neutral(Python, "def set():\n    return 1\n\nx = set()\n")
    assertEquals(assigned(program), Seq(E.Call(Seq("set_"), Nil)))
  }

  test("Java constructions: HashSet and HashMap, copied from List.of, Set.of and Map.of, and the immutable factories") {
    val program = java(
      """Set<Integer> s = new HashSet<>();
        |Set<Integer> t = new HashSet<>(List.of(1, 2));
        |Set<Integer> u = Set.of(1, 2);
        |Map<String, Integer> d = new HashMap<>();
        |Map<String, Integer> m = new HashMap<>(Map.of("a", 1, "b", 2));
        |Map<String, Integer> n = Map.ofEntries(Map.entry("a", 1));""".stripMargin)
    // The diamond leaves the types to the declaration, which the binder applies.
    assertEquals(assigned(program), Seq(E.SetOf(Nil), E.SetOf(Seq(one, two)), E.SetOf(Seq(one, two)),
      E.DictOf(Nil), E.DictOf(Seq(a -> one, b -> two)), E.DictOf(Seq(a -> one))))
    val hints = program.subtree.collect {
      case S.Declare(_, Some(hint), _, _) => hint
      case S.Assign(_, Some(hint), _, _) => hint
    }.toSet
    assertEquals(hints, Set(NeutralType.SetOf(NeutralType.Integer), NeutralType.DictOf(NeutralType.Text, NeutralType.Integer)))
  }

  test("writers take a method's name and a set operator from the table the binder reads, the first name of several") {
    assertEquals(IntrinsicSpellings.methodName(Python, BeIntrinsic.SetRemove, 1), Some("discard"))
    assertEquals(IntrinsicSpellings.methodName(Java, BeIntrinsic.TextTrim, 0), Some("trim"))
    assertEquals(IntrinsicSpellings.methodName(Python, BeIntrinsic.SetUnion, 1), Some("union"))
    assertEquals(SetIntrinsics.operator(Python, BeIntrinsic.SetUnion), Some(NeutralOperator.BitOr))
    assertEquals(SetIntrinsics.operator(Python, BeIntrinsic.SetAddAll), None)
    assertEquals(SetIntrinsics.operator(Java, BeIntrinsic.SetUnion), None)
  }
}

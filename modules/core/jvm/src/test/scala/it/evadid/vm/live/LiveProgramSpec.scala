package it.evadid.vm.live

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.vm.execution.python.{StepInstance, StepVariable}
import it.evadid.vm.execution.unittest.CPythonRuntime
import it.evadid.vm.execution.{ExecutionOutcome, ProgramLogEvent, ProgramLogKind, ProgramRunRecord}
import it.evadid.vm.state.ProgrammingStateTextBased
import it.evadid.workbook.interactions.programming.ProgramRunAnnotator
import it.evadid.workbook.support.TestExecutionContext
import munit.FunSuite

import scala.concurrent.{ExecutionContext, Future}
import scala.util.{Failure, Success}

/** The live mode's translation of clicks into a program, whose runs in a local CPython give the state shown. */
class LiveProgramSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  private val answer = ProgrammingStateTextBased.fromRaw(
    """import random
      |
      |class Shape:
      |    def __init__(self, name, size=1, *, color="red"):
      |        self.name = name
      |        self.size = size
      |        self.color = color
      |
      |    def grow(self, by):
      |        self.size += by
      |
      |    def area(self):
      |        return self.size ** 2
      |
      |class Square(Shape):
      |    def area(self):
      |        return self.size * self.size
      |
      |    def _secret(self):
      |        pass
      |
      |    def meet(self, other):
      |        self.friend = other
      |
      |    def roll(self):
      |        self.dice = random.randint(1, 10 ** 9)
      |
      |_hidden = 1
      |
      |def double(x):
      |    return 2 * x
      |
      |def main():
      |    print("main")
      |""".stripMargin, Python)
  private val program = LiveProgram(answer)

  private def umlClass(name: String) = program.diagram.classes.find(_.name == name).getOrElse(fail(s"no class $name"))

  private def output(run: ProgramRunRecord): String = ProgramLogEvent.text(run.log.entries, ProgramLogKind.Output)

  private val execution = TestExecutionContext(CPythonRuntime.programClient)

  private def run(live: LiveProgram): Future[ProgramRunRecord] = ProgramRunAnnotator.result(live.state, LiveProgram.request(randomSeed = 7), execution)

  test("the calls a class, an object and the module offer become lines of Python") {
    val creation = program.creation(umlClass("Square")).getOrElse(fail("a class creates objects"))
    assertEquals(creation.missing(Seq("", "3")).map(_.name), Vector("name"), "the inherited constructor's parameter without default")
    assertEquals(creation.line(Seq("'a'", "3", ""), Some("abc")), "abc = Square('a', 3)")
    assertEquals(creation.line(Seq("'a'", "", "'blue'"), Some("abc")), "abc = Square('a', color='blue')")
    assertEquals(creation.line(Seq("'a'", "3", "'blue'"), Some("abc")), "abc = Square('a', 3, color='blue')", "a parameter passed by name only")

    val abc = LiveState.LiveObject("abc", StepInstance("Square", "1"), Vector.empty)
    assertEquals(program.callsOn(abc).map((owner, calls) => owner -> calls.map(_.callee)),
      Vector("Square" -> Vector("abc.area", "abc.meet", "abc.roll"), "Shape" -> Vector("abc.grow")), "own public methods, then the inherited ones not overridden")
    val module = program.diagram.classes.flatMap(program.staticCalls)
    assertEquals(module.map(call => call.line(Seq("4"), None)), Seq("print(double(4))", "main()"), "a returned value is printed")
    assertEquals(module.head.line(Seq("4"), Some("eight")), "eight = double(4)")

    val rest = LiveProgram(ProgrammingStateTextBased.fromRaw("def f(a, b=1, *rest): return a\n\ndef g():\n    def inner(): return 1\n", Python))
    val calls = rest.diagram.classes.flatMap(rest.staticCalls)
    assertEquals(calls.head.missing(Seq("1", "", "5")).map(_.name), Vector("b"), "what *rest follows is passed by position")
    assertEquals(calls.map(_.gives), Seq(LiveCall.Gives.Value, LiveCall.Gives.Nothing), "a nested function's value is not the function's")
  }

  test("a dataclass is created from its fields, properties are not called") {
    val shapes = LiveProgram(ProgrammingStateTextBased.fromRaw(
      """from dataclasses import dataclass
        |
        |@dataclass
        |class Point:
        |    x: int
        |    y: int = 0
        |
        |    @property
        |    def far(self):
        |        return self.x > 10
        |
        |@dataclass
        |class Named(Point):
        |    name: str = "p"
        |
        |@dataclass(kw_only=True)
        |class Options(Point):
        |    size: int = 1
        |
        |@dataclass
        |class Bag(Point):
        |    items: list = field(default_factory=list)
        |
        |def numbers():
        |    yield 1
        |""".stripMargin, Python))
    val named = shapes.diagram.classes.find(_.name == "Named").flatMap(shapes.creation).getOrElse(fail("a class creates objects"))
    assertEquals(named.parameters.map(_.name), Vector("x", "y", "name"))
    assertEquals(named.missing(Nil).map(_.name), Vector("x"))
    assertEquals(shapes.diagram.classes.filter(found => Set("Options", "Bag")(found.name)).map(shapes.creation), Seq(None, None), "parameters options choose")
    assertEquals(shapes.callsOn(LiveState.LiveObject("p", StepInstance("Point", "1"), Vector.empty)), Vector.empty)
    assertEquals(shapes.diagram.classes.flatMap(shapes.staticCalls).map(_.gives), Seq(LiveCall.Gives.Value), "a generator is a value")
  }

  test("running the clicked lines after the program gives the objects with their class, identity and attributes") {
    assume(CPythonRuntime.available)
    val clicked = Seq("abc = Square('a', 3)", "abc.grow(2)", "other = abc", "abc.meet(Shape('b'))", "abc.roll()", "x = double(4)", "print(abc.area())")
      .foldLeft(program)(_.adding(_))
    for {
      ran <- run(clicked)
      again <- run(LiveProgram(answer, LiveProgram.undone(clicked.adding("abc.roll()").script)).adding("y = 1"))
      failed <- run(clicked.adding("abc.missing()"))
    } yield {
      assertEquals(ran.outcome, ExecutionOutcome.Completed)
      assertEquals(output(ran), "main\n25\n", "a main the program does not call runs once, before the clicked lines")
      val state = LiveState.of(ran)
      assertEquals(state.objects.map(found => found.name -> found.instance.className), Vector("abc" -> "Square", "other" -> "Square"))
      assertEquals(state.objects.map(_.instance.identity).distinct.size, 1, "two names of one object")
      assertEquals(Seq("abc", "double", "random", "sum", "Shape", "new", "class", "2x").map(state.freeName) :+ state.freeName("_hidden"),
        Seq(Some("abc2"), Some("double2"), Some("random2"), Some("sum2"), Some("Shape2"), Some("new"), None, None, Some("_hidden2")), "a new name hides nothing")
      assertEquals(state.values.map(value => value.name -> value.value), Vector("_hidden" -> "1", "x" -> "8"))
      val attributes = state.objects.head.attributes
      assertEquals(attributes.map(_.name), Vector("name", "size", "color", "friend", "dice"))
      assertEquals(attributes.find(_.name == "friend").flatMap(_.instance).map(_.className), Some("Shape"))
      assertEquals(attributes.find(_.name == "friend").flatMap(state.holderOf), None, "an object no variable holds")

      def dice(run: ProgramRunRecord) = LiveState.of(run).objects.head.attributes.find(_.name == "dice").map(_.value)

      assertEquals(dice(again), dice(ran), "running again repeats the random numbers")
      assert(failed.failure.exists(_.technical.contains("AttributeError")), failed.failure.toString)
    }
  }

  test("a click is kept once its run completed, also after a change of the answer that breaks an earlier one") {
    assume(CPythonRuntime.available)

    def ran(progress: LiveProgress): Future[LiveProgress] = {
      val next = progress.trying.fold(progress.program)(_.program)
      run(next).transform(result => Success(progress.ran(next, result)))
    }

    for {
      opened <- ran(LiveProgress().showing(answer))
      created <- ran(opened.clicked("abc = Square('a')"))
      refused <- ran(created.inspecting("abc").clicked("abc.missing()"))
      renamed <- ran(refused.showing(ProgrammingStateTextBased.fromRaw("class Circle:\n    pass\n", Python)))
      restarted <- ran(renamed.restarted)
    } yield {
      assertEquals(opened.clicked("x = 1").clicked("x = 2").trying.map(_.line), Some("x = 1"), "one click at a time")
      assertEquals(created.state.objects.map(_.name), Vector("abc"))
      assertEquals(refused.refused.flatMap(_.line), Some("abc.missing()"))
      assertEquals(LiveProgram.linesOf(refused.program.script), Vector("abc = Square('a')"))
      assertEquals(refused.inspected, Vector("abc"))
      assertEquals(renamed.broken.flatMap(_.line), Some("abc = Square('a')"), "the line that no longer fits is named")
      assert(!renamed.ready)
      assert(restarted.ready)
      val crashed = restarted.copy(ended = Some(restarted.program -> Failure(Exception("worker stopped"))))
      assert(!crashed.ready && !crashed.busy && crashed.showing(crashed.program.answer).busy, "opened again, a failed execution is repeated")
      assertEquals(restarted.inspected, Vector.empty, "an object gone from the bench is closed")
      assertEquals(restarted.ran(created.program, Failure(Exception("late"))), restarted, "a program no longer asked for")
    }
  }
}

package it.evadid.vm.conversion.javacode

import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.dependencies.KnownDependencies

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, SnapLanguage}
import it.evadid.vm.conversion.Pipelines
import it.evadid.vm.conversion.views.LayoutFreeProgram
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import munit.FunSuite

/** Writing Java through Snap: after one route through Snap, a further round trip of the written text gives the same
  * normalized program ([[Pipelines.java]]). Written text is normalized beyond the patterns (names unified, `%` as the
  * shared remainder), so a source's own text is compared only after writing it once. Fixpoints and the route through
  * Python are checked for the corpus ([[it.evadid.vm.conversion.roundtrip.CorpusRoundTripSpec]]).
  */
class JavaWritingRoundTripSpec extends FunSuite {
  private def normalized(text: String): LayoutFreeProgram =
    Pipelines.java.comparable(it.evadid.vm.conversion.javacode.JavaFrontend.single(text)).toEither.fold(error => fail(error.getMessage), identity)

  private def converted(state: ProgrammingState, language: ProgrammingLanguage): ProgrammingState = {
    val result = ProgrammingStateConverter.convertToLanguage(state, language)
    assert(!result.losesFunctionality, s"$language lost functionality: ${result.messages}\n$state")
    result.toOption.getOrElse(fail(s"no $language state for\n$state\n${result.messages}"))
  }

  private def written(text: String): String = converted(ProgrammingState.fromRaw(text, Java, KnownDependencies.libraries).toBeExpression, Java).toJavaState.toString

  private def through(text: String, language: ProgrammingLanguage): String =
    converted(converted(ProgrammingState.fromRaw(text, Java, KnownDependencies.libraries).toBeExpression, language).toBeExpression, Java).toJavaState.toString

  private val programs: Seq[(String, String)] = Seq(
    ("loops and module variables",
      """class Main {
        |    static int total = 0;
        |
        |    static void add(int amount) {
        |        total = total + amount;
        |    }
        |
        |    public static void main(String[] args) {
        |        for (int i = 1; i <= 5; i++) {
        |            add(i);
        |        }
        |        int count = 0;
        |        while (count < 3) {
        |            count += 1;
        |        }
        |        System.out.println(total + count);
        |    }
        |}""".stripMargin),
    ("text, conditions and division",
      """class Main {
        |    public static void main(String[] args) {
        |        String name = "Ada";
        |        int a = 7;
        |        int b = 2;
        |        double half = (double) a / b;
        |        if (name.equals("Ada")) {
        |            System.out.println("hello " + name);
        |        } else if (a > b) {
        |            System.out.println(half);
        |        } else {
        |            System.out.println(a % b);
        |        }
        |    }
        |}""".stripMargin),
    ("lists",
      """import java.util.ArrayList;
        |import java.util.List;
        |
        |class Main {
        |    public static void main(String[] args) {
        |        List<Integer> values = new ArrayList<>(List.of(3, 1, 2));
        |        values.add(4);
        |        int sum = 0;
        |        for (int i = 0; i <= values.size() - 1; i++) {
        |            sum = sum + values.get(i);
        |        }
        |        System.out.println(sum);
        |    }
        |}""".stripMargin),
    ("functions with results",
      """class Main {
        |    static int square(int x) {
        |        return x * x;
        |    }
        |
        |    static boolean isEven(int x) {
        |        return x % 2 == 0;
        |    }
        |
        |    public static void main(String[] args) {
        |        int result = square(4);
        |        if (isEven(result)) {
        |            System.out.println(result);
        |        }
        |    }
        |}""".stripMargin),
    ("turtle",
      """class Main {
        |    public static void main(String[] args) {
        |        for (int i = 0; i < 4; i++) {
        |            Turtle.forward(50);
        |            Turtle.right(90);
        |        }
        |    }
        |}""".stripMargin)
  )

  programs.foreach { (name, source) =>
    test(s"$name: a round trip through Snap keeps the normalized program") {
      // Snap reads some forms as their Snap meaning: a route through Snap may change the program once, and a second
      // pass must then change nothing.
      val start = through(written(source), SnapLanguage)
      assertEquals(normalized(through(start, SnapLanguage)), normalized(start), through(start, SnapLanguage))
    }
  }
}

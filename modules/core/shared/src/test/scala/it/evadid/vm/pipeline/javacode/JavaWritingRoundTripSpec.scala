package it.evadid.vm.pipeline.javacode

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.vm.pipeline.ControllerPipelines
import it.evadid.vm.pipeline.views.LayoutFreeProgram
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import munit.FunSuite

/** Writing Java: written text is a fixpoint (reading and writing it again changes nothing), and a round trip of written
  * text through another language gives the same normalized program ([[ControllerPipelines.java]]). Written
  * text is normalized beyond the patterns (names unified, `%` as the shared remainder), so a source's own text is
  * compared only after writing it once.
  */
class JavaWritingRoundTripSpec extends FunSuite {
  private def normalized(text: String): LayoutFreeProgram =
    ControllerPipelines.outcome(ControllerPipelines.java.comparable(it.evadid.vm.pipeline.javacode.JavaFrontend.single(text))).fold(error => fail(error.getMessage), identity)

  private def converted(state: ProgrammingState, language: ProgrammingLanguage): ProgrammingState = {
    val result = state.convertToLanguage(language)
    assert(!result.hasLostFunctionality, s"$language lost functionality: ${result.conversionInfo}\n$state")
    result.finalState.getOrElse(fail(s"no $language state for\n$state\n${result.conversionInfo}"))
  }

  private def written(text: String): String = converted(ProgrammingState.fromRaw(text, Java).toBeExpression, Java).toJavaStructured.toString

  private def through(text: String, language: ProgrammingLanguage): String =
    converted(converted(ProgrammingState.fromRaw(text, Java).toBeExpression, language).toBeExpression, Java).toJavaStructured.toString

  private val programs: Seq[(String, String, Seq[ProgrammingLanguage])] = Seq(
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
        |}""".stripMargin, Seq(Python, SnapLanguage)),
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
        |}""".stripMargin, Seq(Python, SnapLanguage)),
    ("objects",
      """class Counter {
        |    int value;
        |
        |    Counter(int initial) {
        |        this.value = initial;
        |    }
        |
        |    int next() {
        |        this.value = this.value + 1;
        |        return this.value;
        |    }
        |}
        |
        |class Main {
        |    public static void main(String[] args) {
        |        Counter counter = new Counter(3);
        |        System.out.println(counter.next());
        |    }
        |}""".stripMargin, Seq(Python)),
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
        |}""".stripMargin, Seq(Python, SnapLanguage)),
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
        |}""".stripMargin, Seq(Python, SnapLanguage)),
    ("turtle",
      """class Main {
        |    public static void main(String[] args) {
        |        for (int i = 0; i < 4; i++) {
        |            Turtle.forward(50);
        |            Turtle.right(90);
        |        }
        |    }
        |}""".stripMargin, Seq(Python, SnapLanguage))
  )

  programs.foreach { (name, source, languages) =>
    test(s"$name: written Java is a fixpoint") {
      val once = written(source)
      assertEquals(written(once), once)
    }
    languages.foreach { language =>
      test(s"$name: a round trip through $language keeps the normalized program") {
        val once = written(source)
        // Snap reads some forms as their Snap meaning (division as IEEE division, `WorkbookMath.divide`): a route
        // through Snap may change the program once, and a second pass must then change nothing.
        val start = if language == SnapLanguage then through(once, language) else once
        assertEquals(normalized(through(start, language)), normalized(start), through(start, language))
      }
    }
  }
}

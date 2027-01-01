package it.evadid.workbook.content.wip

import it.evadid.core.datastructures.language.AppLanguage.{Danish, English, German, Java, Python}
import it.evadid.core.datastructures.language.{LanguageConfig, LanguageMapContentId}
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.state.ProgrammingState
import it.evadid.vm.types.StringLiteral
import it.evadid.workbook.abstractions.{ElementId, WorkbookElement, WorkbookId}
import it.evadid.workbook.content.{SharedHeadings, WorkbookFactory}
import it.evadid.workbook.elements.display.{ContentDisplay, LabeledWorkbookElement}
import it.evadid.workbook.elements.display.LabeledWorkbookElement.{HintLabel, TaskLabel, TermLabel}
import it.evadid.workbook.elements.structure.{ExerciseContainer, Workbook, WorkbookSection}
import it.evadid.workbook.interactions.programming.{ExercisePreviews, ProgrammingEditorConfig, ProgrammingExercise, ProgrammingExerciseStage, ProgrammingGraders}
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.ProgrammingUnitTestGrader
import it.evadid.workbook.interactions.slideshow.Slideshow
import it.evadid.workbook.session.user.User

/** Programming exercises of the University of Würzburg's former submission system PABS, each a section with one program
  * that grows in stages ([programming exercise stages](docs/architecture/programming-exercise-stages.md)). Every
  * program can be written in Java or Python: the texts name a function as the chosen language spells it (`maxPosition`,
  * `max_position`), the tests by its Python name.
  */
case class CreateJppWorkbook() extends WorkbookFactory {
  import CreateJppWorkbook.*

  override val workbookId: WorkbookId = WorkbookId("workbookJpp")

  override val languages: LanguageConfig =
    LanguageConfig(List(German, English, Danish), Some(German), javaOrPython.allowedLanguages, Some(Java))

  override def createWorkbook: Workbook = workbook(key("title"), introduction +: programs.map(_.section), User.AndreGreubel)

  private def introduction: WorkbookSection = WorkbookSection.titled(ElementId("jpp-introduction"), key("introTitle"), List(
    ExerciseContainer.text(ElementId("jpp-introduction-text"), key("welcomeTitle"), key("introText"))))
}

object CreateJppWorkbook {
  private val key = LanguageMapContentId.inGroup("jppWorkbook")

  private val javaOrPython: ProgrammingEditorConfig =
    ProgrammingEditorConfig(allowedLanguages = Seq(Java, Python), allowedDependencies = Seq(KnownDependencies.system))

  /** One task of a section, a stage of its program checked by `tests` and those of the tasks before it. What to do is
    * `…Task`, per programming language where it names a function. What it may have besides: `before`, what a box
    * before the task, headed `…BeforeTitle`, explains for it; `description`, how it works exactly (`…Description`);
    * `example` (`…Example`); `alreadyGiven`, what is already complete (`…Given`). Its hint cards: `hint`, an idea (`…Hint`);
    * `syntax`, how to write it in the chosen language (`…Syntax`).
    */
  private final case class Task(name: String, tests: Seq[ProgrammingUnitTestGrader], before: Seq[WorkbookElement] = Nil,
      description: Boolean = false, example: Boolean = false, alreadyGiven: Boolean = false, hint: Boolean = false, syntax: Boolean = false)

  /** The language map's entry `name` in a box of its own or among others: a text or a picture. */
  private def shown(name: String): WorkbookElement = ContentDisplay.text(ElementId(s"jpp-$name"), key(name))

  /** The pictures `<name>1` to `<name><count>` to step through (drawn by `tools/dev/jpp-slides.py`). */
  private def slides(name: String, count: Int): WorkbookElement =
    Slideshow(ElementId(s"jpp-$name"), (1 to count).map(number => ContentDisplay.text(ElementId(s"jpp-$name$number"), key(s"$name$number"))))

  /** A section with the one program its tasks build, from `start` on, after a box of `intro`. Its texts are the
    * language map's entries starting with `name`: `listsTitle` and each task's, `listsSumTitle` and `listsSumTask`.
    */
  private[content] final case class Program private[CreateJppWorkbook] (name: String, intro: Seq[WorkbookElement], start: String, private val tasks: Seq[Task],
      introTitle: LanguageMapContentId = SharedHeadings.overview) {
    private def id(part: String) = ElementId(s"jpp-$name-$part")

    private def text(part: String) = key(name + part.capitalize)

    private def hintCards(task: Task): Seq[LanguageMapContentId] =
      Seq("Hint" -> task.hint, "Syntax" -> task.syntax).collect { case (part, true) => text(task.name + part) }

    private[content] lazy val exercise: ProgrammingExercise = {
      val console = Seq(ExercisePreviews.console)
      ProgrammingExercise(ElementId(s"program-jpp-$name"), ProgrammingState.fromRaw(start, Java), javaOrPython,
        ProgrammingGraders(tasks.flatMap(_.tests), stageHintCards = tasks.map(hintCards).filter(_.nonEmpty)), previews = ExercisePreviews.Listed(console, console))
    }

    def section: WorkbookSection = WorkbookSection.titled(ElementId(s"jpp-$name"), text("title"),
      ExerciseContainer(id("intro-box"), introTitle, intro) +: tasks.indices.flatMap(index => elements(tasks(index), tasks.take(index + 1).flatMap(_.tests))))

    private def elements(task: Task, tests: Seq[ProgrammingUnitTestGrader]): Seq[WorkbookElement] = {
      val stage = ProgrammingExerciseStage(id(s"${task.name}-stage"), exercise, text(s"${task.name}Task"), tests.map(_.testId),
        Seq((SharedHeadings.description, "Description", task.description), (SharedHeadings.alreadyGiven, "Given", task.alreadyGiven),
          (SharedHeadings.example, "Example", task.example)).collect {
          case (title, part, true) => ProgrammingExerciseStage.Detail(title, text(task.name + part))
        }, hintCards(task))
      val instruction = LabeledWorkbookElement.text(id(task.name), SharedHeadings.task, stage.instructionText, TaskLabel)
      val details = stage.details.map(detail => LabeledWorkbookElement.text(ElementId(s"jpp-${detail.text.entryKey}"), detail.title, detail.text,
        if detail.title == SharedHeadings.example then TermLabel else HintLabel))
      Option.when(task.before.nonEmpty)(ExerciseContainer(id(s"${task.name}-before-box"), text(s"${task.name}BeforeTitle"), task.before)).toSeq :+
        ExerciseContainer(id(s"${task.name}-box"), text(s"${task.name}Title"),
          (instruction +: details) :+ stage)
    }
  }

  /** The test `id` of the language map's description `test<Id>`, in the program's shared form. */
  private def test(id: String, code: String): ProgrammingUnitTestGrader =
    ProgrammingUnitTestGrader(s"jpp-$id", code, publicDescription = Some(key(s"test${id.split('-').map(_.capitalize).mkString}")), sharedProgram = true)

  /** A test that `function` returns each case's second value for its arguments, both as Python writes them. */
  private def returns(id: String, function: String, cases: (String, String)*): ProgrammingUnitTestGrader =
    test(id, s"assert [run_function(\"$function\", arguments)[\"value\"] for arguments in " +
      s"[${cases.map(_._1).mkString(", ")}]] == [${cases.map(_._2).mkString(", ")}]")

  /** A test that the program given `lines` shows `output`. Spaces and line ends do not count, so a prompt may also be the
    * one of reading the line.
    */
  private def dialog(id: String, lines: Seq[String], output: String): ProgrammingUnitTestGrader =
    test(id, s"assert run_program(lines=[${lines.map(StringLiteral.quote).mkString(", ")}])[\"output\"].replace(\":\", \": \").split() == " +
      s"${StringLiteral.quote(output)}.split()")

  /** With lists and the class `Main`, as Java's writer writes them: the editor marks arrays and another class name as
    * written otherwise in every line.
    */
  private val listsStart: String =
    """import java.util.ArrayList;
      |import java.util.List;
      |
      |public class Main {
      |    public static int total(List<Integer> values) {
      |        return 0;
      |    }
      |
      |    public static double average(List<Integer> values) {
      |        return 0.0;
      |    }
      |
      |    public static int maxPosition(List<Integer> values) {
      |        return 0;
      |    }
      |
      |    public static int maximum(List<Integer> values) {
      |        return 0;
      |    }
      |
      |    public static int maxPositionUpTo(List<Integer> values, int end) {
      |        return 0;
      |    }
      |
      |    public static List<Integer> sortValues(List<Integer> values) {
      |        return values;
      |    }
      |
      |    public static void main(String[] args) {
      |        List<Integer> values = new ArrayList<>(List.of(5, 3, 4, 2, 7, 6));
      |        System.out.println(total(values));
      |    }
      |}
      |""".stripMargin

  private val lists = Program("lists", Seq(shown("listsIntro")), listsStart, Seq(
    Task("sum", Seq(
      returns("lists-total", "total", "[[4, 5, 3, 6, 2, 1]]" -> "21", "[[7]]" -> "7", "[[-4, 4, -1]]" -> "-1", "[[]]" -> "0"),
      returns("lists-average", "average", "[[4, 5, 3, 6, 2, 1]]" -> "3.5", "[[2, 3]]" -> "2.5", "[[-1, -2]]" -> "-1.5", "[[]]" -> "0")), description = true, example = true),
    Task("maximum", Seq(
      returns("lists-max-position", "max_position", "[[4, 5, 3, 6, 2, 1]]" -> "3", "[[9, 1]]" -> "0", "[[1, 9]]" -> "1", "[[3, 8, 8]]" -> "1"),
      returns("lists-maximum", "maximum", "[[4, 5, 3, 6, 2, 1]]" -> "6", "[[-4, -2, -9]]" -> "-2")), description = true, example = true),
    Task("range", Seq(returns("lists-max-position-up-to", "max_position_up_to",
      "[[4, 5, 3, 6, 2, 1], 2]" -> "1", "[[4, 5, 3, 6, 2, 1], 3]" -> "3", "[[4, 5, 3, 6, 2, 1], 0]" -> "0")), description = true, example = true),
    Task("sort", Seq(
      returns("lists-sort", "sort_values", "[[4, 5, 3, 6, 2, 1]]" -> "[1, 2, 3, 4, 5, 6]", "[[5, 3, 4, 2, 7, 9]]" -> "[2, 3, 4, 5, 7, 9]"),
      returns("lists-sort-special", "sort_values", "[[]]" -> "[]", "[[3]]" -> "[3]", "[[2, 1, 2]]" -> "[1, 2, 2]", "[[0, -5, 3]]" -> "[-5, 0, 3]")), before = Seq(shown("listsSortBefore"), slides("listsSortBeforeSlide", 5)), description = true, example = true, hint = true)))

  /** The table is given, so that the tasks are about using it. */
  private val morseStart: String =
    """import java.util.ArrayList;
      |import java.util.LinkedHashMap;
      |import java.util.List;
      |import java.util.Map;
      |
      |public class Main {
      |    public static Map<String, String> table() {
      |        String characters = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789.?@";
      |        List<String> codes = WorkbookHelper.split(".- -... -.-. -.. . ..-. --. .... .. .--- -.- .-.. -- -. --- .--. --.- .-. ... - ..- ...- .-- -..- -.-- --.. ----- .---- ..--- ...-- ....- ..... -.... --... ---.. ----. .-.-.- ..--.. .--.-.", " ");
      |        Map<String, String> result = new LinkedHashMap<>();
      |        for (int i = 0; i < codes.size(); i++) {
      |            result.put(String.valueOf(characters.charAt(i)), codes.get(i));
      |        }
      |        return result;
      |    }
      |
      |    public static String morseCode(String character) {
      |        return "";
      |    }
      |
      |    public static String characterOf(String code) {
      |        return "$";
      |    }
      |
      |    public static String encodeWord(String word) {
      |        return "";
      |    }
      |
      |    public static String encode(String text) {
      |        return "";
      |    }
      |
      |    public static String decode(String text) {
      |        return "";
      |    }
      |
      |    public static void main(String[] args) {
      |        System.out.println(encode("SOS"));
      |    }
      |}
      |""".stripMargin

  private val morse = Program("morse", Seq(shown("morseIntro")), morseStart, Seq(
    Task("letter", Seq(
      returns("morse-code", "morse_code", "['A']" -> "'.-'", "['S']" -> "'...'", "['7']" -> "'--...'", "['@']" -> "'.--.-.'"),
      returns("morse-code-special", "morse_code", "['q']" -> "'--.-'", "['z']" -> "'--..'", "['#']" -> "''", "[' ']" -> "''")), description = true, alreadyGiven = true, example = true, syntax = true),
    Task("word", Seq(returns("morse-word", "encode_word",
      "['SOS']" -> "'... --- ...'",
      "['Wort']" -> "'.-- --- .-. -'",
      "['A']" -> "'.-'",
      "['a#b']" -> "'.- -...'",
      "['']" -> "''")), description = true, example = true, hint = true, syntax = true),
    Task("text", Seq(returns("morse-text", "encode",
      "['SOS']" -> "'... --- ...'",
      "['Java macht Spass.']" -> "'.--- .- ...- .-   -- .- -.-. .... -   ... .--. .- ... ... .-.-.-'",
      "['Wo bist du?']" -> "'.-- ---   -... .. ... -   -.. ..- ..--..'")), description = true, example = true, syntax = true),
    Task("reverse", Seq(returns("morse-character", "character_of", "['.-']" -> "'A'", "['...']" -> "'S'", "['----.']" -> "'9'", "['......']" -> "'$'")), description = true, example = true, hint = true, syntax = true),
    Task("decode", Seq(returns("morse-decode", "decode",
      "['... --- ...']" -> "'SOS'",
      "['.--- .- ...- .-   -- .- -.-. .... -   ... .--. .- ... ... .-.-.-']" -> "'JAVA MACHT SPASS.'",
      "['.- ...... -...']" -> "'A$B'")), description = true, example = true)), introTitle = key("morseTitle"))

  private val isbnStart: String =
    """import java.util.List;
      |
      |public class Main {
      |    public static int weightedSum(String digits) {
      |        return 0;
      |    }
      |
      |    public static boolean onlyDigits(String text) {
      |        return false;
      |    }
      |
      |    public static boolean validBlocks(List<String> blocks) {
      |        return false;
      |    }
      |
      |    public static String checkIsbn(String text) {
      |        return "";
      |    }
      |
      |    public static void main(String[] args) {
      |        System.out.println(checkIsbn("9783897214774"));
      |    }
      |}
      |""".stripMargin

  private val isbn = Program("isbn", Seq(shown("isbnIntro"), shown("isbnIntroImage"), shown("isbnIntroEnd")), isbnStart, Seq(
    Task("sum", Seq(
      returns("isbn-only-digits", "only_digits", "['0123456789']" -> "True", "['97838972147X4']" -> "False", "['12 3']" -> "False", "['-5']" -> "False"),
      returns("isbn-weighted-sum", "weighted_sum", "['123']" -> "10", "['9783897214774']" -> "140", "['9780321525659']" -> "110")), description = true, example = true, hint = true, syntax = true),
    Task("plain", Seq(
      returns("isbn-plain", "check_isbn", "['9783897214774']" -> "'valid'", "['9780321525659']" -> "'valid'"),
      returns("isbn-plain-wrong", "check_isbn", "['978']" -> "'invalid length'", "['97838972147741']" -> "'invalid length'", "['978389721477X']" -> "'invalid character'",
        "['9783897214775']" -> "'invalid checksum'", "['9783987214774']" -> "'invalid checksum'")), description = true, example = true),
    Task("prefix", Seq(
      returns("isbn-prefix", "check_isbn", "['ISBN 9783897214774']" -> "'valid'", "['ISBN 9783897214775']" -> "'invalid checksum'"),
      returns("isbn-prefix-wrong", "check_isbn", "['ISBX 9783897214774']" -> "'invalid prefix'", "['isbn 9783897214774']" -> "'invalid prefix'", "['ISBN-9783897214774']" -> "'invalid prefix'")), description = true, example = true, syntax = true),
    Task("blocks", Seq(
      returns("isbn-blocks", "check_isbn", "['978-3-89721-477-4']" -> "'valid'", "['978 3 89721 477 4']" -> "'valid'", "['ISBN 978 0 321 52565 9']" -> "'valid'",
        "['ISBN 978-0-19-861425-8']" -> "'valid'", "['ISBN 979-3-89721-497-4']" -> "'invalid checksum'"),
      returns("isbn-blocks-wrong", "check_isbn", "['12345678901234560']" -> "'invalid delimiter'", "['978-3-897-2-5']" -> "'invalid delimiter'",
        "['978-3-89721 477-4']" -> "'invalid delimiter'", "['97-83-89721-477-4']" -> "'invalid delimiter'", "['978-3-89721-47-74']" -> "'invalid delimiter'",
        "['978--389721-477-4']" -> "'invalid delimiter'", "['ISBN 97 83 89721 477 4']" -> "'invalid delimiter'")), before = Seq(shown("isbnBlocksBefore")), description = true, example = true, hint = true, syntax = true),
    Task("dialog", Seq(dialog("isbn-dialog", Seq("978-3-89721-477-4", "9783897214775", "exit"),
      "Please insert ISBN: valid Please insert ISBN: invalid checksum Please insert ISBN:")), description = true, example = true, hint = true, syntax = true)))

  private val rpnStart: String =
    """import java.util.ArrayList;
      |import java.util.List;
      |
      |class Stack {
      |    public List<Double> numbers;
      |
      |    public Stack() {
      |        this.numbers = new ArrayList<>();
      |    }
      |
      |    public void push(double number) {
      |    }
      |
      |    public String text() {
      |        return "()";
      |    }
      |
      |    public int size() {
      |        return 0;
      |    }
      |
      |    public double top() {
      |        return 0.0;
      |    }
      |
      |    public double pop() {
      |        return 0.0;
      |    }
      |
      |    public void clear() {
      |    }
      |}
      |
      |public class Main {
      |    public static boolean isNumber(String text) {
      |        return false;
      |    }
      |
      |    public static String calculate(Stack stack, String command) {
      |        if (isNumber(command)) {
      |            stack.push(Double.parseDouble(command));
      |        } else {
      |            return "Invalid input!";
      |        }
      |        return "";
      |    }
      |
      |    public static void main(String[] args) {
      |        Stack stack = new Stack();
      |        System.out.println(stack.text());
      |        String command = WorkbookHelper.readLine("");
      |        while (!command.equals("exit")) {
      |            String message = calculate(stack, command);
      |            if (!message.equals("")) {
      |                System.out.println(message);
      |            }
      |            System.out.println(stack.text());
      |            command = WorkbookHelper.readLine("");
      |        }
      |    }
      |}
      |""".stripMargin

  /** The stack is a class of its own, observed through the program's dialog: it is given and shows the stack after every
    * input.
    */
  private val rpn = Program("rpn", Seq(shown("rpnIntro"), slides("rpnIntroSlide", 5), shown("rpnIntroEnd")), rpnStart, Seq(
    Task("number", Seq(
      returns("rpn-is-number", "is_number", "['7']" -> "True", "['120']" -> "True", "['2.5']" -> "True", "['-3']" -> "True", "['-0.25']" -> "True"),
      returns("rpn-is-number-wrong", "is_number", "['abc']" -> "False", "['+']" -> "False", "['-']" -> "False", "['2.']" -> "False", "['.5']" -> "False", "['1.2.3']" -> "False", "['4a']" -> "False", "['--3']" -> "False")), description = true, example = true, hint = true, syntax = true),
    Task("push", Seq(
      dialog("rpn-push", Seq("3", "4.5", "-2", "exit"),
        "() (3.0) (4.5, 3.0) (-2.0, 4.5, 3.0)")), before = Seq(shown("rpnPushBefore")), description = true, example = true, hint = true, syntax = true),
    Task("pop", Seq(
      dialog("rpn-pop", Seq("3", "4", "pop", "5", "pop", "pop", "exit"),
        "() (3.0) (4.0, 3.0) (3.0) (5.0, 3.0) (3.0) ()"),
      dialog("rpn-clear", Seq("3", "4", "5", "clear", "6", "exit"),
        "() (3.0) (4.0, 3.0) (5.0, 4.0, 3.0) () (6.0)"),
      dialog("rpn-pop-empty", Seq("pop", "1", "exit"),
        "() Too few numbers! () (1.0)")), description = true, example = true, hint = true, syntax = true),
    Task("calculate", Seq(
      dialog("rpn-calculate", Seq("3", "4", "+", "5", "-", "2.5", "*", "exit"),
        "() (3.0) (4.0, 3.0) (7.0) (5.0, 7.0) (2.0) (2.5, 2.0) (5.0)"),
      dialog("rpn-calculate-few", Seq("+", "3", "-", "*", "exit"),
        "() Too few numbers! () (3.0) Too few numbers! (3.0) Too few numbers! (3.0)")), description = true, example = true, hint = true),
    Task("divide", Seq(
      dialog("rpn-divide", Seq("3", "4", "+", "2", "/", "exit"),
        "() (3.0) (4.0, 3.0) (7.0) (2.0, 7.0) (3.5)"),
      dialog("rpn-square-root", Seq("9", "sqrt", "-4", "sqrt", "exit"),
        "() (9.0) (3.0) (-4.0, 3.0) Number is negative! (-4.0, 3.0)"),
      dialog("rpn-divide-wrong", Seq("sqrt", "5", "/", "0", "/", "exit"),
        "() Too few numbers! () (5.0) Too few numbers! (5.0) (0.0, 5.0) Division by zero! (0.0, 5.0)")), description = true, example = true, syntax = true)))

  private val lifeStart: String =
    """import java.util.ArrayList;
      |import java.util.List;
      |
      |public class Main {
      |    public static boolean consistsOf(String text, String allowed) {
      |        for (String character : WorkbookHelper.characters(text)) {
      |            if (!allowed.contains(character)) {
      |                return false;
      |            }
      |        }
      |        return !text.equals("");
      |    }
      |
      |    public static String worldText(List<List<Integer>> world) {
      |        return "";
      |    }
      |
      |    public static int countNeighbours(List<List<Integer>> world, int row, int column) {
      |        return 0;
      |    }
      |
      |    public static List<List<Integer>> nextGeneration(List<List<Integer>> world) {
      |        return world;
      |    }
      |
      |    public static List<List<Integer>> readWorld(String text) {
      |        return new ArrayList<>();
      |    }
      |
      |    public static void main(String[] args) {
      |        List<List<Integer>> world = new ArrayList<>(List.of(new ArrayList<>(List.of(0, 1, 0)), new ArrayList<>(List.of(0, 0, 1)), new ArrayList<>(List.of(1, 1, 1))));
      |        System.out.println(worldText(world));
      |    }
      |}
      |""".stripMargin

  private val life = Program("life", Seq(shown("lifeIntro"), slides("lifeIntroSlide", 5), shown("lifeIntroEnd")), lifeStart, Seq(
    Task("show", Seq(returns("life-world-text", "world_text",
      "[[[0, 0, 1], [1, 0, 1], [1, 0, 0]]]" -> "'--o\\no-o\\no--\\n'",
      "[[[1]]]" -> "'o\\n'",
      "[[[0, 0], [1, 1], [0, 1]]]" -> "'--\\noo\\n-o\\n'")), description = true, example = true),
    Task("neighbours", Seq(
      returns("life-neighbours", "count_neighbours",
        "[[[0, 1, 0, 0], [0, 0, 1, 0], [1, 1, 1, 0], [0, 0, 0, 0]], 1, 1]" -> "5",
        "[[[0, 1, 0, 0], [0, 0, 1, 0], [1, 1, 1, 0], [0, 0, 0, 0]], 1, 2]" -> "3",
        "[[[0, 1, 0, 0], [0, 0, 1, 0], [1, 1, 1, 0], [0, 0, 0, 0]], 2, 1]" -> "3",
        "[[[1, 1, 1], [1, 1, 1], [1, 1, 1]], 1, 1]" -> "8",
        "[[[0, 1, 0], [0, 1, 0], [0, 1, 0]], 1, 1]" -> "2"),
      returns("life-neighbours-edge", "count_neighbours",
        "[[[0, 1, 0, 0], [0, 0, 1, 0], [1, 1, 1, 0], [0, 0, 0, 0]], 0, 0]" -> "1",
        "[[[0, 1, 0, 0], [0, 0, 1, 0], [1, 1, 1, 0], [0, 0, 0, 0]], 0, 3]" -> "1",
        "[[[0, 1, 0, 0], [0, 0, 1, 0], [1, 1, 1, 0], [0, 0, 0, 0]], 3, 1]" -> "3",
        "[[[1, 1, 1], [1, 1, 1], [1, 1, 1]], 0, 1]" -> "5",
        "[[[1, 1, 1], [1, 1, 1], [1, 1, 1]], 2, 2]" -> "3",
        "[[[1]], 0, 0]" -> "0")), description = true, example = true, hint = true, syntax = true),
    Task("next", Seq(returns("life-next-generation", "next_generation",
      "[[[0, 1, 0], [0, 1, 0], [0, 1, 0]]]" -> "[[0, 0, 0], [1, 1, 1], [0, 0, 0]]",
      "[[[0, 1, 0, 0], [0, 0, 1, 0], [1, 1, 1, 0], [0, 0, 0, 0]]]" -> "[[0, 0, 0, 0], [1, 0, 1, 0], [0, 1, 1, 0], [0, 1, 0, 0]]",
      "[[[1, 1, 1], [1, 1, 1], [1, 1, 1]]]" -> "[[1, 0, 1], [0, 0, 0], [1, 0, 1]]",
      "[[[1, 1], [1, 0]]]" -> "[[1, 1], [1, 1]]",
      "[[[1]]]" -> "[[0]]")), description = true, example = true, hint = true),
    Task("read", Seq(
      returns("life-read-world", "read_world",
        "['2-3-010-110']" -> "[[0, 1, 0], [1, 1, 0]]",
        "['1-1-0']" -> "[[0]]",
        "['3-2-00-11-01']" -> "[[0, 0], [1, 1], [0, 1]]"),
      returns("life-read-world-wrong", "read_world",
        "['2-3-010']" -> "[]",
        "['2-3-010-11']" -> "[]",
        "['2-3-010-112']" -> "[]",
        "['a-3-010']" -> "[]",
        "['2-x-010-110']" -> "[]",
        "['hello']" -> "[]",
        "['']" -> "[]")), description = true, alreadyGiven = true, example = true, hint = true, syntax = true),
    Task("dialog", Seq(dialog("life-dialog", Seq("3-3-010-010-01", "3-3-010-010-010", "4a", "2"),
      "Please enter a game world: Invalid input. Please try again. How many generations? Invalid input. Please try again. " +
        "0: -o- -o- -o- 1: --- ooo --- 2: -o- -o- -o-")), description = true, example = true, hint = true)))

  private val cardStart: String =
    """public class Main {
      |    public static boolean consistsOf(String text, String allowed) {
      |        for (String character : WorkbookHelper.characters(text)) {
      |            if (!allowed.contains(character)) {
      |                return false;
      |            }
      |        }
      |        return !text.equals("");
      |    }
      |
      |    public static int checksum(String digits) {
      |        return 0;
      |    }
      |
      |    public static boolean checkBlock(String block) {
      |        return false;
      |    }
      |
      |    public static String withoutFiller(String text) {
      |        return text;
      |    }
      |
      |    public static boolean validDataLine(String line) {
      |        return false;
      |    }
      |
      |    public static boolean validNameLine(String line) {
      |        return false;
      |    }
      |
      |    public static String checkCard(String nameLine, String dataLine) {
      |        return "";
      |    }
      |
      |    public static void main(String[] args) {
      |        System.out.println(checksum("324014113"));
      |    }
      |}
      |""".stripMargin

  private val card = Program("card", Seq(shown("cardIntro"), shown("cardIntroImage"), shown("cardIntroEnd")), cardStart, Seq(
    Task("checksum", Seq(
      returns("card-checksum", "checksum",
        "['1']" -> "7",
        "['12']" -> "3",
        "['324014113']" -> "1",
        "['590526']" -> "9",
        "['070503']" -> "9",
        "['99999']" -> "9"),
      returns("card-check-block", "check_block",
        "['3240141131']" -> "True",
        "['5905269']" -> "True",
        "['17']" -> "True",
        "['5905268']" -> "False",
        "['18']" -> "False")), before = Seq(shown("cardChecksumBefore")), description = true, example = true, hint = true),
    Task("data", Seq(
      returns("card-without-filler", "without_filler",
        "['D<<']" -> "'D'",
        "['HANS<PETER<<<']" -> "'HANS<PETER'",
        "['ABC']" -> "'ABC'",
        "['<<<']" -> "''"),
      returns("card-data-line", "valid_data_line",
        "['3240141131D<<5905269<0705039<<<<<<<0']" -> "True",
        "['1200000782TUR8302113<1412303<<<<<<<4']" -> "True",
        "['5555000011PL<0102292<3110016<<<<<<<8']" -> "True"),
      returns("card-data-line-wrong", "valid_data_line",
        "['3240141131D<<5905269<0705039<<<<<<<0<']" -> "False",
        "['3240141131D<<5905269<0705039<<<<<<<']" -> "False",
        "['3240141131<<<5905269<0705039<<<<<<<0']" -> "False",
        "['3240141131D<E5905269<0705039<<<<<<<0']" -> "False",
        "['324A141131D<<5905269<0705039<<<<<<<0']" -> "False",
        "['3240141131D<<590526900705039<<<<<<<0']" -> "False",
        "['3240141131D<<5905269<0705039<<1<<<<0']" -> "False",
        "['3240141131D<<5905269<0705039<<<<<<<<']" -> "False")), before = Seq(shown("cardDataBefore")), description = true, alreadyGiven = true, example = true, hint = true, syntax = true),
    Task("name", Seq(
      returns("card-name-line", "valid_name_line",
        "['IDD<<MUSTERMANN<<HEINZ<<<<<<<<<<<<<<']" -> "True",
        "['IDD<<TEST<<PERSON<MIT<VIELEN<NAMEN<<']" -> "True",
        "['IDD<<K<<N<<<<<<<<<<<<<<<<<<<<<<<<<<<']" -> "True",
        "['IDD<<VON<DER<LINDEN<<EVA<<<<<<<<<<<<']" -> "True"),
      returns("card-name-line-wrong", "valid_name_line",
        "['IDD<<MUSTERMANN<<HEINZ<<<<<<<<<<<<<<<']" -> "False",
        "['IDD<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<']" -> "False",
        "['IDD<<MUSTERMANN<<<<<<<<<<<<<<<<<<<<<']" -> "False",
        "['IDD<<<<HEINZ<<<<<<<<<<<<<<<<<<<<<<<<']" -> "False",
        "['IDD<<MUSTERMANN<HEINZ<<<<<<<<<<<<<<<']" -> "False",
        "['IDD<<MUSTERMANN<<HEINZ<<MAX<<<<<<<<<']" -> "False",
        "['IDD<<<MUSTERMANN<<HEINZ<<<<<<<<<<<<<']" -> "False",
        "['IDD<<Mustermann<<Heinz<<<<<<<<<<<<<<']" -> "False",
        "['IDF<<MUSTERMANN<<HEINZ<<<<<<<<<<<<<<']" -> "False")), before = Seq(shown("cardNameBefore")), description = true, example = true, hint = true),
    Task("card", Seq(
      returns("card-check", "check_card",
        "['IDD<<MUSTERMANN<<HEINZ<<<<<<<<<<<<<<', '3240141131D<<5905269<0705039<<<<<<<0']" -> "'VALID'",
        "['IDD<<K<<N<<<<<<<<<<<<<<<<<<<<<<<<<<<', '1200000782TUR8302113<1412303<<<<<<<4']" -> "'VALID'"),
      returns("card-check-format", "check_card",
        "['IDD<<MUSTERMANN<<HEINZ<<<<<<<<<<<<<<', '3250141131D<<5905269<0705039<<<<<<<0<']" -> "'INVALID_FORMAT'",
        "['IDD<<MUSTERMANN<<<<<<<<<<<<<<<<<<<<<', '3240141131D<<5905269<0705039<<<<<<<0']" -> "'INVALID_FORMAT'",
        "['3240141131D<<5905269<0705039<<<<<<<0', 'IDD<<MUSTERMANN<<HEINZ<<<<<<<<<<<<<<']" -> "'INVALID_FORMAT'"),
      returns("card-check-checksum", "check_card",
        "['IDD<<MUSTERMANN<<HEINZ<<<<<<<<<<<<<<', '3250141131D<<5905269<0705039<<<<<<<0']" -> "'INVALID_CHECKSUM'",
        "['IDD<<MUSTERMANN<<HEINZ<<<<<<<<<<<<<<', '3240141131D<<5005269<0705039<<<<<<<0']" -> "'INVALID_CHECKSUM'",
        "['IDD<<MUSTERMANN<<HEINZ<<<<<<<<<<<<<<', '3240141131D<<5905269<0805039<<<<<<<0']" -> "'INVALID_CHECKSUM'",
        "['IDD<<MUSTERMANN<<HEINZ<<<<<<<<<<<<<<', '3240141131D<<5905269<0705039<<<<<<<1']" -> "'INVALID_CHECKSUM'")), description = true, example = true, hint = true),
    Task("dialog", Seq(
      dialog("card-dialog", Seq("IDD<<MUSTERMANN<<HEINZ<<<<<<<<<<<<<<", "3240141131D<<5905269<0705039<<<<<<<0"), "Name line: Data line: VALID"),
      dialog("card-dialog-wrong", Seq("IDD<<MUSTERMANN<<HEINZ<<<<<<<<<<<<<<", "3250141131D<<5905269<0705039<<<<<<<0"), "Name line: Data line: INVALID_CHECKSUM")), description = true)))

  /** The sections' programs, in the workbook's order. */
  private[content] val programs: Seq[Program] = Seq(lists, morse, isbn, rpn, life, card)
}

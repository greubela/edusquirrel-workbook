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

  override def createWorkbook: Workbook = workbook(key("title"), Seq(introduction, lists, morse, isbn, rpn, life, card), User.AndreGreubel)

  private def introduction: WorkbookSection = WorkbookSection.titled(ElementId("jpp-introduction"), key("introTitle"), List(
    ExerciseContainer.text(ElementId("jpp-introduction-text"), key("welcomeTitle"), key("introText"))))
}

object CreateJppWorkbook {
  private val key = LanguageMapContentId.inGroup("jppWorkbook")

  private val javaOrPython: ProgrammingEditorConfig =
    ProgrammingEditorConfig(allowedLanguages = Seq(Java, Python), allowedDependencies = Seq(KnownDependencies.system))

  /** The language map's entry `name` in a box of its own or among others: a text or a picture. */
  private def shown(name: String): WorkbookElement = ContentDisplay.text(ElementId(s"jpp-$name"), key(name))

  /** The pictures `<name>1` to `<name><count>` to step through (drawn by `tools/dev/jpp-slides.py`). */
  private def slides(name: String, count: Int): WorkbookElement =
    Slideshow(ElementId(s"jpp-$name"), (1 to count).map(number => ContentDisplay.text(ElementId(s"jpp-$name$number"), key(s"$name$number"))))

  /** How the function of a task works exactly, what the program already contains and an example: texts of a task under
    * their heading ([[taskContainer]]).
    */
  private def description(name: String) = ProgrammingExerciseStage.Detail(SharedHeadings.description, key(name))
  private def alreadyGiven(name: String) = ProgrammingExerciseStage.Detail(SharedHeadings.alreadyGiven, key(name))
  private def example(name: String) = ProgrammingExerciseStage.Detail(SharedHeadings.example, key(name))

  /** The one program of a section, which its tasks continue, with the tests and the hint cards of all its tasks. */
  private def sharedProgram(id: String, start: String, tests: Seq[ProgrammingUnitTestGrader], hints: Seq[Seq[LanguageMapContentId]]): ProgrammingExercise = {
    val console = Seq(ExercisePreviews.console)
    ProgrammingExercise(ElementId(id), ProgrammingState.fromRaw(start, Java), javaOrPython,
      ProgrammingGraders(tests, stageHintCards = hints), previews = ExercisePreviews.Listed(console, console))
  }

  /** A box (`<id>-box`) with a `task`, its `details` and the stage of `program` (`<id>-stage`) that is solved once `tests`
    * pass. The editor shows the same texts as the box.
    */
  private def taskContainer(id: String, title: String, task: String, details: Seq[ProgrammingExerciseStage.Detail],
      program: ProgrammingExercise, tests: Seq[ProgrammingUnitTestGrader], hints: Seq[LanguageMapContentId] = Nil): ExerciseContainer = {
    val instruction = LabeledWorkbookElement.text(ElementId(id), SharedHeadings.task, key(task), TaskLabel)
    val texts = details.map(detail => LabeledWorkbookElement.text(ElementId(s"jpp-${detail.text.entryKey}"), detail.title, detail.text,
      if detail.title == SharedHeadings.example then TermLabel else HintLabel))
    ExerciseContainer(ElementId(id + "-box"), key(title), (instruction +: texts) :+
      ProgrammingExerciseStage(ElementId(id + "-stage"), program, key(task), tests.map(_.testId), details, hints))
  }

  /** The test `id` with the text `description`, in the program's shared form. */
  private def test(id: String, description: String, code: String): ProgrammingUnitTestGrader =
    ProgrammingUnitTestGrader(s"jpp-$id", code, publicDescription = Some(key(description)), sharedProgram = true)

  /** A test that `function` returns each case's second value for its arguments, both as Python writes them. */
  private def returns(id: String, description: String, function: String, cases: (String, String)*): ProgrammingUnitTestGrader =
    test(id, description, s"assert [run_function(\"$function\", arguments)[\"value\"] for arguments in " +
      s"[${cases.map(_._1).mkString(", ")}]] == [${cases.map(_._2).mkString(", ")}]")

  /** A test that the program given `lines` shows `output`. Spaces and line ends do not count, so a prompt may also be the
    * one of reading the line.
    */
  private def dialog(id: String, description: String, lines: Seq[String], output: String): ProgrammingUnitTestGrader =
    test(id, description, s"assert run_program(lines=[${lines.map(StringLiteral.quote).mkString(", ")}])[\"output\"].replace(\":\", \": \").split() == " +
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

  private def lists: WorkbookSection = {
    val sumTests = Seq(
      returns("lists-total", "testListsTotal", "total", "[[4, 5, 3, 6, 2, 1]]" -> "21", "[[7]]" -> "7", "[[-4, 4, -1]]" -> "-1", "[[]]" -> "0"),
      returns("lists-average", "testListsAverage", "average", "[[4, 5, 3, 6, 2, 1]]" -> "3.5", "[[2, 3]]" -> "2.5", "[[-1, -2]]" -> "-1.5", "[[]]" -> "0"))
    val maximumTests = Seq(
      returns("lists-max-position", "testListsMaxPosition", "max_position", "[[4, 5, 3, 6, 2, 1]]" -> "3", "[[9, 1]]" -> "0", "[[1, 9]]" -> "1", "[[3, 8, 8]]" -> "1"),
      returns("lists-maximum", "testListsMaximum", "maximum", "[[4, 5, 3, 6, 2, 1]]" -> "6", "[[-4, -2, -9]]" -> "-2"))
    val rangeTests = Seq(
      returns("lists-max-position-up-to", "testListsMaxPositionUpTo", "max_position_up_to",
        "[[4, 5, 3, 6, 2, 1], 2]" -> "1", "[[4, 5, 3, 6, 2, 1], 3]" -> "3", "[[4, 5, 3, 6, 2, 1], 0]" -> "0"))
    val sortTests = Seq(
      returns("lists-sort", "testListsSort", "sort_values", "[[4, 5, 3, 6, 2, 1]]" -> "[1, 2, 3, 4, 5, 6]", "[[5, 3, 4, 2, 7, 9]]" -> "[2, 3, 4, 5, 7, 9]"),
      returns("lists-sort-special", "testListsSortSpecial", "sort_values", "[[]]" -> "[]", "[[3]]" -> "[3]", "[[2, 1, 2]]" -> "[1, 2, 2]", "[[0, -5, 3]]" -> "[-5, 0, 3]"))
    val sortHints = Seq(key("listsSortHint"))
    val program = sharedProgram("program-jpp-lists", listsStart, sumTests ++ maximumTests ++ rangeTests ++ sortTests,
      Seq(sortHints))
    WorkbookSection.titled(ElementId("jpp-lists"), key("listsTitle"), List(
      ExerciseContainer(ElementId("jpp-lists-intro-box"), SharedHeadings.overview, Seq(shown("listsIntro"))),
      taskContainer("jpp-lists-sum", "listsSumTitle", "listsSumTask", Seq(description("listsSumDescription"), example("listsSumExample")),
        program, sumTests),
      taskContainer("jpp-lists-maximum", "listsMaximumTitle", "listsMaximumTask", Seq(description("listsMaximumDescription"), example("listsMaximumExample")),
        program, sumTests ++ maximumTests),
      taskContainer("jpp-lists-range", "listsRangeTitle", "listsRangeTask", Seq(description("listsRangeDescription"), example("listsRangeExample")),
        program, sumTests ++ maximumTests ++ rangeTests),
      ExerciseContainer(ElementId("jpp-lists-sort-before-box"), key("listsSortBeforeTitle"), Seq(shown("listsSortBefore"), slides("listsSortBeforeSlide", 8))),
      taskContainer("jpp-lists-sort", "listsSortTitle", "listsSortTask", Seq(description("listsSortDescription"), example("listsSortExample")),
        program, sumTests ++ maximumTests ++ rangeTests ++ sortTests, sortHints)))
  }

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

  private def morse: WorkbookSection = {
    val letterTests = Seq(
      returns("morse-code", "testMorseCode", "morse_code", "['A']" -> "'.-'", "['S']" -> "'...'", "['7']" -> "'--...'", "['@']" -> "'.--.-.'"),
      returns("morse-code-special", "testMorseCodeSpecial", "morse_code", "['q']" -> "'--.-'", "['z']" -> "'--..'", "['#']" -> "''", "[' ']" -> "''"))
    val letterHints = Seq(key("morseLetterSyntax"))
    val wordTests = Seq(
      returns("morse-word", "testMorseWord", "encode_word",
        "['SOS']" -> "'... --- ...'",
        "['Wort']" -> "'.-- --- .-. -'",
        "['A']" -> "'.-'",
        "['a#b']" -> "'.- -...'",
        "['']" -> "''"))
    val wordHints = Seq(key("morseWordHint"), key("morseWordSyntax"))
    val textTests = Seq(
      returns("morse-text", "testMorseText", "encode",
        "['SOS']" -> "'... --- ...'",
        "['Java macht Spass.']" -> "'.--- .- ...- .-   -- .- -.-. .... -   ... .--. .- ... ... .-.-.-'",
        "['Wo bist du?']" -> "'.-- ---   -... .. ... -   -.. ..- ..--..'"))
    val textHints = Seq(key("morseTextSyntax"))
    val reverseTests = Seq(
      returns("morse-character", "testMorseCharacter", "character_of", "['.-']" -> "'A'", "['...']" -> "'S'", "['----.']" -> "'9'", "['......']" -> "'$'"))
    val reverseHints = Seq(key("morseReverseHint"), key("morseReverseSyntax"))
    val decodeTests = Seq(
      returns("morse-decode", "testMorseDecode", "decode",
        "['... --- ...']" -> "'SOS'",
        "['.--- .- ...- .-   -- .- -.-. .... -   ... .--. .- ... ... .-.-.-']" -> "'JAVA MACHT SPASS.'",
        "['.- ...... -...']" -> "'A$B'"))
    val program = sharedProgram("program-jpp-morse", morseStart, letterTests ++ wordTests ++ textTests ++ reverseTests ++ decodeTests,
      Seq(letterHints, wordHints, textHints, reverseHints))
    WorkbookSection.titled(ElementId("jpp-morse"), key("morseTitle"), List(
      ExerciseContainer(ElementId("jpp-morse-intro-box"), key("morseTitle"), Seq(shown("morseIntro"))),
      taskContainer("jpp-morse-letter", "morseLetterTitle", "morseLetterTask", Seq(description("morseLetterDescription"), alreadyGiven("morseLetterGiven"), example("morseLetterExample")),
        program, letterTests, letterHints),
      taskContainer("jpp-morse-word", "morseWordTitle", "morseWordTask", Seq(description("morseWordDescription"), example("morseWordExample")),
        program, letterTests ++ wordTests, wordHints),
      taskContainer("jpp-morse-text", "morseTextTitle", "morseTextTask", Seq(description("morseTextDescription"), example("morseTextExample")),
        program, letterTests ++ wordTests ++ textTests, textHints),
      taskContainer("jpp-morse-reverse", "morseReverseTitle", "morseReverseTask", Seq(description("morseReverseDescription"), example("morseReverseExample")),
        program, letterTests ++ wordTests ++ textTests ++ reverseTests, reverseHints),
      taskContainer("jpp-morse-decode", "morseDecodeTitle", "morseDecodeTask", Seq(description("morseDecodeDescription"), example("morseDecodeExample")),
        program, letterTests ++ wordTests ++ textTests ++ reverseTests ++ decodeTests)))
  }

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

  private def isbn: WorkbookSection = {
    val sumTests = Seq(
      returns("isbn-only-digits", "testIsbnOnlyDigits", "only_digits", "['0123456789']" -> "True", "['97838972147X4']" -> "False", "['12 3']" -> "False", "['-5']" -> "False"),
      returns("isbn-weighted-sum", "testIsbnWeightedSum", "weighted_sum", "['123']" -> "10", "['9783897214774']" -> "140", "['9780321525659']" -> "110"))
    val sumHints = Seq(key("isbnSumHint"), key("isbnSumSyntax"))
    val plainTests = Seq(
      returns("isbn-plain", "testIsbnPlain", "check_isbn", "['9783897214774']" -> "'valid'", "['9780321525659']" -> "'valid'"),
      returns("isbn-plain-wrong", "testIsbnPlainWrong", "check_isbn", "['978']" -> "'invalid length'", "['97838972147741']" -> "'invalid length'", "['978389721477X']" -> "'invalid character'",
        "['9783897214775']" -> "'invalid checksum'", "['9783987214774']" -> "'invalid checksum'"))
    val prefixTests = Seq(
      returns("isbn-prefix", "testIsbnPrefix", "check_isbn", "['ISBN 9783897214774']" -> "'valid'", "['ISBN 9783897214775']" -> "'invalid checksum'"),
      returns("isbn-prefix-wrong", "testIsbnPrefixWrong", "check_isbn", "['ISBX 9783897214774']" -> "'invalid prefix'", "['isbn 9783897214774']" -> "'invalid prefix'", "['ISBN-9783897214774']" -> "'invalid prefix'"))
    val prefixHints = Seq(key("isbnPrefixSyntax"))
    val blocksTests = Seq(
      returns("isbn-blocks", "testIsbnBlocks", "check_isbn", "['978-3-89721-477-4']" -> "'valid'", "['978 3 89721 477 4']" -> "'valid'", "['ISBN 978 0 321 52565 9']" -> "'valid'",
        "['ISBN 978-0-19-861425-8']" -> "'valid'", "['ISBN 979-3-89721-497-4']" -> "'invalid checksum'"),
      returns("isbn-blocks-wrong", "testIsbnBlocksWrong", "check_isbn", "['12345678901234560']" -> "'invalid delimiter'", "['978-3-897-2-5']" -> "'invalid delimiter'",
        "['978-3-89721 477-4']" -> "'invalid delimiter'", "['97-83-89721-477-4']" -> "'invalid delimiter'", "['978-3-89721-47-74']" -> "'invalid delimiter'",
        "['978--389721-477-4']" -> "'invalid delimiter'", "['ISBN 97 83 89721 477 4']" -> "'invalid delimiter'"))
    val blocksHints = Seq(key("isbnBlocksHint"), key("isbnBlocksSyntax"))
    val dialogTests = Seq(
      dialog("isbn-dialog", "testIsbnDialog", Seq("978-3-89721-477-4", "9783897214775", "exit"),
        "Please insert ISBN: valid Please insert ISBN: invalid checksum Please insert ISBN:"))
    val dialogHints = Seq(key("isbnDialogHint"), key("isbnDialogSyntax"))
    val program = sharedProgram("program-jpp-isbn", isbnStart, sumTests ++ plainTests ++ prefixTests ++ blocksTests ++ dialogTests,
      Seq(sumHints, prefixHints, blocksHints, dialogHints))
    WorkbookSection.titled(ElementId("jpp-isbn"), key("isbnTitle"), List(
      ExerciseContainer(ElementId("jpp-isbn-intro-box"), SharedHeadings.overview, Seq(shown("isbnIntro"), shown("isbnIntroImage"), shown("isbnIntroEnd"))),
      taskContainer("jpp-isbn-sum", "isbnSumTitle", "isbnSumTask", Seq(description("isbnSumDescription"), example("isbnSumExample")),
        program, sumTests, sumHints),
      taskContainer("jpp-isbn-plain", "isbnPlainTitle", "isbnPlainTask", Seq(description("isbnPlainDescription"), example("isbnPlainExample")),
        program, sumTests ++ plainTests),
      taskContainer("jpp-isbn-prefix", "isbnPrefixTitle", "isbnPrefixTask", Seq(description("isbnPrefixDescription"), example("isbnPrefixExample")),
        program, sumTests ++ plainTests ++ prefixTests, prefixHints),
      ExerciseContainer(ElementId("jpp-isbn-blocks-before-box"), key("isbnBlocksBeforeTitle"), Seq(shown("isbnBlocksBefore"))),
      taskContainer("jpp-isbn-blocks", "isbnBlocksTitle", "isbnBlocksTask", Seq(description("isbnBlocksDescription"), example("isbnBlocksExample")),
        program, sumTests ++ plainTests ++ prefixTests ++ blocksTests, blocksHints),
      taskContainer("jpp-isbn-dialog", "isbnDialogTitle", "isbnDialogTask", Seq(description("isbnDialogDescription"), example("isbnDialogExample")),
        program, sumTests ++ plainTests ++ prefixTests ++ blocksTests ++ dialogTests, dialogHints)))
  }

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
  private def rpn: WorkbookSection = {
    val numberTests = Seq(
      returns("rpn-is-number", "testRpnIsNumber", "is_number", "['7']" -> "True", "['120']" -> "True", "['2.5']" -> "True", "['-3']" -> "True", "['-0.25']" -> "True"),
      returns("rpn-is-number-wrong", "testRpnIsNumberWrong", "is_number", "['abc']" -> "False", "['+']" -> "False", "['-']" -> "False", "['2.']" -> "False", "['.5']" -> "False", "['1.2.3']" -> "False", "['4a']" -> "False", "['--3']" -> "False"))
    val numberHints = Seq(key("rpnNumberHint"), key("rpnNumberSyntax"))
    val pushTests = Seq(
      dialog("rpn-push", "testRpnPush", Seq("3", "4.5", "-2", "exit"),
        "() (3.0) (4.5, 3.0) (-2.0, 4.5, 3.0)"))
    val pushHints = Seq(key("rpnPushHint"), key("rpnPushSyntax"))
    val popTests = Seq(
      dialog("rpn-pop", "testRpnPop", Seq("3", "4", "pop", "5", "pop", "pop", "exit"),
        "() (3.0) (4.0, 3.0) (3.0) (5.0, 3.0) (3.0) ()"),
      dialog("rpn-clear", "testRpnClear", Seq("3", "4", "5", "clear", "6", "exit"),
        "() (3.0) (4.0, 3.0) (5.0, 4.0, 3.0) () (6.0)"),
      dialog("rpn-pop-empty", "testRpnPopEmpty", Seq("pop", "1", "exit"),
        "() Too few numbers! () (1.0)"))
    val popHints = Seq(key("rpnPopHint"), key("rpnPopSyntax"))
    val calculateTests = Seq(
      dialog("rpn-calculate", "testRpnCalculate", Seq("3", "4", "+", "5", "-", "2.5", "*", "exit"),
        "() (3.0) (4.0, 3.0) (7.0) (5.0, 7.0) (2.0) (2.5, 2.0) (5.0)"),
      dialog("rpn-calculate-few", "testRpnCalculateFew", Seq("+", "3", "-", "*", "exit"),
        "() Too few numbers! () (3.0) Too few numbers! (3.0) Too few numbers! (3.0)"))
    val calculateHints = Seq(key("rpnCalculateHint"))
    val divideTests = Seq(
      dialog("rpn-divide", "testRpnDivide", Seq("3", "4", "+", "2", "/", "exit"),
        "() (3.0) (4.0, 3.0) (7.0) (2.0, 7.0) (3.5)"),
      dialog("rpn-square-root", "testRpnSquareRoot", Seq("9", "sqrt", "-4", "sqrt", "exit"),
        "() (9.0) (3.0) (-4.0, 3.0) Number is negative! (-4.0, 3.0)"),
      dialog("rpn-divide-wrong", "testRpnDivideWrong", Seq("sqrt", "5", "/", "0", "/", "exit"),
        "() Too few numbers! () (5.0) Too few numbers! (5.0) (0.0, 5.0) Division by zero! (0.0, 5.0)"))
    val divideHints = Seq(key("rpnDivideSyntax"))
    val program = sharedProgram("program-jpp-rpn", rpnStart, numberTests ++ pushTests ++ popTests ++ calculateTests ++ divideTests,
      Seq(numberHints, pushHints, popHints, calculateHints, divideHints))
    WorkbookSection.titled(ElementId("jpp-rpn"), key("rpnTitle"), List(
      ExerciseContainer(ElementId("jpp-rpn-intro-box"), SharedHeadings.overview, Seq(shown("rpnIntro"), slides("rpnIntroSlide", 5), shown("rpnIntroEnd"))),
      taskContainer("jpp-rpn-number", "rpnNumberTitle", "rpnNumberTask", Seq(description("rpnNumberDescription"), example("rpnNumberExample")),
        program, numberTests, numberHints),
      ExerciseContainer(ElementId("jpp-rpn-push-before-box"), key("rpnPushBeforeTitle"), Seq(shown("rpnPushBefore"))),
      taskContainer("jpp-rpn-push", "rpnPushTitle", "rpnPushTask", Seq(description("rpnPushDescription"), example("rpnPushExample")),
        program, numberTests ++ pushTests, pushHints),
      taskContainer("jpp-rpn-pop", "rpnPopTitle", "rpnPopTask", Seq(description("rpnPopDescription"), example("rpnPopExample")),
        program, numberTests ++ pushTests ++ popTests, popHints),
      taskContainer("jpp-rpn-calculate", "rpnCalculateTitle", "rpnCalculateTask", Seq(description("rpnCalculateDescription"), example("rpnCalculateExample")),
        program, numberTests ++ pushTests ++ popTests ++ calculateTests, calculateHints),
      taskContainer("jpp-rpn-divide", "rpnDivideTitle", "rpnDivideTask", Seq(description("rpnDivideDescription"), example("rpnDivideExample")),
        program, numberTests ++ pushTests ++ popTests ++ calculateTests ++ divideTests, divideHints)))
  }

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

  private def life: WorkbookSection = {
    val showTests = Seq(
      returns("life-world-text", "testLifeWorldText", "world_text",
        "[[[0, 0, 1], [1, 0, 1], [1, 0, 0]]]" -> "'--o\\no-o\\no--\\n'",
        "[[[1]]]" -> "'o\\n'",
        "[[[0, 0], [1, 1], [0, 1]]]" -> "'--\\noo\\n-o\\n'"))
    val neighboursTests = Seq(
      returns("life-neighbours", "testLifeNeighbours", "count_neighbours",
        "[[[0, 1, 0, 0], [0, 0, 1, 0], [1, 1, 1, 0], [0, 0, 0, 0]], 1, 1]" -> "5",
        "[[[0, 1, 0, 0], [0, 0, 1, 0], [1, 1, 1, 0], [0, 0, 0, 0]], 1, 2]" -> "3",
        "[[[0, 1, 0, 0], [0, 0, 1, 0], [1, 1, 1, 0], [0, 0, 0, 0]], 2, 1]" -> "3",
        "[[[1, 1, 1], [1, 1, 1], [1, 1, 1]], 1, 1]" -> "8",
        "[[[0, 1, 0], [0, 1, 0], [0, 1, 0]], 1, 1]" -> "2"),
      returns("life-neighbours-edge", "testLifeNeighboursEdge", "count_neighbours",
        "[[[0, 1, 0, 0], [0, 0, 1, 0], [1, 1, 1, 0], [0, 0, 0, 0]], 0, 0]" -> "1",
        "[[[0, 1, 0, 0], [0, 0, 1, 0], [1, 1, 1, 0], [0, 0, 0, 0]], 0, 3]" -> "1",
        "[[[0, 1, 0, 0], [0, 0, 1, 0], [1, 1, 1, 0], [0, 0, 0, 0]], 3, 1]" -> "3",
        "[[[1, 1, 1], [1, 1, 1], [1, 1, 1]], 0, 1]" -> "5",
        "[[[1, 1, 1], [1, 1, 1], [1, 1, 1]], 2, 2]" -> "3",
        "[[[1]], 0, 0]" -> "0"))
    val neighboursHints = Seq(key("lifeNeighboursHint"), key("lifeNeighboursSyntax"))
    val nextTests = Seq(
      returns("life-next-generation", "testLifeNextGeneration", "next_generation",
        "[[[0, 1, 0], [0, 1, 0], [0, 1, 0]]]" -> "[[0, 0, 0], [1, 1, 1], [0, 0, 0]]",
        "[[[0, 1, 0, 0], [0, 0, 1, 0], [1, 1, 1, 0], [0, 0, 0, 0]]]" -> "[[0, 0, 0, 0], [1, 0, 1, 0], [0, 1, 1, 0], [0, 1, 0, 0]]",
        "[[[1, 1, 1], [1, 1, 1], [1, 1, 1]]]" -> "[[1, 0, 1], [0, 0, 0], [1, 0, 1]]",
        "[[[1, 1], [1, 0]]]" -> "[[1, 1], [1, 1]]",
        "[[[1]]]" -> "[[0]]"))
    val nextHints = Seq(key("lifeNextHint"))
    val readTests = Seq(
      returns("life-read-world", "testLifeReadWorld", "read_world",
        "['2-3-010-110']" -> "[[0, 1, 0], [1, 1, 0]]",
        "['1-1-0']" -> "[[0]]",
        "['3-2-00-11-01']" -> "[[0, 0], [1, 1], [0, 1]]"),
      returns("life-read-world-wrong", "testLifeReadWorldWrong", "read_world",
        "['2-3-010']" -> "[]",
        "['2-3-010-11']" -> "[]",
        "['2-3-010-112']" -> "[]",
        "['a-3-010']" -> "[]",
        "['2-x-010-110']" -> "[]",
        "['hello']" -> "[]",
        "['']" -> "[]"))
    val readHints = Seq(key("lifeReadHint"), key("lifeReadSyntax"))
    val dialogTests = Seq(
      dialog("life-dialog", "testLifeDialog", Seq("3-3-010-010-01", "3-3-010-010-010", "4a", "2"),
        "Please enter a game world: Invalid input. Please try again. How many generations? Invalid input. Please try again. " +
        "0: -o- -o- -o- 1: --- ooo --- 2: -o- -o- -o-"))
    val dialogHints = Seq(key("lifeDialogHint"))
    val program = sharedProgram("program-jpp-life", lifeStart, showTests ++ neighboursTests ++ nextTests ++ readTests ++ dialogTests,
      Seq(neighboursHints, nextHints, readHints, dialogHints))
    WorkbookSection.titled(ElementId("jpp-life"), key("lifeTitle"), List(
      ExerciseContainer(ElementId("jpp-life-intro-box"), SharedHeadings.overview, Seq(shown("lifeIntro"), slides("lifeIntroSlide", 7), shown("lifeIntroEnd"))),
      taskContainer("jpp-life-show", "lifeShowTitle", "lifeShowTask", Seq(description("lifeShowDescription"), example("lifeShowExample")),
        program, showTests),
      taskContainer("jpp-life-neighbours", "lifeNeighboursTitle", "lifeNeighboursTask", Seq(description("lifeNeighboursDescription"), example("lifeNeighboursExample")),
        program, showTests ++ neighboursTests, neighboursHints),
      taskContainer("jpp-life-next", "lifeNextTitle", "lifeNextTask", Seq(description("lifeNextDescription"), example("lifeNextExample")),
        program, showTests ++ neighboursTests ++ nextTests, nextHints),
      taskContainer("jpp-life-read", "lifeReadTitle", "lifeReadTask", Seq(description("lifeReadDescription"), alreadyGiven("lifeReadGiven"), example("lifeReadExample")),
        program, showTests ++ neighboursTests ++ nextTests ++ readTests, readHints),
      taskContainer("jpp-life-dialog", "lifeDialogTitle", "lifeDialogTask", Seq(description("lifeDialogDescription"), example("lifeDialogExample")),
        program, showTests ++ neighboursTests ++ nextTests ++ readTests ++ dialogTests, dialogHints)))
  }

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

  private def card: WorkbookSection = {
    val checksumTests = Seq(
      returns("card-checksum", "testCardChecksum", "checksum",
        "['1']" -> "7",
        "['12']" -> "3",
        "['324014113']" -> "1",
        "['590526']" -> "9",
        "['070503']" -> "9",
        "['99999']" -> "9"),
      returns("card-check-block", "testCardCheckBlock", "check_block",
        "['3240141131']" -> "True",
        "['5905269']" -> "True",
        "['17']" -> "True",
        "['5905268']" -> "False",
        "['18']" -> "False"))
    val checksumHints = Seq(key("cardChecksumHint"))
    val dataTests = Seq(
      returns("card-without-filler", "testCardWithoutFiller", "without_filler",
        "['D<<']" -> "'D'",
        "['HANS<PETER<<<']" -> "'HANS<PETER'",
        "['ABC']" -> "'ABC'",
        "['<<<']" -> "''"),
      returns("card-data-line", "testCardDataLine", "valid_data_line",
        "['3240141131D<<5905269<0705039<<<<<<<0']" -> "True",
        "['1200000782TUR8302113<1412303<<<<<<<4']" -> "True",
        "['5555000011PL<0102292<3110016<<<<<<<8']" -> "True"),
      returns("card-data-line-wrong", "testCardDataLineWrong", "valid_data_line",
        "['3240141131D<<5905269<0705039<<<<<<<0<']" -> "False",
        "['3240141131D<<5905269<0705039<<<<<<<']" -> "False",
        "['3240141131<<<5905269<0705039<<<<<<<0']" -> "False",
        "['3240141131D<E5905269<0705039<<<<<<<0']" -> "False",
        "['324A141131D<<5905269<0705039<<<<<<<0']" -> "False",
        "['3240141131D<<590526900705039<<<<<<<0']" -> "False",
        "['3240141131D<<5905269<0705039<<1<<<<0']" -> "False",
        "['3240141131D<<5905269<0705039<<<<<<<<']" -> "False"))
    val dataHints = Seq(key("cardDataHint"), key("cardDataSyntax"))
    val nameTests = Seq(
      returns("card-name-line", "testCardNameLine", "valid_name_line",
        "['IDD<<MUSTERMANN<<HEINZ<<<<<<<<<<<<<<']" -> "True",
        "['IDD<<TEST<<PERSON<MIT<VIELEN<NAMEN<<']" -> "True",
        "['IDD<<K<<N<<<<<<<<<<<<<<<<<<<<<<<<<<<']" -> "True",
        "['IDD<<VON<DER<LINDEN<<EVA<<<<<<<<<<<<']" -> "True"),
      returns("card-name-line-wrong", "testCardNameLineWrong", "valid_name_line",
        "['IDD<<MUSTERMANN<<HEINZ<<<<<<<<<<<<<<<']" -> "False",
        "['IDD<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<']" -> "False",
        "['IDD<<MUSTERMANN<<<<<<<<<<<<<<<<<<<<<']" -> "False",
        "['IDD<<<<HEINZ<<<<<<<<<<<<<<<<<<<<<<<<']" -> "False",
        "['IDD<<MUSTERMANN<HEINZ<<<<<<<<<<<<<<<']" -> "False",
        "['IDD<<MUSTERMANN<<HEINZ<<MAX<<<<<<<<<']" -> "False",
        "['IDD<<<MUSTERMANN<<HEINZ<<<<<<<<<<<<<']" -> "False",
        "['IDD<<Mustermann<<Heinz<<<<<<<<<<<<<<']" -> "False",
        "['IDF<<MUSTERMANN<<HEINZ<<<<<<<<<<<<<<']" -> "False"))
    val nameHints = Seq(key("cardNameHint"))
    val cardTests = Seq(
      returns("card-check", "testCardCheck", "check_card",
        "['IDD<<MUSTERMANN<<HEINZ<<<<<<<<<<<<<<', '3240141131D<<5905269<0705039<<<<<<<0']" -> "'VALID'",
        "['IDD<<K<<N<<<<<<<<<<<<<<<<<<<<<<<<<<<', '1200000782TUR8302113<1412303<<<<<<<4']" -> "'VALID'"),
      returns("card-check-format", "testCardCheckFormat", "check_card",
        "['IDD<<MUSTERMANN<<HEINZ<<<<<<<<<<<<<<', '3250141131D<<5905269<0705039<<<<<<<0<']" -> "'INVALID_FORMAT'",
        "['IDD<<MUSTERMANN<<<<<<<<<<<<<<<<<<<<<', '3240141131D<<5905269<0705039<<<<<<<0']" -> "'INVALID_FORMAT'",
        "['3240141131D<<5905269<0705039<<<<<<<0', 'IDD<<MUSTERMANN<<HEINZ<<<<<<<<<<<<<<']" -> "'INVALID_FORMAT'"),
      returns("card-check-checksum", "testCardCheckChecksum", "check_card",
        "['IDD<<MUSTERMANN<<HEINZ<<<<<<<<<<<<<<', '3250141131D<<5905269<0705039<<<<<<<0']" -> "'INVALID_CHECKSUM'",
        "['IDD<<MUSTERMANN<<HEINZ<<<<<<<<<<<<<<', '3240141131D<<5005269<0705039<<<<<<<0']" -> "'INVALID_CHECKSUM'",
        "['IDD<<MUSTERMANN<<HEINZ<<<<<<<<<<<<<<', '3240141131D<<5905269<0805039<<<<<<<0']" -> "'INVALID_CHECKSUM'",
        "['IDD<<MUSTERMANN<<HEINZ<<<<<<<<<<<<<<', '3240141131D<<5905269<0705039<<<<<<<1']" -> "'INVALID_CHECKSUM'"))
    val cardHints = Seq(key("cardCardHint"))
    val dialogTests = Seq(
      dialog("card-dialog", "testCardDialog", Seq("IDD<<MUSTERMANN<<HEINZ<<<<<<<<<<<<<<", "3240141131D<<5905269<0705039<<<<<<<0"), "Name line: Data line: VALID"),
      dialog("card-dialog-wrong", "testCardDialogWrong", Seq("IDD<<MUSTERMANN<<HEINZ<<<<<<<<<<<<<<", "3250141131D<<5905269<0705039<<<<<<<0"), "Name line: Data line: INVALID_CHECKSUM"))
    val program = sharedProgram("program-jpp-card", cardStart, checksumTests ++ dataTests ++ nameTests ++ cardTests ++ dialogTests,
      Seq(checksumHints, dataHints, nameHints, cardHints))
    WorkbookSection.titled(ElementId("jpp-card"), key("cardTitle"), List(
      ExerciseContainer(ElementId("jpp-card-intro-box"), SharedHeadings.overview, Seq(shown("cardIntro"), shown("cardIntroImage"), shown("cardIntroEnd"))),
      ExerciseContainer(ElementId("jpp-card-checksum-before-box"), key("cardChecksumBeforeTitle"), Seq(shown("cardChecksumBefore"))),
      taskContainer("jpp-card-checksum", "cardChecksumTitle", "cardChecksumTask", Seq(description("cardChecksumDescription"), example("cardChecksumExample")),
        program, checksumTests, checksumHints),
      ExerciseContainer(ElementId("jpp-card-data-before-box"), key("cardDataBeforeTitle"), Seq(shown("cardDataBefore"))),
      taskContainer("jpp-card-data", "cardDataTitle", "cardDataTask", Seq(description("cardDataDescription"), alreadyGiven("cardDataGiven"), example("cardDataExample")),
        program, checksumTests ++ dataTests, dataHints),
      ExerciseContainer(ElementId("jpp-card-name-before-box"), key("cardNameBeforeTitle"), Seq(shown("cardNameBefore"))),
      taskContainer("jpp-card-name", "cardNameTitle", "cardNameTask", Seq(description("cardNameDescription"), example("cardNameExample")),
        program, checksumTests ++ dataTests ++ nameTests, nameHints),
      taskContainer("jpp-card-card", "cardCardTitle", "cardCardTask", Seq(description("cardCardDescription"), example("cardCardExample")),
        program, checksumTests ++ dataTests ++ nameTests ++ cardTests, cardHints),
      taskContainer("jpp-card-dialog", "cardDialogTitle", "cardDialogTask", Seq(description("cardDialogDescription")),
        program, checksumTests ++ dataTests ++ nameTests ++ cardTests ++ dialogTests)))
  }
}

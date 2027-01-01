package it.evadid.workbook.content

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.execution.unittest.CPythonRuntime
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.abstractions.grading.Verdict
import it.evadid.workbook.content.wip.CreateJppWorkbook
import it.evadid.workbook.elements.structure.WorkbookLevel
import it.evadid.workbook.interactions.programming.ProgrammingExerciseStage
import munit.FunSuite

import scala.concurrent.{ExecutionContext, Future}
import scala.concurrent.duration.*

/** Each program of the JPP workbook solves none of its stages at the start, in either language; a solution in Python and
  * the same one in Java solve all.
  */
class JppWorkbookSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  override val munitTimeout: Duration = 2.minutes

  private val stages = CreateJppWorkbook().createWorkbook.partsInReadingOrder(WorkbookLevel.default).map(_._2.element).collect {
    case stage: ProgrammingExerciseStage => stage
  }

  private val solutions = Map(
    "lists" ->
      """def total(values: list[int]) -> int:
      |    result = 0
      |    for value in values:
      |        result += value
      |    return result
      |
      |def average(values: list[int]) -> float:
      |    if len(values) == 0:
      |        return 0.0
      |    return total(values) / len(values)
      |
      |def max_position(values: list[int]) -> int:
      |    return max_position_up_to(values, len(values) - 1)
      |
      |def maximum(values: list[int]) -> int:
      |    return values[max_position(values)]
      |
      |def max_position_up_to(values: list[int], end: int) -> int:
      |    best = 0
      |    for i in range(1, end + 1):
      |        if values[i] > values[best]:
      |            best = i
      |    return best
      |
      |def sort_values(values: list[int]) -> list[int]:
      |    for end in range(len(values) - 1, 0, -1):
      |        position = max_position_up_to(values, end)
      |        temp = values[end]
      |        values[end] = values[position]
      |        values[position] = temp
      |    return values
      |
      |def main():
      |    values = [5, 3, 4, 2, 7, 6]
      |    print(total(values))
      |
      |if __name__ == "__main__":
      |    main()
      |""".stripMargin,
    "morse" ->
      """def table() -> dict[str, str]:
      |    characters = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789.?@"
      |    codes = ".- -... -.-. -.. . ..-. --. .... .. .--- -.- .-.. -- -. --- .--. --.- .-. ... - ..- ...- .-- -..- -.-- --.. ----- .---- ..--- ...-- ....- ..... -.... --... ---.. ----. .-.-.- ..--.. .--.-.".split(" ")
      |    result: dict[str, str] = {}
      |    for i in range(len(codes)):
      |        result[characters[i]] = codes[i]
      |    return result
      |
      |def morse_code(character: str) -> str:
      |    return table().get(character.upper(), "")
      |
      |def character_of(code: str) -> str:
      |    codes = table()
      |    for character in codes:
      |        if codes[character] == code:
      |            return character
      |    return "$"
      |
      |def encode_word(word: str) -> str:
      |    result = ""
      |    for character in word:
      |        code = morse_code(character)
      |        if code != "":
      |            if result != "":
      |                result += " "
      |            result += code
      |    return result
      |
      |def encode(text: str) -> str:
      |    result = ""
      |    for word in text.strip().split(" "):
      |        if result != "":
      |            result += "   "
      |        result += encode_word(word)
      |    return result
      |
      |def decode(text: str) -> str:
      |    result = ""
      |    for word in text.strip().split("   "):
      |        if result != "":
      |            result += " "
      |        for code in word.split(" "):
      |            result += character_of(code)
      |    return result
      |
      |def main():
      |    print(encode("SOS"))
      |
      |if __name__ == "__main__":
      |    main()
      |""".stripMargin,
    "isbn" ->
      """def weighted_sum(digits: str) -> int:
      |    total = 0
      |    for i in range(len(digits)):
      |        digit = int(digits[i])
      |        if i % 2 == 0:
      |            total += digit
      |        else:
      |            total += 3 * digit
      |    return total
      |
      |def only_digits(text: str) -> bool:
      |    for character in text:
      |        if character not in "0123456789":
      |            return False
      |    return True
      |
      |def valid_blocks(blocks: list[str]) -> bool:
      |    return (len(blocks) == 5 and len(blocks[0]) == 3 and len(blocks[1]) > 0
      |            and len(blocks[2]) > 0 and len(blocks[3]) > 0 and len(blocks[4]) == 1)
      |
      |def check_isbn(text: str) -> str:
      |    isbn = text
      |    length = len(isbn)
      |    if length != 13 and length != 17 and length != 18 and length != 22:
      |        return "invalid length"
      |    if length == 18 or length == 22:
      |        if isbn[:5] != "ISBN ":
      |            return "invalid prefix"
      |        isbn = isbn[5:]
      |    blocks = isbn.split("-")
      |    if len(blocks) == 1:
      |        blocks = isbn.split(" ")
      |    if len(blocks) > 1:
      |        if not valid_blocks(blocks):
      |            return "invalid delimiter"
      |        isbn = ""
      |        for block in blocks:
      |            isbn += block
      |    if not only_digits(isbn):
      |        return "invalid character"
      |    if weighted_sum(isbn) % 10 != 0:
      |        return "invalid checksum"
      |    return "valid"
      |
      |def main():
      |    print("Please insert ISBN:")
      |    line = input()
      |    while line != "exit":
      |        print(check_isbn(line))
      |        print("Please insert ISBN:")
      |        line = input()
      |
      |if __name__ == "__main__":
      |    main()
      |""".stripMargin)

  CreateJppWorkbook.programs.foreach { program =>
    test(s"${program.name}: the starting program solves no stage, a solution in Java or Python solves them all") {
      assume(CPythonRuntime.available, "python3 is not installed")
      val exercise = program.exercise
      val checked = stages.filter(_.exercise == exercise).map(_.checkedTests)
      assert(checked.nonEmpty)

      def inBoth(state: ProgrammingState) = Seq(Java, Python).map(language =>
        ProgrammingStateConverter.convertToLanguage(state, language).toOption.getOrElse(fail(s"no form in $language")))

      for {
        started <- Future.traverse(inBoth(exercise.initProgram))(UnitTestVerdicts.of(exercise, _))
        solved <- Future.traverse(inBoth(ProgrammingState.fromRaw(solutions(program.name), Python)))(UnitTestVerdicts.of(exercise, _))
      } yield {
        started.foreach(verdicts => assert(checked.forall(_.exists(verdicts(_) != Verdict.Correct)), verdicts.toString))
        solved.foreach(verdicts => assert(verdicts.values.forall(_ == Verdict.Correct), verdicts.toString))
      }
    }
  }
}

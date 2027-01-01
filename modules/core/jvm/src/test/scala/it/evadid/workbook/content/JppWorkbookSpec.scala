package it.evadid.workbook.content

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.execution.unittest.CPythonRuntime
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.abstractions.grading.Verdict
import it.evadid.workbook.content.wip.CreateJppWorkbook
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.elements.structure.WorkbookLevel
import it.evadid.workbook.interactions.programming.ProgrammingExerciseStage
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.ProgrammingUnitTestGrader
import munit.FunSuite

import java.nio.file.{Files, Path}
import scala.concurrent.{ExecutionContext, Future}
import scala.concurrent.duration.*

/** Each program of the JPP workbook solves none of its stages at the start, in either language; a solution in Python and
  * the same one in Java solve all. Every text written for it is shown.
  */
class JppWorkbookSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  override val munitTimeout: Duration = 2.minutes

  private val workbook = CreateJppWorkbook().createWorkbook

  private val stages = workbook.partsInReadingOrder(WorkbookLevel.default).map(_._2.element).collect {
    case stage: ProgrammingExerciseStage => stage
  }

  private val programs = stages.map(_.exercise).distinct

  private val solutions = Map(
    "program-jpp-lists" ->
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
    "program-jpp-morse" ->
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
    "program-jpp-isbn" ->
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
      |    if len(isbn) != 13:
      |        return "invalid delimiter"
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
      |""".stripMargin,
    "program-jpp-rpn" ->
      """import math
      |
      |class Stack:
      |    def __init__(self):
      |        self.numbers: list[float] = []
      |
      |    def push(self, number: float) -> None:
      |        self.numbers.append(number)
      |
      |    def text(self) -> str:
      |        result = ""
      |        for number in self.numbers:
      |            if result != "":
      |                result = ", " + result
      |            result = str(number) + result
      |        return "(" + result + ")"
      |
      |    def size(self) -> int:
      |        return len(self.numbers)
      |
      |    def top(self) -> float:
      |        return self.numbers[len(self.numbers) - 1]
      |
      |    def pop(self) -> float:
      |        number = self.top()
      |        self.numbers.pop(len(self.numbers) - 1)
      |        return number
      |
      |    def clear(self) -> None:
      |        self.numbers = []
      |
      |def is_number(text: str) -> bool:
      |    if text[0:1] == "-":
      |        text = text[1:]
      |    parts = text.split(".")
      |    if len(parts) > 2:
      |        return False
      |    for part in parts:
      |        if part == "":
      |            return False
      |        for character in part:
      |            if character not in "0123456789":
      |                return False
      |    return True
      |
      |def calculate(stack: Stack, command: str) -> str:
      |    if command == "clear":
      |        stack.clear()
      |    elif command == "pop":
      |        if stack.size() < 1:
      |            return "Too few numbers!"
      |        stack.pop()
      |    elif command == "sqrt":
      |        if stack.size() < 1:
      |            return "Too few numbers!"
      |        if stack.top() < 0:
      |            return "Number is negative!"
      |        stack.push(math.sqrt(stack.pop()))
      |    elif command == "+" or command == "-" or command == "*" or command == "/":
      |        if stack.size() < 2:
      |            return "Too few numbers!"
      |        if command == "/" and stack.top() == 0:
      |            return "Division by zero!"
      |        second = stack.pop()
      |        first = stack.pop()
      |        if command == "+":
      |            stack.push(first + second)
      |        elif command == "-":
      |            stack.push(first - second)
      |        elif command == "*":
      |            stack.push(first * second)
      |        else:
      |            stack.push(first / second)
      |    elif is_number(command):
      |        stack.push(float(command))
      |    else:
      |        return "Invalid input!"
      |    return ""
      |
      |def main():
      |    stack = Stack()
      |    print(stack.text())
      |    command = input()
      |    while command != "exit":
      |        message = calculate(stack, command)
      |        if message != "":
      |            print(message)
      |        print(stack.text())
      |        command = input()
      |
      |if __name__ == "__main__":
      |    main()
      |""".stripMargin,
    "program-jpp-life" ->
      """def consists_of(text: str, allowed: str) -> bool:
      |    for character in text:
      |        if character not in allowed:
      |            return False
      |    return text != ""
      |
      |def world_text(world: list[list[int]]) -> str:
      |    result = ""
      |    for row in world:
      |        for cell in row:
      |            if cell == 1:
      |                result = result + "o"
      |            else:
      |                result = result + "-"
      |        result = result + "\n"
      |    return result
      |
      |def count_neighbours(world: list[list[int]], row: int, column: int) -> int:
      |    count = 0
      |    for r in range(row - 1, row + 2):
      |        for c in range(column - 1, column + 2):
      |            if r >= 0 and r < len(world) and c >= 0 and c < len(world[0]):
      |                count = count + world[r][c]
      |    return count - world[row][column]
      |
      |def next_generation(world: list[list[int]]) -> list[list[int]]:
      |    result = [[0] * len(world[0]) for _ in range(len(world))]
      |    for r in range(len(world)):
      |        for c in range(len(world[0])):
      |            neighbours = count_neighbours(world, r, c)
      |            if neighbours == 3 or (neighbours == 2 and world[r][c] == 1):
      |                result[r][c] = 1
      |    return result
      |
      |def read_world(text: str) -> list[list[int]]:
      |    world: list[list[int]] = []
      |    parts = text.split("-")
      |    if len(parts) < 3 or not consists_of(parts[0], "0123456789") or not consists_of(parts[1], "0123456789"):
      |        return world
      |    if len(parts) != int(parts[0]) + 2:
      |        return world
      |    for i in range(2, len(parts)):
      |        if len(parts[i]) != int(parts[1]) or not consists_of(parts[i], "01"):
      |            return []
      |        row: list[int] = []
      |        for cell in parts[i]:
      |            row.append(int(cell))
      |        world.append(row)
      |    return world
      |
      |def main():
      |    print("Please enter a game world:")
      |    world = read_world(input())
      |    while len(world) == 0:
      |        print("Invalid input. Please try again.")
      |        world = read_world(input())
      |    print("How many generations?")
      |    number = input()
      |    while not consists_of(number, "0123456789"):
      |        print("Invalid input. Please try again.")
      |        number = input()
      |    for i in range(int(number) + 1):
      |        print(str(i) + ":")
      |        print(world_text(world))
      |        world = next_generation(world)
      |
      |if __name__ == "__main__":
      |    main()
      |""".stripMargin,
    "program-jpp-card" ->
      """def consists_of(text: str, allowed: str) -> bool:
      |    for character in text:
      |        if character not in allowed:
      |            return False
      |    return text != ""
      |
      |def checksum(digits: str) -> int:
      |    factors = [7, 3, 1]
      |    total = 0
      |    for i in range(len(digits)):
      |        total = total + int(digits[i]) * factors[i % 3] % 10
      |    return total % 10
      |
      |def without_filler(text: str) -> str:
      |    end = len(text)
      |    while end > 0 and text[end - 1] == "<":
      |        end = end - 1
      |    return text[0:end]
      |
      |def valid_data_line(line: str) -> bool:
      |    if len(line) != 36:
      |        return False
      |    if not consists_of(line[0:10] + line[13:20] + line[21:28] + line[35:], "0123456789"):
      |        return False
      |    if line[20:21] != "<" or line[28:35] != "<<<<<<<":
      |        return False
      |    return consists_of(without_filler(line[10:13]), "ABCDEFGHIJKLMNOPQRSTUVWXYZ")
      |
      |def valid_name_line(line: str) -> bool:
      |    if len(line) != 36:
      |        return False
      |    blocks = without_filler(line).split("<<")
      |    if len(blocks) != 3 or blocks[0] != "IDD":
      |        return False
      |    for i in range(1, 3):
      |        for part in blocks[i].split("<"):
      |            if not consists_of(part, "ABCDEFGHIJKLMNOPQRSTUVWXYZ"):
      |                return False
      |    return True
      |
      |def check_block(block: str) -> bool:
      |    end = len(block) - 1
      |    return checksum(block[0:end]) == int(block[end])
      |
      |def check_card(name_line: str, data_line: str) -> str:
      |    if not valid_name_line(name_line) or not valid_data_line(data_line):
      |        return "INVALID_FORMAT"
      |    number = data_line[0:10]
      |    birth = data_line[13:20]
      |    expiry = data_line[21:28]
      |    if not check_block(number) or not check_block(birth) or not check_block(expiry):
      |        return "INVALID_CHECKSUM"
      |    if not check_block(number + birth + expiry + data_line[35:]):
      |        return "INVALID_CHECKSUM"
      |    return "VALID"
      |
      |def main():
      |    print("Name line:")
      |    name_line = input()
      |    print("Data line:")
      |    data_line = input()
      |    print(check_card(name_line, data_line))
      |
      |if __name__ == "__main__":
      |    main()
      |""".stripMargin)

  test("every text of the language map is shown") {
    val shown = workbook.allChildrenFullSubtree.flatMap(_.shownContents).flatMap(WorkbookContent.flattened).collect { case WorkbookContent.IdBasedContent(id) => id }
    val graders = programs.map(_.graders)
    val titles = workbook.metadata.workbookTitle +: workbook.sections.map(_.metadata.sectionTitle)
    val used = (shown ++ titles ++ graders.flatMap(_.stageHintCards.flatten) ++ graders.flatMap(_.availableGraders).collect { case test: ProgrammingUnitTestGrader => test }.flatMap(_.publicDescription)).map(_.entryKey.toLowerCase).toSet
    val written = ujson.read(Files.readString(Path.of(sys.props("user.dir"), "resources", "languageMaps", "eva", "jppWorkbook", "map-de.json"))).obj.keys
    assertEquals(written.filterNot(text => used(text.toLowerCase)).toSeq, Nil)
  }

  programs.foreach { exercise =>
    test(s"${exercise.elementId.text}: the starting program solves no stage, a solution in Java or Python solves them all") {
      assume(CPythonRuntime.available, "python3 is not installed")
      val checked = stages.filter(_.exercise == exercise).map(_.checkedTests)
      assert(checked.nonEmpty)

      def inBoth(state: ProgrammingState) = Seq(Java, Python).map(language =>
        ProgrammingStateConverter.convertToLanguage(state, language).toOption.getOrElse(fail(s"no form in $language")))

      for {
        started <- Future.traverse(inBoth(exercise.initProgram))(UnitTestVerdicts.of(exercise, _))
        solved <- Future.traverse(inBoth(ProgrammingState.fromRaw(solutions(exercise.elementId.text), Python)))(UnitTestVerdicts.of(exercise, _))
      } yield {
        started.foreach(verdicts => assert(checked.forall(_.exists(verdicts(_) != Verdict.Correct)), verdicts.toString))
        solved.foreach(verdicts => assert(verdicts.values.forall(_ == Verdict.Correct), verdicts.toString))
      }
    }
  }
}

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

/** The JPP workbook's starting programs solve no stage, in either language; a Java and a Python solution solve all. */
class JppWorkbookSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  private val stages = CreateJppWorkbook().createWorkbook.partsInReadingOrder(WorkbookLevel.default).map(_._2.element).collect {
    case stage: ProgrammingExerciseStage => stage
  }

  private val javaSolution =
    """import java.util.ArrayList;
      |import java.util.List;
      |
      |public class Main {
      |    public static int total(List<Integer> values) {
      |        int sum = 0;
      |        for (int value : values) {
      |            sum += value;
      |        }
      |        return sum;
      |    }
      |
      |    public static double average(List<Integer> values) {
      |        if (values.size() == 0) {
      |            return 0.0;
      |        }
      |        return (double) total(values) / values.size();
      |    }
      |
      |    public static int maxPosition(List<Integer> values) {
      |        return maxPositionUpTo(values, values.size() - 1);
      |    }
      |
      |    public static int maximum(List<Integer> values) {
      |        return values.get(maxPosition(values));
      |    }
      |
      |    public static int maxPositionUpTo(List<Integer> values, int end) {
      |        int best = 0;
      |        for (int i = 1; i <= end; i++) {
      |            if (values.get(i) > values.get(best)) {
      |                best = i;
      |            }
      |        }
      |        return best;
      |    }
      |
      |    public static List<Integer> sortValues(List<Integer> values) {
      |        for (int end = values.size() - 1; end > 0; end--) {
      |            int position = maxPositionUpTo(values, end);
      |            int temp = values.get(end);
      |            values.set(end, values.get(position));
      |            values.set(position, temp);
      |        }
      |        return values;
      |    }
      |
      |    public static void main(String[] args) {
      |        List<Integer> values = new ArrayList<>(List.of(5, 3, 4, 2, 7, 6));
      |        System.out.println(total(values));
      |    }
      |}
      |""".stripMargin

  private val pythonSolution =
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
      |""".stripMargin

  test("the list tools' starting program solves no stage, a solution in Java or Python solves them all") {
    assume(CPythonRuntime.available, "python3 is not installed")
    val exercise = stages.head.exercise
    assertEquals(stages.map(_.exercise.elementId).distinct, Seq(exercise.elementId))
    val inPython = ProgrammingStateConverter.convertToLanguage(exercise.initProgram, Python).toOption.getOrElse(fail("no Python form"))
    for {
      started <- Future.traverse(Seq(exercise.initProgram, inPython))(UnitTestVerdicts.of(exercise, _))
      solved <- Future.traverse(Seq(javaSolution -> Java, pythonSolution -> Python))((text, language) =>
        UnitTestVerdicts.of(exercise, ProgrammingState.fromRaw(text, language)))
    } yield {
      started.foreach(verdicts => assert(stages.forall(_.checkedTests.exists(verdicts(_) != Verdict.Correct)), verdicts.toString))
      solved.foreach(verdicts => assert(verdicts.values.forall(_ == Verdict.Correct), verdicts.toString))
    }
  }
}

package it.evadid.vm.conversion.javacode

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.vm.conversion.layer.PipelineMessage
import it.evadid.vm.conversion.writing.WritingPattern
import it.evadid.vm.modules.SystemFunctionality

/** What Java cannot hold as the shared tree has it, changed and reported before [[JavaWriter]] writes. */
private[conversion] object JavaWritingPatterns {
  /** Java's `System.out.println` prints one value: printing several values (Python's `print(a, b)`) is written as one
    * text joined with spaces (`a + " " + b`), which reads back as printing one text. The writer joins them, as only it
    * knows the values' types (`JavaValues`), so the tree stays as it is.
    */
  object PrintedValuesJoined extends WritingPattern {
    override val id = "java-printed-values-joined"
    override val relevant = true
    override val patternDescription: LanguageMap[HumanLanguage] = PipelineMessage(
      "Java prints one value per call: printing several values is written as one text joined with spaces and stays so.",
      "Java gibt je Aufruf einen Wert aus: Mehrere ausgegebene Werte werden als ein mit Leerzeichen verbundener Text geschrieben und bleiben es.")

    override def rewrite(expression: BeExpression, humanLanguage: HumanLanguage): WritingPattern.Rewritten =
      WritingPattern.Rewritten(expression, expression.subtree.collect {
        case call: BeFunctionCall if call.funcDef.intrinsic.exists(SystemFunctionality.intrinsics) && call.arguments.size > 1 => call
      }.toVector.map(call => PipelineMessage(
        s"Java prints one value per call: the ${call.arguments.size} printed values are written as one text joined with spaces and stay so.",
        s"Java gibt je Aufruf einen Wert aus: Die ${call.arguments.size} ausgegebenen Werte werden als ein mit Leerzeichen verbundener Text geschrieben und bleiben es.")))
  }

  /** Java's patterns in the order the writer applies them. */
  val all: Vector[WritingPattern] = Vector(PrintedValuesJoined)
}

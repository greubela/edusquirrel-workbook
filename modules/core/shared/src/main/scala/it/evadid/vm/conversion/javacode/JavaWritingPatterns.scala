package it.evadid.vm.conversion.javacode

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.{BeFor, BeForEach, BeIfElse, BeRepeatNr, BeSequence, BeWhile}
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeDefineVariable}
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.code.usage.{BeAssignVariable, BeFunctionCall}
import it.evadid.vm.conversion.layer.PipelineMessage
import it.evadid.vm.conversion.printing.{EntryFunction, ModuleLayout}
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

  /** Java's loop variable exists only in its loop, while the shared tree (as Python) keeps it: [[BeToJava]] counts a
    * loop whose variable is declared before it (or used after it, which it then declares before the loop with a default)
    * with a fresh variable (`i2`) copied into the variable at the start of each pass; Java's reader reads the copy back
    * as the loop over the variable. The writer does it, as only it knows the scope as it writes, so the tree stays as it
    * is; this reports where. Repeated on purpose: [[declaredBefore]] follows the names `BeToJava` declares as it writes
    * (`JavaScope.declared`), and `BeToJava.countingLoop`/`forEach`/`sequence` say so.
    */
  object LoopVariablesKept extends WritingPattern {
    override val id = "java-loop-variable-kept"
    override val relevant = true
    override val patternDescription: LanguageMap[HumanLanguage] = PipelineMessage(
      "Java's loop variable exists only in its loop: a variable also used outside it is set from a fresh counter (i2) in each pass.",
      "Javas Schleifenvariable gibt es nur in ihrer Schleife: Eine auch außerhalb genutzte Variable wird in jedem Durchlauf aus einem neuen Zähler (i2) gesetzt.")

    override def rewrite(expression: BeExpression, humanLanguage: HumanLanguage): WritingPattern.Rewritten =
      WritingPattern.Rewritten(expression, declaredBefore(expression, humanLanguage).map((name, fresh) => PipelineMessage(
        s"Java's loop variable exists only in its loop: $name, also used outside it, is set from the counter $fresh in each pass.",
        s"Javas Schleifenvariable gibt es nur in ihrer Schleife: $name, auch außerhalb genutzt, wird in jedem Durchlauf aus dem Zähler $fresh gesetzt.")))

    /** Whether the loop variable `variable` of `body(index)` is used after the loop while neither `declared` nor
      * declared before it in `body`: `BeToJava.sequence` then declares it before the loop with a default.
      */
    private[javacode] def usedAfter(body: Seq[BeExpression], index: Int, variable: BeDefineVariable, declared: String => Boolean,
        javaName: BeDefineVariable => String): Boolean = {
      val name = javaName(variable)
      !declared(name) && !body.take(index).exists {
        case BeAssignVariable(assigned, _) => javaName(assigned) == name
        case defined: BeDefineVariable => javaName(defined) == name
        case _ => false
      } && body.drop(index + 1).exists(WritingPattern.mentions(_, name, javaName))
    }

    /** The fresh counter of a loop over the variable `name` declared before it: `name2`, `name3`, … the first not `taken`. */
    private[javacode] def counter(name: String, taken: String => Boolean): String = Iterator.from(2).map(index => s"$name$index").filterNot(taken).next()

    /** The loops `BeToJava` writes with a fresh counter, as the variable's name and the counter's, in writing order. */
    private def declaredBefore(root: BeExpression, humanLanguage: HumanLanguage): Vector[(String, String)] = {
      val names = JavaNames(humanLanguage)
      import names.javaName
      val used = root.subtree.collect { case variable: BeDefineVariable => javaName(variable) }.toSet
      final case class Walk(declared: Set[String], renamed: Vector[(String, String)] = Vector.empty) {
        def declaring(name: String): Walk = copy(declared = declared + name)
        /** `inner`'s renamings after this walk's. */
        def renaming(inner: Walk): Walk = copy(renamed = renamed ++ inner.renamed)
      }
      // `BeToJava.sequence`: a loop variable used after the loop is assigned a default before it.
      def sequence(body: Seq[BeExpression], walk: Walk): Walk = body.zipWithIndex.foldLeft(walk) { case (current, (item, index)) =>
        val variable = item match {
          case loop: BeFor => Some(loop.variable)
          case loop: BeForEach => Some(loop.variable)
          case _ => None
        }
        val keptAfter = variable.filter(usedAfter(body, index, _, walk.declared, javaName)).map(javaName)
        node(item, keptAfter.fold(current)(current.declaring))
      }
      def loop(variable: BeDefineVariable, body: BeSequence, walk: Walk): Walk = {
        val name = javaName(variable)
        val counted = if !walk.declared(name) then walk else
          walk.copy(renamed = walk.renamed :+ (name -> counter(name, fresh => used(fresh) || walk.declared(fresh))))
        sequence(body.body, counted)
      }
      def function(definition: BeDefineFunction, walk: Walk): Walk =
        walk.renaming(sequence(definition.body.body, Walk(walk.declared ++ definition.inputs.map(javaName))))
      def owner(definition: BeDefineClass, walk: Walk): Walk =
        definition.methods.foldLeft(walk)((current, method) => current.renaming(function(method, Walk(definition.attributes.map(javaName).toSet))))
      def node(item: BeExpression, walk: Walk): Walk = item match {
        case nested: BeSequence => sequence(nested.body, walk)
        case branch: BeIfElse => sequence(branch.elseBody.body, sequence(branch.thenBody.body, walk))
        case repeated: BeWhile => sequence(repeated.body.body, walk)
        case repeated: BeRepeatNr => sequence(repeated.body.body, walk)
        case counting: BeFor => loop(counting.variable, counting.body, walk)
        case each: BeForEach => loop(each.variable, each.body, walk)
        case definition: BeDefineFunction => function(definition, walk)
        case definition: BeDefineClass => owner(definition, walk)
        case variable: BeDefineVariable => walk.declaring(javaName(variable))
        case BeAssignVariable(target, _) => walk.declaring(javaName(target))
        case _ => walk
      }
      // `BeToJava.classes`: classes alone, or `Main` with the module's variables declared, its functions and `main`.
      val program = root match {
        case whole: BeStartProgram if EntryFunction.entryClass(whole).nonEmpty => sequence(whole.startSequence.toSeq.flatMap(_.body), Walk(Set.empty))
        case whole: BeStartProgram =>
          val (start, entryBody) = EntryFunction.split(whole)
          val layout = ModuleLayout.of(start)
          val main = Walk(layout.module.collect {
            case BeAssignVariable(target, _) => javaName(target)
            case variable: BeDefineVariable => javaName(variable)
          }.toSet)
          val members = layout.module.foldLeft(main) {
            case (current, _: BeAssignVariable | _: BeDefineVariable) => current
            case (current, other) => current.renaming(node(other, main))
          }
          members.renaming(sequence(layout.main ++ entryBody, main))
        case other => node(other, Walk(Set.empty))
      }
      program.renamed
    }
  }

  /** Java's patterns in the order the writer applies them. */
  val all: Vector[WritingPattern] = Vector(PrintedValuesJoined, LoopVariablesKept)
}

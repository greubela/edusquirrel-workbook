package it.evadid.vm.conversion.snapcode

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.BeSequence
import it.evadid.vm.code.errors.BeSingleLineComment
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.conversion.printing.EntryFunction
import it.evadid.vm.conversion.snapexpression.{SnapControlFlow, SnapExpressionSupport, SnapStaticMembers}
import it.evadid.vm.code.defining.BeDefineVariable
import it.evadid.vm.code.usage.{BeAssignVariable, BeFunctionCall, BeUseValue}
import it.evadid.vm.editing.tree.BeProgramStructure
import it.evadid.vm.types.{BeDataType, BeDataValueLiteral}
import it.evadid.vm.conversion.layer.PipelineMessage
import it.evadid.vm.conversion.writing.{WritingPattern, WritingRewrite}

/** What Snap cannot hold as the shared tree has it, changed and reported before [[SnapWriter]] writes. */
private[conversion] object SnapWritingPatterns {
  /** Snap shows a comment on a block ([[it.evadid.vm.conversion.snapexpression.SnapExpressionSupport.holdsComments]]):
    * comments with none after them in their sequence (at its end, before uncalled code or the entry function's call)
    * are removed.
    */
  object CommentsWithoutBlock extends WritingRewrite {
    override val id = "snap-comments-without-block"
    override val relevant = true
    override val patternDescription: LanguageMap[HumanLanguage] = PipelineMessage(
      "Snap shows a comment on the block after it: comments without one are not converted.",
      "Snap zeigt einen Kommentar am Block nach ihm: Kommentare ohne einen solchen werden nicht übernommen.", "Snap affiche un commentaire sur le bloc qui le suit : les commentaires sans bloc ne sont pas convertis.")

    override def rewrite(expression: BeExpression, humanLanguage: HumanLanguage): WritingPattern.Rewritten = {
      val entryCall = expression match {
        case start: BeStartProgram if EntryFunction.of(start).nonEmpty => start.startSequence.flatMap(_.body.lastOption)
        case _ => None
      }
      val declaredInPlace = SnapExpressionSupport.declaredInPlace(expression)

      def holds(statement: BeExpression) = SnapExpressionSupport.holdsComments(statement, declaredInPlace) && !entryCall.exists(_ eq statement)

      /** The comments of `body` with no statement holding them after them. */
      def orphaned(body: Seq[BeExpression]): Seq[BeSingleLineComment] =
        body.foldRight((List.empty[BeSingleLineComment], false)) {
          case (comment: BeSingleLineComment, (found, held)) => (if held then found else comment :: found, held)
          case (statement, (found, _)) => (found, holds(statement))
        }._1

      val comments = expression.subtree.collect { case sequence: BeSequence => orphaned(sequence.body) }.flatten.toVector

      def removed(node: BeExpression): BeExpression = BeExpression.rewritten(node) {
        case sequence: BeSequence if orphaned(sequence.body).nonEmpty =>
          val dropped = orphaned(sequence.body)
          removed(sequence.copy(body = sequence.body.filterNot(statement => dropped.exists(_ eq statement))))
      }

      WritingPattern.Rewritten(if comments.isEmpty then expression else removed(expression), comments.map { comment =>
        val text = comment.commentStr.getInLanguage(humanLanguage).trim
        val shown = if text.length > 40 then text.take(39) + "…" else text
        PipelineMessage(s"Snap shows a comment on the block after it: the comment \"$shown\" has none and is not converted.",
          s"Snap zeigt einen Kommentar am Block nach ihm: Der Kommentar „$shown“ hat keinen und wird nicht übernommen.", s"Snap affiche un commentaire sur le bloc qui le suit : le commentaire \"$shown\" n’en a pas et n’est pas converti.")
      })
    }
  }

  /** Snap's project variables always hold a value: a program variable declared without one (not a local, which is a
    * script variable, [[SnapExpressionSupport.declaredInPlace]]) starts with its type's default value
    * ([[it.evadid.vm.editing.tree.BeProgramStructure.defaultValue]]), as Java's fields do, unless the reader declares it
    * without a value again: when startup, as the writer lays it out, first sets it to a computed value that does not read
    * it, before calling any of the program's functions. That condition mirrors [[SnapProgramLayout]]'s declarations of
    * program variables (a value written as a literal is the variable's own); a change to one changes the other.
    */
  object ProgramVariablesStartWithValue extends WritingRewrite {
    override val id = "snap-program-variables-start-with-value"
    override val relevant = true
    override val patternDescription: LanguageMap[HumanLanguage] = PipelineMessage(
      "Snap's project variables always hold a value: program variables declared without one start with their type's default value.",
      "Snaps Projektvariablen haben immer einen Wert: Programmvariablen, die ohne einen deklariert sind, beginnen mit dem Standardwert ihres Typs.", "Les variables de projet de Snap ont toujours une valeur : les variables du programme déclarées sans valeur commencent avec la valeur par défaut de leur type.")

    /** The types whose default value Snap shows; a variable of another type stays as it is. */
    private val valued = Set[BeDataType](BeDataType.Int, BeDataType.Numeric, BeDataType.Boolean, BeDataType.String)

    override def rewrite(expression: BeExpression, humanLanguage: HumanLanguage): WritingPattern.Rewritten = {
      // Snap names static members `Owner.member` and runs the entry function's body in the green flag script.
      val program = SnapStaticMembers.flattened(expression)
      val startup = program match {
        case start: BeStartProgram => EntryFunction.lowered(start).startSequence.toSeq.flatMap(_.body)
        case _ => Nil
      }
      val local = SnapExpressionSupport.declaredInPlace(program)
      val functions = SnapExpressionSupport.collectUserFunctionArities(program).keySet

      def callsFunction(statement: BeExpression) = statement.subtree.exists {
        case call: BeFunctionCall => functions(SnapExpressionSupport.pythonName(call))
        case _ => false
      }

      def mentions(node: BeExpression, name: String) = WritingPattern.mentions(node, name, SnapControlFlow.variableName)

      def keptWithoutValue(name: String) = {
        val index = startup.indexWhere(mentions(_, name))
        index >= 0 && !startup.take(index).exists(callsFunction) && (startup(index) match {
          case BeAssignVariable(target, value) => SnapControlFlow.variableName(target) == name &&
            !SnapReporters.isSlotLiteral(value) && !mentions(value, name)
          case _ => false
        })
      }

      def starts(statement: BeExpression): Option[BeDefineVariable] = statement match {
        case variable: BeDefineVariable if variable.initValue.isEmpty && valued(variable.variableType) && !local.exists(_ eq variable) &&
          !keptWithoutValue(SnapControlFlow.variableName(variable)) => Some(variable)
        case _ => None
      }

      val declared = program.subtree.collect { case sequence: BeSequence => sequence.body.flatMap(starts) }.flatten.toVector

      def valuedBody(node: BeExpression): BeExpression = BeExpression.rewritten(node) {
        case sequence: BeSequence if sequence.body.exists(starts(_).nonEmpty) => valuedBody(sequence.copy(body = sequence.body.map(statement =>
          starts(statement).fold(statement)(variable => BeAssignVariable(variable, BeProgramStructure.defaultValue(variable.variableType))))))
      }

      WritingPattern.Rewritten(if declared.isEmpty then expression else valuedBody(program), declared.map { variable =>
        val name = SnapControlFlow.variableName(variable)
        val value = BeProgramStructure.defaultValue(variable.variableType) match {
          case BeUseValue(BeDataValueLiteral(literal), _) => literal
          case other => other.toString
        }
        PipelineMessage(s"Snap's project variables always hold a value: $name starts with $value.",
          s"Snaps Projektvariablen haben immer einen Wert: $name beginnt mit $value.", s"Les variables de projet de Snap ont toujours une valeur : $name commence avec $value.")
      })
    }
  }

  /** Snap's patterns in the order the writer applies them. */
  val all: Vector[WritingRewrite] = Vector(CommentsWithoutBlock, ProgramVariablesStartWithValue)
}

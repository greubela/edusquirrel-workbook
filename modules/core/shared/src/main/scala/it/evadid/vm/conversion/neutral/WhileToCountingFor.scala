package it.evadid.vm.conversion.neutral

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.conversion.layer.SourceSpan
import it.evadid.vm.conversion.layer.{PipelineLocation, PipelineMessage}
import it.evadid.vm.conversion.neutral.NeutralExpression as E
import it.evadid.vm.conversion.neutral.NeutralStatement as S
import it.evadid.vm.conversion.layer.SameTypePattern

/** Module 4: a while loop that counts becomes a counting loop, in every language:
  *
  * {{{
  * i = start            for i in range(start, stop, step):
  * while i < stop:   →      body
  *     body
  *     i = i + step
  * }}}
  *
  * The counter is set right before the loop and changed only by the loop's last statement, by a whole-number literal in
  * the direction of the bound (`<`, `<=`, `>`, `>=`); the bound uses no name the body assigns. The pattern is defined on
  * a scope (a function's body, or the program's startup code): the counter must belong to it (a function's counter is
  * no `global` or parameter) and appear nowhere else in it, also not after the loop, as a while loop leaves it one step
  * past the bound. Startup code's scope is the whole program, as functions may read its variables. Every eligible loop
  * is replaced.
  */
private[conversion] object WhileToCountingFor extends SameTypePattern[NeutralProgram] {
  override val id = "neutral-while-to-counting-for"

  /** Relevant: written back, the while loop is a counting loop (`for`). */
  override val relevant: Boolean = true

  override val patternDescription: LanguageMap[HumanLanguage] = PipelineMessage(
    "A while loop that counts with a variable of its own becomes a counting loop.",
    "Eine while-Schleife, die mit einer eigenen Variable zählt, wird eine Zählschleife.", "Une boucle while qui compte avec sa propre variable devient une boucle de comptage.")

  override def matchesPattern(ast: NeutralProgram): Boolean = replaced(ast) != ast

  override protected def astWithReplacement(in: NeutralProgram): NeutralProgram = replaced(in)

  /** The while loops written as such that become counting loops. */

  /** The neutral layer keeps only spans, not their modules. */
  override def replacedLocations(ast: NeutralProgram): Seq[PipelineLocation] = {
    def origins(program: NeutralProgram) = program.subtree.collect { case S.While(_, _, Some(origin)) => origin }.toSeq

    val remaining = origins(replaced(ast)).toSet
    origins(ast).filterNot(remaining).map(PipelineLocation(None, _))
  }


  private def replaced(program: NeutralProgram): NeutralProgram = NeutralProgram(scope(program.statements, program.statements, Set.empty))

  /** The statements of one scope (`whole`), whose counters must not be in `foreign`, with nested scopes replaced too. */
  private def scope(statements: Seq[NeutralStatement], whole: Seq[NeutralStatement], foreign: Set[String]): Seq[NeutralStatement] = {
    val nested = statements.map {
      case definition: S.FunctionDef =>
        val globals = definition.body.collect { case S.Global(names) => names }.flatten.toSet
        definition.copy(body = scope(definition.body, definition.body, globals ++ definition.parameters.map(_.name)))
      case definition: S.ClassDef => definition.copy(methods = definition.methods.map(method =>
        method.copy(body = scope(method.body, method.body, method.parameters.map(_.name).toSet))))
      case other => NeutralTree.withBodies(other)(scope(_, whole, foreign))
    }
    loops(nested.toList, whole, foreign)
  }

  private def loops(statements: List[NeutralStatement], whole: Seq[NeutralStatement], foreign: Set[String]): List[NeutralStatement] = statements match {
    case (init@S.Assign(counter, typeHint, start, _)) :: (loop: S.While) :: rest =>
      counting(counter, typeHint, start, loop, whole, foreign) match {
        // The counting loop stands where its counter was set (a Java `for` loop's header).
        case Some(replacement) => replacement.toList.map(statement => init.origin.fold(statement)(S.located(statement, _))) ++ loops(rest, whole, foreign)
        case None => init :: loops(loop :: rest, whole, foreign)
      }
    case first :: rest => first :: loops(rest, whole, foreign)
    case Nil => Nil
  }

  private val ascending = Set(NeutralOperator.Less, NeutralOperator.LessEqual)
  private val descending = Set(NeutralOperator.Greater, NeutralOperator.GreaterEqual)

  private def counting(counter: String, typeHint: Option[NeutralType], start: NeutralExpression, loop: S.While,
      whole: Seq[NeutralStatement], foreign: Set[String]): Option[Seq[NeutralStatement]] = (loop.condition, loop.body.lastOption) match {
    case (E.Binary(comparison, E.Name(`counter`), bound), Some(S.Assign(`counter`, None, E.Binary(change, E.Name(`counter`), amount), _)))
      if (ascending(comparison) || descending(comparison)) && (change == NeutralOperator.Plus || change == NeutralOperator.Minus) =>
      val body = loop.body.init
      val step = E.wholeNumber(amount).map(value => if change == NeutralOperator.Plus then value else -value).filter(_ != 0)
      val assignedInBody = body.flatMap(assigned).toSet
      // The counter appears in this scope only in its initialisation and in the loop (`whole` holds them before nested
      // scopes were replaced, which leaves this counter's occurrences as they are).
      val own = NeutralTree.occurrences(S.Assign(counter, typeHint, start), counter) + NeutralTree.occurrences(loop, counter)
      val eligible = !foreign(counter) && whole.map(NeutralTree.occurrences(_, counter)).sum == own && !assignedInBody(counter) &&
        NeutralTree.names(bound).intersect(assignedInBody).isEmpty && !NeutralTree.names(start).contains(counter)
      step.filter(value => eligible && (value > 0) == ascending(comparison)).map { value =>
        val stop = comparison match {
          case NeutralOperator.LessEqual => E.offset(bound, 1)
          case NeutralOperator.GreaterEqual => E.offset(bound, -1)
          case _ => bound
        }
        S.countingLoop(counter, start, stop, value, body, counterObserved = body.exists(NeutralTree.names(_).contains(counter)), typeHint)
      }
    case _ => None
  }

  /** The variables a statement assigns, nested statements included. */
  private def assigned(statement: NeutralStatement): Seq[String] = (statement match {
    case S.Assign(name, _, _, _) => Seq(name)
    case S.Declare(name, _, _, _) => Seq(name)
    case S.For(variable, _, _, _, _, _, _, _) => Seq(variable)
    case S.ForEach(variable, _, _, _) => Seq(variable)
    case _ => Nil
  }) ++ statement.children.collect { case nested: NeutralStatement => nested }.flatMap(assigned)
}

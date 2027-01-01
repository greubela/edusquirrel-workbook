package it.evadid.vm.conversion.neutral

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.core.datastructures.language.MessageText
import it.evadid.vm.conversion.layer.{AppliedPattern, Messages, PipelineSteps, SameTypePattern}
import it.evadid.vm.conversion.neutral.NeutralExpression as E
import it.evadid.vm.conversion.neutral.NeutralStatement as S
import it.evadid.vm.diagnostics.{CodeLocation, Diagnostic}
import it.evadid.vm.naming.{ErrorKind, ErrorNames}

/** Module 4: a program's error classes as `language` writes errors of the shared kinds ([[ErrorKind]]). A class the
  * shared tree has no kind for is the one of the closest kind ([[ErrorNames.closestIn]]), and any other one the
  * program throws or catches without defining it is the general one: `IOException` reads `RuntimeException`. Python's
  * `raise ValueError` makes an error without a message, `raise ValueError()`. Afterwards
  * [[it.evadid.vm.conversion.intrinsics.ReadIntrinsicCalls]] reads the classes as the shared ones.
  */
private[conversion] final case class ErrorClasses(language: ProgrammingLanguage) extends SameTypePattern[NeutralProgram] {
  override val id = s"error-classes-read-${PipelineSteps.languagePrefix(language)}"

  /** Relevant: written back, a class without a kind of its own is another one, which also catches other errors. */
  override val relevant = true

  override val patternDescription: MessageText = Messages("Pattern-error-classes-read", Messages.code(language.toString))

  /** The classes of the kinds the language has, read as they are. */
  private val classes: Set[String] = ErrorNames.classesOf(language).keySet

  override def matchesPattern(ast: NeutralProgram): Boolean = replaced(ast) != ast

  override protected def astWithReplacement(in: NeutralProgram): NeutralProgram = replaced(in)

  /** One report per class read as another at each statement naming it, with both. */
  override def applications(ast: NeutralProgram): Seq[Diagnostic] = {
    val reading = Reading(ast)
    for {
      statement <- ast.subtree.collect { case statement: NeutralStatement => statement }.toSeq
      origin <- S.originOf(statement).toSeq
      own = NeutralTree.withBodies(statement)(_ => Nil)
      (written, read) <- (own match {
        case S.Throw(E.Name(name), _) if reading.isClass(name) => Map(name -> s"${reading.names.getOrElse(name, name)}()")
        case _ => reading.names.filter((name, read) => renamed(NeutralProgram(Seq(own)), Map(name -> read)).statements != Seq(own))
      })
    } yield AppliedPattern.diagnostic(info, Messages("ErrorClassRead", Messages.code(written), Messages.code(read)), origin)
  }

  private def replaced(program: NeutralProgram): NeutralProgram = {
    val reading = Reading(program)

    def statement(value: NeutralStatement): NeutralStatement = NeutralTree.withBodies(value)(_.map(statement)) match {
      case thrown@S.Throw(E.Name(name), _) if reading.isClass(name) => thrown.copy(error = E.Construct(name, Nil))
      case other => other
    }

    renamed(NeutralProgram(program.statements.map(statement)), reading.names)
  }

  private def renamed(program: NeutralProgram, names: Map[String, String]): NeutralProgram =
    NeutralTree.renamed(program)(name => names.getOrElse(name, name), Some(identity))

  /** How the error classes of `program` are read: `names` has the class each one without a kind of its own is read as. */
  private final class Reading(program: NeutralProgram) {
    /** The names the program gives its own classes, functions and variables. */
    private val defined: Set[String] = program.subtree.collect {
      case definition: S.ClassDef => Seq(definition.name)
      case definition: S.FunctionDef => definition.name +: definition.parameters.map(_.name)
      case declaration: S.Declare => Seq(declaration.name)
      case assignment: S.Assign => Seq(assignment.name)
      case loop: S.For => Seq(loop.variable)
      case loop: S.ForEach => Seq(loop.variable)
      case S.Try(_, handlers, _) => handlers.flatMap(_.variable)
    }.flatten.toSet

    private val closest = ErrorNames.closestIn(language)

    private val thrownOrCaught: Set[String] = program.subtree.collect {
      case S.Throw(error, _) => thrownClass(error).toSeq
      case S.Try(_, handlers, _) => handlers.map(_.caught)
    }.flatten.toSet

    val names: Map[String, String] = ((closest.keySet ++ thrownOrCaught) -- defined -- classes).flatMap(name =>
      ErrorNames.nameIn(closest.getOrElse(name, ErrorKind.General), language).map(name -> _)).toMap

    def isClass(name: String): Boolean = names.contains(name) || classes(name) && !defined(name)

    /** The class a thrown value is made of or, in Python, is: a name written like a class's. */
    private def thrownClass(error: NeutralExpression): Option[String] = (error match {
      case E.Construct(name, _) => Some(name)
      case E.Call(Seq(name), _) => Some(name)
      case E.Name(name) => Some(name)
      case _ => None
    }).filter(_.headOption.exists(_.isUpper))
  }
}

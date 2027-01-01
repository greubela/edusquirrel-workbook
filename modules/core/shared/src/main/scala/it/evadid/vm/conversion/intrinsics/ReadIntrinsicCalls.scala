package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.MessageText

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.conversion.layer.Messages
import it.evadid.vm.conversion.layer.PipelineSteps
import it.evadid.vm.conversion.neutral.{NeutralExpression, NeutralFunctionKind, NeutralProgram, NeutralTree}
import it.evadid.vm.conversion.neutral.NeutralExpression as E
import it.evadid.vm.conversion.neutral.NeutralStatement as S
import it.evadid.vm.conversion.layer.SameTypePattern
import it.evadid.vm.naming.{ErrorNames, SourceNames}

/** Module 5: calls `language` writes for a shared built-in or library function ([[SharedOperations]]) become their
  * shared meaning, e.g. Java's `Math.pow(a, b)` becomes `a ** b` and Python's `math.sqrt(x)` the shared `sqrt(x)`;
  * constants written as names or fields ([[SharedOperations.constant]]: `Math.PI`, `HIGH`) become calls without arguments, and the
  * classes of its errors ([[ErrorNames.classesOf]]: `ValueError`) the shared ones. Names a
  * built-in takes ([[SharedOperations.reservedNames]]) are the built-in's alone: a function, class or variable the
  * program defines so at module level is renamed with a trailing underscore wherever it stands (a function `len` and
  * its calls become `len_`), as writers keep such names apart ([[SourceNames.identifier]]). A method or field keeps
  * its name, as it is reached through its class or instance. Only a library the program holds as its own
  * definitions (Java's `WorkbookHelper`) shadows the calls of it ([[SharedOperations.meaning]]).
  */
private[conversion] final case class ReadIntrinsicCalls(language: ProgrammingLanguage) extends SameTypePattern[NeutralProgram] {
  override val id = s"intrinsics-read-${PipelineSteps.languagePrefix(language)}"

  /** Relevant: a meaning is written back in the language's one spelling, which may differ from the one read (Python's
    * `pow(a, b)` as `a ** b`, Java's `java.util.Map.of` as `Map.of`).
    */
  override val relevant: Boolean = true

  override val patternDescription: MessageText = Messages("Pattern-intrinsics-read", Messages.code(language.toString))

  override def matchesPattern(ast: NeutralProgram): Boolean = replaced(ast) != ast

  override protected def astWithReplacement(in: NeutralProgram): NeutralProgram = replaced(in)


  private def replaced(read: NeutralProgram): NeutralProgram = {
    val program = keptApart(read)
    val defined = program.subtree.collect {
      case definition: S.FunctionDef if definition.kind == NeutralFunctionKind.Function => definition.name
      case definition: S.ClassDef => definition.name
    }.toSet

    /** A constant the language writes as a name or field ([[SharedOperations.constant]]) as its call, unless `defined` shadows it. */
    object Constant {
      def unapply(value: NeutralExpression): Option[NeutralExpression] = written(value)
        .flatMap(SharedOperations.constant(language, _))
    }

    val meant = NeutralTree.rewriteExpressions(program) {
      case Constant(call) => call
      case call@E.Call(path, arguments) if SharedOperations.meaning(language, path, arguments, defined).nonEmpty =>
        SharedOperations.meaning(language, path, arguments, defined).get
    }
    if errorClasses.isEmpty then meant else NeutralTree.renamed(meant)(name => errorClasses.getOrElse(name, name), Some(identity))
  }

  /** The shared classes of the errors `language` has, by its names. */
  private val errorClasses: Map[String, String] =
    ErrorNames.classesOf(language).view.mapValues(_.className.universalInterpretation()).toMap

  /** `program` with each name it defines at module level that a built-in takes renamed, wherever it stands: kept apart
    * ([[SourceNames.apart]]) as often as it takes to differ from the program's other names (`len_`, or `len__` beside
    * the program's own `len_`). A name defined only inside a function (a parameter `max`) hides the built-in there
    * alone, which the binder's scopes decide, so it keeps its name.
    */
  private def keptApart(program: NeutralProgram): NeutralProgram = {
    val reserved = SharedOperations.reservedNames(language)
    val clashing = program.statements.flatMap {
      case definition: S.FunctionDef => Seq(definition.name)
      case definition: S.ClassDef => Seq(definition.name)
      case declaration: S.Declare => Seq(declaration.name)
      case assignment: S.Assign => Seq(assignment.name)
      case loop: S.For => Seq(loop.variable)
      case loop: S.ForEach => Seq(loop.variable)
      case _ => Nil
    }.filter(reserved).toSet
    if clashing.isEmpty then program
    else {
      val taken = program.statements.flatMap(NeutralTree.names).toSet ++ program.subtree.collect {
        case definition: S.FunctionDef => definition.name
        case definition: S.ClassDef => definition.name
        case E.Call(path, _) if path.size == 1 => path.mkString
      }
      val renamed = clashing.map(name => name -> Iterator.iterate(SourceNames.apart(name))(SourceNames.apart).dropWhile(taken).next()).toMap
      NeutralTree.renamed(program)(name => renamed.getOrElse(name, name), Some(identity))
    }
  }

  /** A name or a member of a name as its path, as constants are written ([[SharedOperations.constant]]). */
  private def written(value: NeutralExpression): Option[Seq[String]] = value match {
    case E.Name(name) => Some(Seq(name))
    case E.Member(E.Name(owner), name) => Some(Seq(owner, name))
    case _ => None
  }
}

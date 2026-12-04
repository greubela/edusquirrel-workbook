package it.evadid.vm.conversion.views

import it.evadid.vm.analysis.feedback.PythonSourceFacts
import it.evadid.vm.analysis.feedback.PythonSourceFacts.{Import, ModuleFunction, Named}
import it.evadid.vm.conversion.layer.GenericAstElement
import it.evadid.vm.conversion.layer.Phase.Parsed
import it.evadid.vm.conversion.layer.SourceSpan
import it.evadid.vm.conversion.project.{ModuleId, SourceKind}
import it.evadid.vm.conversion.pythoncode.*

/** [[PythonSourceFacts]] read from a Python text's Parsed tree as the learner wrote it: the grammar step, cached per
  * text ([[PythonProgramParser.parseModuleStep]]). The pipeline's parse reads the same tree but blanks library code such
  * as `import math` first, which feedback must see.
  */
private[vm] object PythonSourceFactsReading {
  /** The facts of `source` without the module functions named in `without`, as if their definitions were not written. */
  def apply(source: String, without: Set[String]): PythonSourceFacts = {
    val statements = PythonProgramParser.parseModuleStep((ModuleId.forKind(SourceKind.PythonModule), source)).toOption.fold(Vector.empty)(_.statements)
    of(source, statements.filterNot {
      case function: PythonFunctionDef[Parsed] => without(function.name)
      case _ => false
    })
  }

  private type Node = PythonAstElement[Parsed]

  private def of(text: String, statements: Vector[PythonStatement[Parsed]]): PythonSourceFacts = {
    val nodes = statements.flatMap(_.subtree).collect { case node: Node @unchecked => node }
    val uses = statements.flatMap(names(text, _))
    def used(name: String, outside: Option[SourceSpan] = None): Boolean =
      uses.exists((use, at) => use == name && !outside.exists(_.contains(at)))
    val imports = nodes.collect {
      case statement: PythonImport[Parsed] => Import(statement.span.startLine,
        ((statement.module -> statement.alias) +: statement.others).map((module, alias) => alias.getOrElse(module.takeWhile(_ != '.'))))
      case statement: PythonImportFrom[Parsed] => Import(statement.span.startLine,
        if statement.importAll then Vector.empty else statement.names.zipWithIndex.map((name, index) => statement.aliases.lift(index).flatten.getOrElse(name)))
    }
    def calls(callee: PythonExpression[Parsed] => Boolean): Int = nodes.count {
      case PythonCall(_, called, _) => callee(called)
      case _ => false
    }
    def named(name: String): PythonExpression[Parsed] => Boolean = {
      case PythonName(_, `name`) => true
      case _ => false
    }
    // A module's members, as `module.member`, through an alias, or imported by name.
    def member(module: String, wanted: String => Boolean): PythonExpression[Parsed] => Boolean = {
      val modules = nodes.collect { case PythonImport(_, first, alias, others) =>
        ((first -> alias) +: others).collect { case (`module`, Some(alias)) => alias }
      }.flatten.toSet + module
      val members = nodes.collect { case statement: PythonImportFrom[Parsed] if statement.module == module && statement.level == 0 =>
        statement.names.zipWithIndex.map((name, index) => statement.aliases.lift(index).flatten.getOrElse(name) -> name)
      }.flatten.toMap
      {
        case PythonAttribute(_, PythonName(_, owner), name) => modules(owner) && wanted(name)
        case PythonName(_, name) => members.get(name).exists(wanted)
        case _ => false
      }
    }
    val buildsCollection = Set("dict", "set", "frozenset", "defaultdict", "Counter")
    PythonSourceFacts(
      imports = imports,
      unusedImports = imports.flatMap(statement => statement.names.filterNot(used(_)).map(Named(_, statement.line))),
      functions = statements.collect { case function: PythonFunctionDef[Parsed] =>
        val body = own(function.body)
        ModuleFunction(function.name, function.signature.startLine, returns = body.exists(_.isInstanceOf[PythonReturn[?]]),
          stub = function.body.statements.forall {
            case _: PythonPass[?] | _: PythonComment[?] => true
            case PythonExpressionStatement(_, PythonLiteral(_, PythonLiteralKind.Ellipsis, _)) => true
            case _ => false
          }, used = used(function.name, outside = Some(function.span)))
      },
      printCalls = calls(named("print")),
      inputCalls = calls(named("input")),
      sleepCalls = calls(member("time", _ == "sleep")),
      randomUses = {
        val random = member("random", _ => true)
        nodes.count {
          case expression: PythonExpression[Parsed] @unchecked => random(expression)
          case _ => false
        }
      },
      passStatements = nodes.count(_.isInstanceOf[PythonPass[?]]),
      endlessLoops = nodes.count {
        case PythonWhile(_, PythonLiteral(_, PythonLiteralKind.Boolean, "True"), _, _) => true
        case _ => false
      },
      loopDepth = statements.map(loopDepth).maxOption.getOrElse(0),
      appendingNestedFor = nodes.exists {
        case outer: PythonFor[Parsed] => outer.body.subtree.exists {
          case inner: PythonFor[?] =>
            val body = inner.body.subtree.toVector
            !body.exists(_.isInstanceOf[PythonBreak[?]]) && body.count {
              case PythonCall(_, PythonAttribute(_, _, "append"), _) => true
              case _ => false
            } == 1
          case _ => false
        }
        case _ => false
      },
      listComprehensions = nodes.exists {
        case comprehension: PythonComprehension[?] => comprehension.kind == PythonComprehensionKind.List
        case _ => false
      },
      dictionariesOrSets = nodes.exists {
        case _: PythonDict[?] | _: PythonSet[?] => true
        case comprehension: PythonComprehension[?] => comprehension.kind == PythonComprehensionKind.Dict || comprehension.kind == PythonComprehensionKind.Set
        case PythonCall(_, PythonName(_, name), _) => buildsCollection(name)
        case PythonCall(_, PythonAttribute(_, _, name), _) => buildsCollection(name)
        case _ => false
      },
      underscoreVariables = nodes.collect {
        case PythonAssignment(origin, PythonName(_, name), _, Some(_)) if name.length > 1 && name.startsWith("_") => Named(name, origin.span.startLine)
      },
      statementLines = nodes.collect {
        case _: PythonComment[?] => None
        case statement: PythonStatement[?] => Some(statement.span.startLine)
      }.flatten.distinct.size)
  }

  /** The nodes of a function's body that are its own: not inside a nested function, lambda or class. */
  private def own(node: GenericAstElement): Vector[GenericAstElement] = node +: node.children.toVector.flatMap {
    case _: PythonFunctionDef[?] | _: PythonLambda[?] | _: PythonClassDef[?] => Vector.empty
    case child => own(child)
  }

  private def loopDepth(node: GenericAstElement): Int = {
    val inner = node.children.map(loopDepth).maxOption.getOrElse(0)
    node match {
      case _: PythonFor[?] | _: PythonWhile[?] => inner + 1
      case _ => inner
    }
  }

  /** The names `node` uses, each with where: its name nodes, and the names mentioned in the parts the grammar keeps as
    * text (decorators, type hints, f-string fields, unreadable lines).
    */
  private def names(text: String, node: GenericAstElement): Vector[(String, SourceSpan)] = node.subtree.toVector.flatMap {
    case PythonName(origin, name) => Vector(name -> origin.span)
    case function: PythonFunctionDef[?] => mentioned(function.span, function.decorators ++ function.returnType.map(_.spelling))
    case owner: PythonClassDef[?] => mentioned(owner.span, owner.decorators)
    case parameter: PythonParameter[?] => mentioned(parameter.span, parameter.typeHint.map(_.spelling).toSeq)
    case assignment: PythonAssignment[?] => mentioned(assignment.span, assignment.typeHint.map(_.spelling).toSeq)
    case PythonLiteral(origin, PythonLiteralKind.PrefixedText, raw) => mentioned(origin.span, formatted(raw).toSeq)
    case PythonAdjacentStrings(origin, pieces) => mentioned(origin.span, pieces.flatMap(formatted))
    case unreadable: PythonUnparsable[?] => mentioned(unreadable.span, Seq(unreadable.span.text(text)))
    case _ => Vector.empty
  }

  private def mentioned(span: SourceSpan, texts: Seq[String]): Vector[(String, SourceSpan)] =
    texts.toVector.flatMap(identifiers).map(_ -> span)

  /** The replacement fields of an f-string as written (`f"{total:.2f}"` → `total:.2f`); none for other strings. */
  private def formatted(raw: String): Option[String] =
    Option.when(raw.takeWhile(_.isLetter).exists(prefix => prefix == 'f' || prefix == 'F'))(
      FormatField.findAllMatchIn(raw.replace("{{", "").replace("}}", "")).map(_.group(1)).mkString(" "))

  private val FormatField = """\{([^{}]*)\}""".r
  private val Identifier = """[A-Za-z_][A-Za-z0-9_]*""".r

  /** The identifiers a part kept as text mentions: the one scan of such parts. */
  private def identifiers(code: String): Iterator[String] = Identifier.findAllIn(code)
}

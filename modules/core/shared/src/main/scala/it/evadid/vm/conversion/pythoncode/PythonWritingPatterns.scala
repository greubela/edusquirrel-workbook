package it.evadid.vm.conversion.pythoncode

import it.evadid.vm.conversion.ClassHierarchy
import it.evadid.vm.code.defining.{
  BeAttributeSignature, BeDefineAttribute, BeDefineClass, BeNamedFunction, BeDefineVariable, BeFunctionSignature, BeFunctionWithBody,
  BeVisibility
}
import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, Python}
import it.evadid.core.datastructures.language.MessageText
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.{BeFor, BeForEach, BeSequence, BeTry}
import it.evadid.vm.code.usage.{BeAssignMember, BeAssignVariable, BeCurrentInstance, BeFunctionCall, BeMemberAccess, BeUseValue}
import it.evadid.vm.types.{BeDataValueLiteral, BeDataValueUnit, BeUseValueReference}
import it.evadid.vm.conversion.ClassHierarchy
import it.evadid.vm.conversion.layer.Messages
import it.evadid.vm.conversion.writing.{ErrorKindsWritten, NamesKeptApart, WritingPattern, WritingRewrite}
import it.evadid.vm.naming.BeEntityName

/** What Python cannot hold as the shared tree has it, changed and reported before [[PythonWriter]] writes. Each change
  * stays when the written text is read back.
  */
private[conversion] object PythonWritingPatterns {
  /** Python defines one function per name in a module or class, while the shared tree tells overloads apart by their
    * number of parameters. Of the functions (or the methods of one class and of those overriding them) of one name, the one with the fewest
    * parameters
    * keeps it, each other one is `name_<count>` (a name the program does not use otherwise), its calls too.
    */
  object OverloadsRenamed extends WritingRewrite {
    override val id = "python-overloads-renamed"
    override val relevant = true

    override def rewrite(expression: BeExpression, humanLanguage: HumanLanguage): WritingPattern.Rewritten = {
      val overloads = renamed(expression, humanLanguage)
      WritingPattern.Rewritten(named(expression, overloads), overloads.map { overload =>
        val parameters = overload.definition.inputs.map(input => PythonNames(humanLanguage).entityName(input.name)).mkString(", ")
        val signature = s"${owner(overload.definition, humanLanguage).fold("")(_ + ".")}${overload.spelled}($parameters)"
        Messages("PythonOverloadRenamed", Messages.code(signature), Messages.code(overload.written))
      })
    }

    /** One overload written under another name. */
    private final case class Renamed(definition: BeFunctionSignature, spelled: String, written: String)

    private def renamed(expression: BeExpression, humanLanguage: HumanLanguage): Vector[Renamed] = {
      val names = PythonNames(humanLanguage)

      def spelled(definition: BeFunctionSignature) = names.entityName(definition.name)

      val definitions = expression.subtree.collect {
        case definition: BeNamedFunction if !definition.signature.isConstructor => definition.signature
      }
      val used = expression.subtree.flatMap {
        case definition: BeNamedFunction => Seq(definition.signature.name)
        case attribute: BeDefineAttribute => Seq(attribute.signature.name)
        case variable: BeDefineVariable => Seq(variable.name)
        case owner: BeDefineClass => Seq(owner.name)
        case call: BeFunctionCall => Seq(call.signature.name)
        case _ => Nil
      }.map(names.entityName).toSet
      val hierarchy = ClassHierarchy.of(expression)
      val overloads = definitions.groupBy(definition => hierarchy.family(definition) -> spelled(definition)).toVector
        .sortBy(group => definitions.indexOf(group._2.head))
        .flatMap((_, group) => group.sortBy(_.inputs.size).dropWhile(_.inputs.size == group.map(_.inputs.size).min))
      overloads.foldLeft((Vector.empty[Renamed], used)) { case ((done, taken), definition) =>
        val base = s"${spelled(definition)}_${definition.inputs.size}"
        // One that overrides another is written as that one.
        val family = done.find(other => other.spelled == spelled(definition) && other.definition.inputs.size == definition.inputs.size &&
          definition.owner.nonEmpty && hierarchy.family(other.definition) == hierarchy.family(definition))
        val written = family.fold(if taken(base) then numbered(base, taken) else base)(_.written)
        (done :+ Renamed(definition, spelled(definition), written), taken + written)
      }._1
    }

    /** `expression` with the `renamed` overloads under their written names, their calls too. */
    private def named(expression: BeExpression, renamed: Vector[Renamed]): BeExpression = if renamed.isEmpty then expression else {
      val written = renamed.map(overload => overload.definition.reference -> BeEntityName.fromCodeString(overload.written)).toMap

      def rename(signature: BeFunctionSignature) =
        written.get(signature.reference).fold(signature)(name => signature.copy(kind = signature.kind.named(name)))

      def rewrite(node: BeExpression): BeExpression = BeExpression.withChildren(node)(rewrite) match {
        case definition: BeNamedFunction => definition.withSignature(rename(definition.signature))
        case call: BeFunctionCall => call.copy(signature = rename(call.signature))
        case other => other
      }

      rewrite(expression)
    }
  }

  /** Python shows a member's visibility by its name (`_x` protected, `__x` private, [[PythonMemberVisibility]]); a
    * package-private member has no prefix, so it becomes public, as reading the written text gives it.
    */
  object PackageMembersPublic extends WritingRewrite {
    override val id = "python-package-members-public"
    override val relevant = true

    override def rewrite(expression: BeExpression, humanLanguage: HumanLanguage): WritingPattern.Rewritten =
      WritingPattern.Rewritten(withVisibilities(expression)(member = {
        case BeVisibility.Package => BeVisibility.Public
        case other => other
      }, owner = identity), classes(expression).flatMap { owner =>
        val members = owner.allAttributes.map(_.signature).filter(_.visibility == BeVisibility.Package)
          .map(attribute => s"${className(owner, humanLanguage)}.${PythonNames(humanLanguage).entityName(attribute.name)}") ++
          owner.functions.map(_.signature).filter(_.visibility == BeVisibility.Package).map(function =>
            if function.isConstructor then s"${className(owner, humanLanguage)}()"
            else s"${className(owner, humanLanguage)}.${PythonNames(humanLanguage).entityName(function.name)}()")
        members.map(member => Messages("PythonPackageMemberPublic", Messages.code(member)))
      })
  }

  /** Python shows no class visibility: a class other than package-private (Java's `public class`) becomes
    * package-private, as reading the written text gives it.
    */
  object ClassVisibilityDropped extends WritingRewrite {
    override val id = "python-class-visibility-dropped"
    override val relevant = true

    override def rewrite(expression: BeExpression, humanLanguage: HumanLanguage): WritingPattern.Rewritten =
      WritingPattern.Rewritten(withVisibilities(expression)(member = identity, owner = _ => BeVisibility.Package),
        classes(expression).filter(_.visibility != BeVisibility.Package).map { owner =>
          val modifier = owner.visibility.toString.toLowerCase
          Messages("PythonClassVisibilityDropped", Messages.code(modifier), Messages.code(className(owner, humanLanguage)))
        })
  }

  /** Python evaluates a value in the class body once, for all objects, before later classes exist. An attribute whose
    * value is made for each object (a list, an object, a call) is declared there without it and gets it first thing in
    * the constructor, which a class without one gets: `self.items = []`. Values that cannot change stay in the class body.
    */
  object AttributeValuesInConstructor extends WritingRewrite {
    override val id = "python-attribute-values-in-constructor"
    override val relevant = true

    override def rewrite(expression: BeExpression, humanLanguage: HumanLanguage): WritingPattern.Rewritten = {
      val hierarchy = ClassHierarchy.of(expression)
      val changed = classes(expression).flatMap(owner => perObject(owner).map(attribute => s"${className(owner, humanLanguage)}." +
        PythonNames(humanLanguage).memberName(attribute.signature.name, attribute.signature.visibility)))
      WritingPattern.Rewritten(if changed.isEmpty then expression else BeExpression.rewritten(expression) { case owner: BeDefineClass => moved(owner, hierarchy) },
        changed.map(attribute => Messages("PythonAttributeValueInConstructor", Messages.code(attribute))))
    }

    /** Whether `value` is the same for every object: literals and operators on them. */
    private def unchanging(value: BeExpression): Boolean = value.subtree.forall {
      case BeUseValue(_: BeDataValueLiteral | BeDataValueUnit(), _) => true
      case call: BeFunctionCall => call.isOperator
      case _ => false
    }

    private def perObject(owner: BeDefineClass): List[BeDefineAttribute] = owner.attributes.filter(_.initValue.exists(!unchanging(_)))

    private def moved(owner: BeDefineClass, hierarchy: ClassHierarchy): BeDefineClass = {
      val values = perObject(owner)
      if values.isEmpty then owner else {
        val assignments = values.flatMap(attribute =>
          attribute.initValue.map(BeAssignMember(BeCurrentInstance(owner.reference), attribute.signature, _)))
        val constructor = keptApart(hierarchy.constructor(owner), values.flatMap(_.initValue))
        // The superclass's part of the object comes first, as in Java.
        val (first, rest) = constructor.body.body.splitAt(constructor.body.body.indexWhere {
          case call: BeFunctionCall => call.signature.isConstructor
          case _ => false
        } + 1)
        owner.copy(attributes = owner.attributes.map(attribute => if values.contains(attribute) then attribute.copy(initValue = None) else attribute),
          constructor = Some(constructor.copy(body = BeSequence.optionalBody((first ++ assignments ++ rest).toList))))
      }
    }

    /** `constructor` with each parameter renamed that is called like a variable or function `values` use, which means
      * another one: `size` is `size_2`.
      */
    private def keptApart(constructor: BeFunctionWithBody, values: Seq[BeExpression]): BeFunctionWithBody = {
      def names(expressions: Seq[BeExpression]) = expressions.flatMap(_.subtree).collect {
        case BeUseValue(BeUseValueReference(variable), _) => variable.name
        case variable: BeDefineVariable => variable.name
        case call: BeFunctionCall if call.signature.owner.isEmpty => call.signature.name
      }.map(_.universalInterpretation()).toSet

      val inputs = constructor.signature.inputs
      val used = names(values)
      val taken = used ++ names(Seq(constructor.body)) ++ inputs.map(_.name.universalInterpretation())
      val renamed = inputs.map(_.name).filter(name => used(name.universalInterpretation()))
        .map(name => name -> BeEntityName.fromCodeString(numbered(name.universalInterpretation(), taken))).toMap

      def rename(variable: BeDefineVariable) = renamed.get(variable.name).fold(variable)(name => variable.copy(name = name))

      def rewrite(node: BeExpression): BeExpression = BeExpression.withChildren(node)(rewrite) match {
        case BeUseValue(BeUseValueReference(variable), context) => BeUseValue(BeUseValueReference(rename(variable)), context.map(rename))
        case assignment: BeAssignVariable => assignment.copy(target = rename(assignment.target))
        case loop: BeFor => loop.copy(variable = rename(loop.variable))
        case loop: BeForEach => loop.copy(variable = rename(loop.variable))
        case attempt: BeTry => attempt.copy(handlers = attempt.handlers.map(handler => handler.copy(variable = handler.variable.map(rename))))
        case other => other
      }

      if renamed.isEmpty then constructor else constructor.copy(signature = constructor.signature.copy(inputs = inputs.map(rename)),
        body = BeSequence.optionalBody(constructor.body.body.map(rewrite).toList))
    }
  }

  /** A Python program starts in `def main()`, which the module calls at its end ([[BeToPython.entryPoint]]): the
    * writer moves the statements of startup there, keeping the definitions in the module, and declares the module
    * variables they assign above it with their types. It reports that as it writes ([[messageFor]]).
    */
  object StatementsInMain extends WritingPattern {
    override val id = "python-statements-in-main"
    override val relevant = true

    /** What writing `expression` moves into `def main()`, named in `humanLanguage`; none when it moves nothing. */
    def messageFor(expression: BeExpression, humanLanguage: HumanLanguage): Option[MessageText] = {
      val (moved, declared) = BeToPython.movedIntoMain(expression)
      val names = PythonNames(humanLanguage)
      Option.when(moved.nonEmpty)(
        if declared.isEmpty then Messages("PythonStatementsInMain", Messages.number(moved.size))
        else Messages("PythonStatementsInMainDeclared", Messages.number(moved.size), Messages.code(declared.map(names.typed(_)).mkString(", "))))
    }
  }

  /** Python's rewrites in the order the writer applies them. */
  val rewrites: Vector[WritingRewrite] = Vector(OverloadsRenamed, PackageMembersPublic, ClassVisibilityDropped,
    AttributeValuesInConstructor, ErrorKindsWritten(Python, "python"))

  /** Python's keywords and library names among the program's names ([[NamesKeptApart]]): a function `print` is
    * `print_`.
    */
  val NamesKeptApart: NamesKeptApart = new NamesKeptApart(Python, "Python") {
    override val id = "python-names-kept-apart"
  }

  /** Python's patterns: its rewrites, then what the writer reports as it writes. */
  val all: Vector[WritingPattern] = rewrites ++ Vector(StatementsInMain, NamesKeptApart)

  /** `name_2`, or its first numbering that is not `taken`. */
  private def numbered(name: String, taken: Set[String]): String = Iterator.from(2).map(index => s"${name}_$index").dropWhile(taken).next()

  /** `expression` with each member's visibility as `member` gives it and each class's as `owner` gives it, where members
    * and classes are defined, called, read and assigned; `expression` itself when nothing changes.
    */
  private def withVisibilities(expression: BeExpression)(member: BeVisibility => BeVisibility, owner: BeVisibility => BeVisibility): BeExpression = {
    def function(signature: BeFunctionSignature) = if signature.owner.isEmpty then signature else signature.copy(visibility = member(signature.visibility))

    def attribute(signature: BeAttributeSignature) = signature.copy(visibility = member(signature.visibility))

    def rewritten(node: BeExpression): BeExpression = BeExpression.withChildren(node)(rewritten) match {
      case definition: BeDefineClass => definition.copy(visibility = owner(definition.visibility))
      case definition: BeNamedFunction => definition.withSignature(function(definition.signature))
      case definition: BeDefineAttribute => definition.copy(signature = attribute(definition.signature))
      case call: BeFunctionCall => call.copy(signature = function(call.signature))
      case access: BeMemberAccess => access.copy(attribute = attribute(access.attribute))
      case assignment: BeAssignMember => assignment.copy(attribute = attribute(assignment.attribute))
      case other => other
    }

    val changed = rewritten(expression)
    if changed == expression then expression else changed
  }

  private def classes(expression: BeExpression): Vector[BeDefineClass] =
    expression.subtree.collect { case owner: BeDefineClass => owner }.toVector.distinctBy(_.name.universalInterpretation())

  private def className(owner: BeDefineClass, humanLanguage: HumanLanguage): String = PythonNames(humanLanguage).className(owner.name)

  private def owner(definition: BeFunctionSignature, humanLanguage: HumanLanguage): Option[String] =
    definition.owner.map(owner => PythonNames(humanLanguage).className(owner.name))
}

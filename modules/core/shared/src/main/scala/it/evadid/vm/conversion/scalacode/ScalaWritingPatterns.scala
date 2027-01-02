package it.evadid.vm.conversion.scalacode

import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, Scala}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.BeSequence
import it.evadid.vm.code.defining.{BeDefineAttribute, BeDefineClass, BeDefineFunction, BeDefineVariable}
import it.evadid.vm.code.usage.{BeAssignMember, BeAssignVariable, BeCurrentInstance, BeFunctionCall, BeMemberAccess, BeUseValue}
import it.evadid.vm.conversion.{ClassHierarchy, Reassignments}
import it.evadid.vm.conversion.layer.Messages
import it.evadid.vm.diagnostics.Diagnostic
import it.evadid.vm.conversion.writing.{ErrorKindsWritten, NamesKeptApart, PositionsFromEnd, TypedLanguagePatterns, VariableRenaming, VisibilityPatterns,
  WritingPattern, WritingRewrite}
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.modules.ListFunctionality
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.types.{BeDataType, BeDataValue, BeDataValueLiteral, BeDataValueUnit, BeUseValueReference}

/** What Scala cannot hold as the shared tree has it: changes before [[BeToScala]] writes and those it makes as it writes,
  * as Java's ([[it.evadid.vm.conversion.javacode.JavaWritingPatterns]]).
  */
private[conversion] object ScalaWritingPatterns {
  /** `name2`, `name3`, …: the first that `taken` does not hold. */
  def fresh(name: String, taken: String => Boolean): String = Iterator.from(2).map(index => s"$name$index").filterNot(taken).next()

  private def namesIn(nodes: Seq[BeExpression], names: ScalaNames): Set[String] = nodes.flatMap(_.subtree).collect {
    case BeUseValue(BeUseValueReference(variable), _) => names.variable(variable)
    case BeAssignVariable(variable, _) => names.variable(variable)
    case variable: BeDefineVariable => names.variable(variable)
  }.toSet

  /** A constructor's parameter is a member of Scala's class. One named like an attribute it does not just take over
    * ([[ScalaConstructor]]), or like a method, gets a name of its own: `alter` is `alter2`.
    */
  object ConstructorParametersRenamed extends WritingRewrite {
    override val id = "scala-constructor-parameter-renamed"
    override val relevant = true

    override def rewrite(expression: BeExpression, humanLanguage: HumanLanguage): WritingPattern.Rewritten = {
      val names = ScalaNames(humanLanguage)
      val hierarchy = ClassHierarchy.of(expression)
      val renamed = expression.subtree.collect { case owner: BeDefineClass => owner -> renamedIn(owner, hierarchy, names) }.toMap.filter(_._2.nonEmpty)
      WritingPattern.Rewritten(if renamed.isEmpty then expression else BeExpression.rewritten(expression) {
        case owner: BeDefineClass if renamed.contains(owner) => owner.copy(constructor = owner.constructor.map { constructor =>
          constructor.copy(signature = constructor.signature.copy(inputs = constructor.signature.inputs.map(VariableRenaming.named(_, renamed(owner)))),
            body = BeSequence.optionalBody(constructor.body.body.map(VariableRenaming(_, renamed(owner))).toList))
        })
      }, renamed.toVector.flatMap((owner, changes) => changes.map((before, after) =>
        Messages("ScalaConstructorParameterRenamed", Messages.code(names.entity(before)), Messages.code(names.className(owner.name)), Messages.code(names.entity(after))))))
    }

    private def renamedIn(owner: BeDefineClass, hierarchy: ClassHierarchy, names: ScalaNames): Map[BeEntityName, BeEntityName] = owner.constructor.fold(Map.empty) { constructor =>
      val taken = ScalaConstructor.of(owner, constructor, names).taken
      val own = (owner.attributes.map(_.signature.name) ++ owner.methods.map(_.signature.name)).map(names.entity).toSet
      // An inherited attribute the class's own code uses would be its parameter there.
      val read = owner.functions.flatMap(_.body.subtree).collect {
        case BeMemberAccess(BeCurrentInstance(_), attribute) => names.entity(attribute.name)
        case BeAssignMember(BeCurrentInstance(_), attribute, _) => names.entity(attribute.name)
      }.toSet
      val members = own ++ read ++ hierarchy.methods(owner).map(method => names.entity(method.name))
      val used = members ++ namesIn(constructor.signature.inputs :+ constructor.body, names)
      constructor.signature.inputs.filter(input => !taken.contains(input) && members(names.variable(input)))
        .map(input => input.name -> BeEntityName.fromCodeString(fresh(names.variable(input), used))).toMap
    }
  }

  /** A parameter of Scala cannot be assigned. One the function assigns is copied into a variable first: `var n2 = n`. */
  object AssignedParametersCopied extends WritingRewrite {
    override val id = "scala-assigned-parameter-copied"
    override val relevant = true

    override def rewrite(expression: BeExpression, humanLanguage: HumanLanguage): WritingPattern.Rewritten = {
      val names = ScalaNames(humanLanguage)

      def assigned(function: BeDefineFunction) =
        function.signature.inputs.filter(input => Reassignments.assign(function.body.body, names.variable(input), names.variable))

      def copied(function: BeDefineFunction): BeDefineFunction = {
        val used = namesIn(function.signature.inputs :+ function.body, names)
        val copies = assigned(function).map(input => input -> input.copy(name = BeEntityName.fromCodeString(fresh(names.variable(input), used)), initValue = None))
        val (first, rest) = function.body.body.partition {
          case call: BeFunctionCall => call.callsSuperConstructor
          case _ => false
        }
        function.copy(body = BeSequence.optionalBody((first ++ copies.map((input, copy) => BeAssignVariable(copy, BeUseValue(BeUseValueReference(input), Some(input)))) ++
          rest.map(VariableRenaming(_, copies.map((input, copy) => input.name -> copy.name).toMap))).toList))
      }

      val changed = expression.subtree.collect { case function: BeDefineFunction => assigned(function).map(function -> _) }.flatten.toVector

      def rewritten(node: BeExpression): BeExpression = BeExpression.withChildren(node)(rewritten) match {
        case function: BeDefineFunction if assigned(function).nonEmpty => copied(function)
        case other => other
      }

      WritingPattern.Rewritten(if changed.isEmpty then expression else rewritten(expression), changed.map((function, input) =>
        Messages("ScalaAssignedParameterCopied", Messages.code(names.variable(input)), Messages.code(s"${names.entity(function.signature.name)}()"))))
    }
  }

  /** The value Scala starts an attribute or variable of `dataType` with that the program declares without one. */
  def startingValue(dataType: BeDataType): BeExpression = dataType match {
    case BeDataType.Numeric => BeUseValue(BeDataValueLiteral("0.0"), None)
    case _ => BeUseValue(ListFunctionality.defaultItem(dataType).fold[BeDataValue](BeDataValueUnit())(BeDataValueLiteral(_)), None)
  }

  /** An attribute the constructor gives the same value for every object has it where the class declares it, where reading
    * takes it from; a constructor left without parameters and statements is no more.
    */
  object ConstructorValueDeclared extends WritingRewrite {
    override val id = "scala-constructor-value-declared"
    override val relevant = true

    override def rewrite(expression: BeExpression, humanLanguage: HumanLanguage): WritingPattern.Rewritten = {
      val names = ScalaNames(humanLanguage)
      val declared = expression.subtree.collect { case owner: BeDefineClass => owner -> owner.constructor.toSeq.flatMap(givenValues(owner, _, names)) }.toMap.filter(_._2.nonEmpty)
      WritingPattern.Rewritten(if declared.isEmpty then expression else BeExpression.rewritten(expression) {
        case owner: BeDefineClass if declared.contains(owner) =>
          val assignments = declared(owner)
          owner.copy(attributes = owner.attributes.map(attribute =>
              assignments.find(_.attribute.reference == attribute.signature.reference).fold(attribute)(assignment => attribute.copy(initValue = Some(assignment.value)))),
            constructor = owner.constructor.map(constructor => constructor.copy(body = BeSequence.optionalBody(constructor.body.body.filterNot(assignments.contains).toList)))
              .filterNot(constructor => constructor.signature.inputs.isEmpty && constructor.body.body.forall {
                case call: BeFunctionCall => call.callsSuperConstructor && call.arguments.isEmpty
                case empty: BeSequence => empty.body.isEmpty
                case _ => false
              }))
      }, declared.toVector.flatMap((owner, assignments) => assignments.map(assignment =>
        Messages("ScalaConstructorValueDeclared", Messages.code(s"${names.className(owner.name)}.${names.entity(assignment.attribute.name)}")))))
    }

    /** The assignments of `constructor` that give `owner`'s attributes such a value: nothing before them uses the attribute
      * or, for a value that calls something, runs.
      */
    private def givenValues(owner: BeDefineClass, constructor: BeDefineFunction, names: ScalaNames): Seq[BeAssignMember] = {
      val statements = ScalaConstructor.of(owner, constructor, names).rest
      statements.zipWithIndex.collect {
        case (assignment@BeAssignMember(BeCurrentInstance(_), attribute, value), index) if isConstant(value) &&
          owner.attributes.exists(own => own.signature.reference == attribute.reference && own.initValue.isEmpty) &&
          !statements.take(index).exists(ScalaConstructor.uses(_, attribute)) &&
          (statements.take(index).forall(constantAssignment) || !value.subtree.exists {
            case call: BeFunctionCall => call.signature.intrinsic.isEmpty
            case _ => false
          }) => assignment
      }
    }

    private def constantAssignment(statement: BeExpression): Boolean = statement match {
      case BeAssignMember(BeCurrentInstance(_), _, value) => isConstant(value)
      case _ => false
    }

    /** Whether `value` is the same for every object. */
    private def isConstant(value: BeExpression): Boolean = !value.subtree.exists {
      case BeUseValue(_: BeUseValueReference, _) | _: BeMemberAccess | _: BeCurrentInstance => true
      case _ => false
    }
  }

  /** Scala has no attribute and no local variable without a value: one declared without a value starts with its type's. The
    * program's own variables are `uninitialized` ([[BeToScala]]).
    */
  object StartingValueWritten extends WritingRewrite {
    override val id = "scala-starting-value-written"
    override val relevant = true

    override def rewrite(expression: BeExpression, humanLanguage: HumanLanguage): WritingPattern.Rewritten = {
      val names = ScalaNames(humanLanguage)

      def isGiven(owner: BeDefineClass, attribute: BeDefineAttribute) = attribute.initValue.nonEmpty || owner.constructor.exists(_.body.body.exists {
        case BeAssignMember(BeCurrentInstance(_), set, _) => set.reference == attribute.signature.reference
        case _ => false
      })

      def started(node: BeExpression): BeExpression = BeExpression.rewritten(node) {
        case owner: BeDefineClass => owner.copy(staticAttributes = owner.staticAttributes.map(withValue), attributes = owner.attributes.map(attribute =>
          if isGiven(owner, attribute) then attribute else withValue(attribute)))
        case sequence: BeSequence if sequence.body.exists(isOpen) => sequence.copy(body = sequence.body.map {
          case variable: BeDefineVariable if isOpen(variable) => variable.copy(initValue = Some(startingValue(variable.variableType)))
          case other => other
        })
      }

      def message(name: String, dataType: BeDataType) =
        Messages("ScalaStartingValueWritten", Messages.code(name), Messages.code(BeToScala.fragment(startingValue(dataType), humanLanguage)))

      // The program's own variables are the statements of its start.
      val parts = expression match {
        case BeStartProgram(Some(start)) => start.body
        case other => Seq(other)
      }
      val changes = parts.flatMap(_.subtree).collect {
        case owner: BeDefineClass => owner.attributes.filterNot(isGiven(owner, _)).concat(owner.staticAttributes.filter(_.initValue.isEmpty)).map(attribute =>
          message(s"${names.className(owner.name)}.${names.entity(attribute.signature.name)}", attribute.signature.attributeType))
        case sequence: BeSequence => sequence.body.collect { case variable: BeDefineVariable if isOpen(variable) => message(names.variable(variable), variable.variableType) }
      }.flatten.toVector
      WritingPattern.Rewritten(if changes.isEmpty then expression else expression match {
        case BeStartProgram(Some(start)) => BeStartProgram(Some(start.copy(body = start.body.map(started))))
        case other => started(other)
      }, changes)
    }

    private def isOpen(statement: BeExpression): Boolean = statement match {
      case variable: BeDefineVariable => variable.initValue.isEmpty
      case _ => false
    }

    private def withValue(attribute: BeDefineAttribute): BeDefineAttribute =
      attribute.copy(initValue = attribute.initValue.orElse(Some(startingValue(attribute.signature.attributeType))))
  }

  /** Scala counts whole numbers: a loop over decimals is written as the while loop it is. */
  object DecimalCounterAsWhile extends WritingPattern {
    override val id = "scala-decimal-counter-as-while"
    override val relevant = true

    def written(counter: String): Diagnostic = applied(Messages("ScalaDecimalCounterAsWhile", Messages.code(counter)))
  }

  private def visibilityNames(humanLanguage: HumanLanguage): VisibilityPatterns.Names = {
    val names = ScalaNames(humanLanguage)
    VisibilityPatterns.Names(names.className, names.entity)
  }

  /** `println(a + " " + b)`; `println(a, b)` shows a pair. */
  val PrintedValuesJoined: TypedLanguagePatterns.PrintedValuesJoined = TypedLanguagePatterns.PrintedValuesJoined(Scala, "scala")

  /** `for (i2 <- 0 until 10) { i = i2 …`. */
  val LoopVariablesKept: TypedLanguagePatterns.LoopVariablesKept = TypedLanguagePatterns.LoopVariablesKept(Scala, "scala")

  val UntypedAsAny: TypedLanguagePatterns.UntypedWritten = TypedLanguagePatterns.UntypedWritten(Scala, "scala-untyped-as-any", "Any")

  val InheritedConstructorWritten: TypedLanguagePatterns.InheritedConstructorWritten = TypedLanguagePatterns.InheritedConstructorWritten(Scala, "scala")

  /** Scala's keywords and library names among the program's names: a variable `val` is `val_`. */
  val NamesKeptApart: NamesKeptApart = new NamesKeptApart(Scala, "Scala") {
    override val id = "scala-names-kept-apart"
  }

  /** Scala's patterns: its rewrites in the order applied, then what the writer reports as it writes. */
  val all: Vector[WritingPattern] = Vector(VisibilityPatterns.PackageMembersPublic(Scala, "scala", visibilityNames),
    VisibilityPatterns.ProtectedMembersPublic(Scala, "scala", visibilityNames), VisibilityPatterns.ClassVisibilityDropped(Scala, "scala", visibilityNames), AssignedParametersCopied, ConstructorParametersRenamed,
    ConstructorValueDeclared, StartingValueWritten,
    PositionsFromEnd(Scala, "scala", Messages("PositionFromEndStops", _)), ErrorKindsWritten(Scala, "scala"), PrintedValuesJoined, LoopVariablesKept,
    UntypedAsAny, InheritedConstructorWritten, DecimalCounterAsWhile, NamesKeptApart)
}

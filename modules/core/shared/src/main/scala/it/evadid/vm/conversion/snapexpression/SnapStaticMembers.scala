package it.evadid.vm.conversion.snapexpression

import it.evadid.vm.code.defining.BeVisibility
import it.evadid.core.datastructures.language.AppLanguage.English
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.BeSequence
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeDefineVariable}
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.code.usage.{BeAssignMember, BeAssignVariable, BeCallTarget, BeClassReference, BeFunctionCall, BeMemberAccess, BeUseValue}
import it.evadid.vm.conversion.printing.{EntryFunction, StaticClassModule}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.types.BeUseValueReference

/** Snap has no classes, but keeps a class of static members only (Java's `Main` read as a class): each static field
  * is a project variable and each static method a custom block, named `Owner.member` (`Main.count`, `Main.main`).
  * The writer flattens such classes into these program variables and functions ([[flattened]]); the reader restores
  * the classes from the names ([[restored]]). A class with instance members has no Snap form.
  */
object SnapStaticMembers {
  private def spelled(name: BeEntityName): String = name.spelling(English)
  private def qualified(owner: BeEntityName, member: BeEntityName): BeEntityName =
    BeEntityName.fromCodeString(s"${spelled(owner)}.${spelled(member)}")
  private def key(owner: BeEntityName, member: BeEntityName): (String, String) =
    owner.universalInterpretation() -> member.universalInterpretation()

  private def positional(called: BeDefineFunction, target: BeDefineFunction, arguments: Map[BeDefineVariable, BeExpression],
      rewrite: BeExpression => BeExpression): Map[BeDefineVariable, BeExpression] =
    StaticClassModule.positional(called, target, arguments, rewrite)

  /** `expression` with each top-level class of static members only as program variables and functions `Owner.member`. */
  def flattened(expression: BeExpression): BeExpression = expression match {
    case program: BeStartProgram => StaticClassModule.flattened(program, StaticClassModule.isStaticOnly, qualified)
    case other => other
  }

  /** The owner and member of a name `Owner.member`. */
  private def split(name: BeEntityName): Option[(String, String)] = {
    val text = spelled(name)
    val at = text.lastIndexOf('.')
    Option.when(at > 0 && at < text.length - 1)(text.take(at) -> text.drop(at + 1))
  }
  /** A class name as classes are spelled: Snap's names may have lost its capital. */
  private def className(owner: String): BeEntityName = BeEntityName.fromCodeString(owner.capitalize)

  /** `expression` with its program variables and functions named `Owner.member` as the static members of classes, each
    * with its visibility by `Owner.member` in `visibilities` (public otherwise), which Snap cannot show.
    */
  def restored(expression: BeExpression, visibilities: Map[String, BeVisibility] = Map.empty): BeExpression = expression match {
    case program @ BeStartProgram(Some(sequence)) =>
      val definitions = sequence.body.collect { case definition: BeDefineFunction if split(definition.functionTypeInfo.displayName).nonEmpty => definition }
      val variables = program.subtree.collect {
        case BeAssignVariable(target, _) if split(target.name).nonEmpty => target
        case variable: BeDefineVariable if split(variable.name).nonEmpty => variable
      }.distinctBy(_.name.universalInterpretation())
      val owners = (definitions.map(definition => split(definition.functionTypeInfo.displayName).get._1) ++
        variables.map(variable => split(variable.name).get._1)).distinctBy(_.toLowerCase)
      if owners.isEmpty then program else {
        def ownerOf(name: BeEntityName) = split(name).flatMap((owner, member) =>
          owners.find(_.equalsIgnoreCase(owner)).map(found => className(found) -> BeEntityName.fromCodeString(member)))
        val stubs = owners.map(owner => owner.toLowerCase -> BeDefineClass(className(owner), Nil, Nil, visibility =
          visibilities.getOrElse(it.evadid.vm.editing.BeProgramStructure.classKey(className(owner)), BeVisibility.Package))).toMap
        def visibility(owner: BeEntityName, name: BeEntityName) =
          visibilities.getOrElse(it.evadid.vm.editing.BeProgramStructure.memberKey(owner, name), BeVisibility.Public)
        def member(variable: BeDefineVariable) = {
          val (owner, name) = ownerOf(variable.name).get
          variable.copy(name = name, initValue = None, visibility = visibility(owner, name))
        }
        def staticMethod(definition: BeDefineFunction) = {
          val (owner, name) = ownerOf(definition.functionTypeInfo.displayName).get
          definition.copy(functionTypeInfo = definition.functionTypeInfo.copy(isMethodInClass = Some(stubs(owner.universalInterpretation())),
            isNamed = Some(name), funcType = BeDefineFunction.StaticMethod), visibility = visibility(owner, name))
        }
        def rewrite(node: BeExpression): BeExpression = BeExpression.rewritten(node) {
          case BeUseValue(BeUseValueReference(variable), _) if ownerOf(variable.name).nonEmpty =>
            BeMemberAccess(BeClassReference(ownerOf(variable.name).get._1), member(variable))
          case BeAssignVariable(target, value) if ownerOf(target.name).nonEmpty =>
            BeAssignMember(BeClassReference(ownerOf(target.name).get._1), member(target), rewrite(value))
          case BeFunctionCall(BeCallTarget.Function(definition), arguments) if ownerOf(definition.functionTypeInfo.displayName).nonEmpty =>
            val target = staticMethod(definitions.find(_.functionTypeInfo.displayName.universalInterpretation() ==
              definition.functionTypeInfo.displayName.universalInterpretation()).getOrElse(definition))
            BeFunctionCall(BeCallTarget.StaticMethod(target), positional(definition, target, arguments, rewrite))
        }
        // A static field's first value at the top of startup is its initializer.
        val initializers = sequence.body.collect {
          case BeDefineVariable(name, _, Some(value), _) if ownerOf(name).nonEmpty => name.universalInterpretation() -> value
          case BeAssignVariable(target, value) if ownerOf(target.name).nonEmpty => target.name.universalInterpretation() -> value
        }.groupMapReduce(_._1)(_._2)((first, _) => first)
        val initializing = sequence.body.filter {
          case BeDefineVariable(name, _, _, _) => ownerOf(name).nonEmpty
          case BeAssignVariable(target, _) => ownerOf(target.name).nonEmpty && initializers.contains(target.name.universalInterpretation())
          case _ => false
        }.distinctBy {
          case BeDefineVariable(name, _, _, _) => name.universalInterpretation()
          case BeAssignVariable(target, _) => target.name.universalInterpretation()
          case other => other.toString
        }
        val classes = owners.map { owner =>
          val stub = stubs(owner.toLowerCase)
          val attributes = variables.filter(variable => split(variable.name).exists(_._1.equalsIgnoreCase(owner))).map(variable =>
            member(variable).copy(initValue = initializers.get(variable.name.universalInterpretation()).map(rewrite)))
          val methods = definitions.filter(definition => split(definition.functionTypeInfo.displayName).exists(_._1.equalsIgnoreCase(owner)))
            .map(definition => staticMethod(definition).copy(body = rewrite(definition.body).asInstanceOf[BeSequence]))
          stub.copy(methods = methods.toList, staticAttributes = attributes.toList)
        }
        val rest = sequence.body.filterNot(statement => definitions.contains(statement) || initializing.exists(_ eq statement)).map(rewrite)
        val restoredProgram = BeStartProgram(Some(sequence.copy(body = classes ++ rest)))
        withoutEntryWrapper(restoredProgram)
      }
    case other => other
  }

  /** Snap's reader builds an entry function `main` from the green flag; one that only calls a class's static `main`
    * is that call itself, as in Java's and Python's `Main.main()`. Assignments before the call to static fields without a
    * value are their initializers: Snap's green flag runs the values that are no literals. The entry function is found
    * by name: rewriting its body changed it from the definition its call holds.
    */
  private def withoutEntryWrapper(program: BeStartProgram): BeStartProgram = program.startSequence match {
    case Some(sequence) =>
      def isEntry(definition: BeDefineFunction) = definition.inputs.isEmpty && EntryFunction.isMainName(definition.functionTypeInfo.displayName)
      val entry = sequence.body.collectFirst { case definition: BeDefineFunction if isEntry(definition) => definition }
      val calledLast = sequence.body.lastOption.exists {
        case call: BeFunctionCall => call.target.isInstanceOf[BeCallTarget.Function] && isEntry(call.funcDef)
        case _ => false
      }
      entry.filter(_ => calledLast).map(_.body.body) match {
        case Some(body :+ (call @ BeFunctionCall(BeCallTarget.StaticMethod(target), arguments)))
            if arguments.isEmpty && EntryFunction.isMainName(target.functionTypeInfo.displayName) =>
          val owner = target.functionTypeInfo.isMethodInClass.map(_.name.universalInterpretation())
          val ownerClass = sequence.body.collectFirst { case definition: BeDefineClass if owner.contains(definition.name.universalInterpretation()) => definition }
          def uninitialized(member: BeDefineVariable) = ownerClass.exists(_.staticAttributes.exists(attribute =>
            attribute.name.universalInterpretation() == member.name.universalInterpretation() && attribute.initValue.isEmpty))
          val initializers = body.collect {
            case BeAssignMember(BeClassReference(name), member, value) if owner.contains(name.universalInterpretation()) && uninitialized(member) =>
              member.name.universalInterpretation() -> value
          }
          val onlyInitializers = initializers.size == body.size && initializers.map(_._1).distinct.size == initializers.size
          if !onlyInitializers then program
          else {
            val values = initializers.toMap
            val restored = sequence.body.dropRight(1).filterNot(entry.contains).map {
              case definition: BeDefineClass if ownerClass.contains(definition) => definition.copy(staticAttributes = definition.staticAttributes.map(
                attribute => values.get(attribute.name.universalInterpretation()).fold(attribute)(value => attribute.copy(initValue = Some(value)))))
              case other => other
            }
            BeStartProgram(Some(sequence.copy(body = restored :+ call)))
          }
        case _ => program
      }
    case None => program
  }
}

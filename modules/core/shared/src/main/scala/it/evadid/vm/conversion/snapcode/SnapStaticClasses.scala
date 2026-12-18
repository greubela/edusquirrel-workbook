package it.evadid.vm.conversion.snapcode

import it.evadid.vm.conversion.binding.TypeEvidence
import it.evadid.vm.conversion.printing.EntryFunction
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.conversion.neutral.{NeutralExpression, NeutralFunctionKind, NeutralProgram, NeutralStatement, NeutralTree}
import it.evadid.vm.conversion.neutral.NeutralExpression as E
import it.evadid.vm.conversion.neutral.NeutralStatement as S
import it.evadid.vm.types.BeDataType

/** Snap has no classes, but keeps a class of static members only (Java's `Main` read as a class): each static field is
  * a project variable and each static method a custom block, named `Owner.member` (`Main.count`, `Main.main`), as the
  * writer flattens them ([[it.evadid.vm.conversion.snapexpression.SnapStaticMembers]]). This step restores the classes
  * from those names: the members' first values at the top of startup are their initializers, and an entry function that
  * only initializes the class's fields and calls its static `main` is that call itself, as Java's and Python's
  * `Main.main()`.
  */
private[vm] object SnapStaticClasses {
  /** The owner and member of a name `Owner.member`. */
  private def split(name: String): Option[(String, String)] = {
    val at = name.lastIndexOf('.')
    Option.when(at > 0 && at < name.length - 1)(name.take(at) -> name.drop(at + 1))
  }

  /** `program` with its variables and functions named `Owner.member` as the static members of classes; `typeOf` gives a
    * variable's declared type by its Snap name (without one, a field has the type of its first value).
    */
  def apply(program: NeutralProgram, typeOf: String => Option[BeDataType]): NeutralProgram = {
    val definitions = program.statements.collect { case definition: S.FunctionDef if split(definition.name).nonEmpty => definition }
    val variables = program.subtree.collect {
      case S.Assign(name, _, _, _) if split(name).nonEmpty => name
      case S.Declare(name, _, _, _) if split(name).nonEmpty => name
      case E.Name(name) if split(name).nonEmpty => name
    }.toSeq.distinctBy(SnapValueTypes.key)
    val owners = (definitions.map(definition => split(definition.name).get._1) ++ variables.map(variable => split(variable).get._1)).distinctBy(_.toLowerCase)
    if owners.isEmpty then program else {
      // A class name as classes are spelled: Snap's names may have lost its capital.
      def ownerOf(name: String): Option[(String, String)] = split(name).flatMap((owner, member) =>
        owners.find(_.equalsIgnoreCase(owner)).map(found => found.capitalize -> member))

      val member: PartialFunction[NeutralExpression, NeutralExpression] = {
        case E.Name(name) if ownerOf(name).nonEmpty => E.Member(E.Name(ownerOf(name).get._1), ownerOf(name).get._2)
        case E.Call(Seq(name), arguments) if ownerOf(name).nonEmpty => E.Call(Seq(ownerOf(name).get._1, ownerOf(name).get._2), arguments)
      }

      def expression(value: NeutralExpression): NeutralExpression = NeutralTree.rewriteExpressions(NeutralProgram(Seq(S.Evaluate(value))))(member).statements match {
        case Seq(S.Evaluate(rewritten, _)) => rewritten
        case _ => value
      }

      def statements(values: Seq[NeutralStatement]): Seq[NeutralStatement] = values.flatMap(statement)

      def statement(value: NeutralStatement): Seq[NeutralStatement] = value match {
        case S.Assign(name, _, assigned, _) if ownerOf(name).nonEmpty =>
          Seq(S.AssignMember(E.Name(ownerOf(name).get._1), ownerOf(name).get._2, expression(assigned)))
        case S.Global(names) =>
          val kept = names.filter(ownerOf(_).isEmpty)
          if kept.isEmpty then Nil else Seq(S.Global(kept))
        case other => NeutralTree.rewriteExpressions(NeutralProgram(Seq(NeutralTree.withBodies(other)(statements))))(member).statements
      }

      // A static field's first value at the top of startup is its initializer.
      val initializers = program.statements.collect {
        case S.Declare(name, _, Some(value), _) if ownerOf(name).nonEmpty => SnapValueTypes.key(name) -> value
        case S.Assign(name, _, value, _) if ownerOf(name).nonEmpty => SnapValueTypes.key(name) -> value
      }.groupMapReduce(_._1)(_._2)((first, _) => first)
      val initializing = program.statements.zipWithIndex.collect {
        case (S.Declare(name, _, _, _), index) if ownerOf(name).nonEmpty => SnapValueTypes.key(name) -> index
        case (S.Assign(name, _, _, _), index) if ownerOf(name).nonEmpty => SnapValueTypes.key(name) -> index
      }.distinctBy(_._1).map(_._2).toSet
      val classes = owners.map { owner =>
        val fields = variables.filter(variable => split(variable).exists(_._1.equalsIgnoreCase(owner))).map(variable =>
          S.Field(split(variable).get._2, typeOf(variable).map(TypeEvidence.neutral),
            initializers.get(SnapValueTypes.key(variable)).map(expression), isStatic = true))
        val methods = definitions.filter(definition => split(definition.name).exists(_._1.equalsIgnoreCase(owner))).map(definition =>
          definition.copy(name = split(definition.name).get._2, kind = NeutralFunctionKind.StaticMethod, body = statements(definition.body)))
        S.ClassDef(owner.capitalize, fields, methods, "")
      }
      val rest = program.statements.zipWithIndex.collect {
        case (statement, index) if !initializing(index) && !definitions.contains(statement) => statement
      }.flatMap(statement)
      withoutEntryWrapper(NeutralProgram(classes ++ rest))
    }
  }

  /** An entry function `main` that only initializes static fields without a value and calls its class's static `main`
    * is that call itself: Snap's green flag runs the values that are no literals.
    */
  private def withoutEntryWrapper(program: NeutralProgram): NeutralProgram = {
    def isEntry(definition: S.FunctionDef) = definition.parameters.isEmpty && EntryFunction.isMainName(BeEntityName.fromUniversalNameInParts(definition.name))

    val entry = program.statements.collectFirst { case definition: S.FunctionDef if isEntry(definition) => definition }
    val calledLast = program.statements.lastOption.exists {
      case S.Evaluate(E.Call(Seq(name), Nil), _) => entry.exists(_.name == name)
      case _ => false
    }
    entry.filter(_ => calledLast).map(_.body.filterNot(_.isInstanceOf[S.Global])) match {
      case Some(body :+ (call@S.Evaluate(E.Call(Seq(owner, method), Nil), _))) if EntryFunction.isMainName(BeEntityName.fromUniversalNameInParts(method)) =>
        val ownerClass = program.statements.collectFirst { case definition: S.ClassDef if definition.name == owner => definition }

        def uninitialized(member: String) = ownerClass.exists(_.fields.exists(field => field.isStatic && field.name == member && field.initial.isEmpty))

        val initializers = body.collect {
          case S.AssignMember(E.Name(`owner`), member, value, _) if uninitialized(member) => member -> value
        }
        if initializers.size != body.size || initializers.map(_._1).distinct.size != initializers.size then program
        else {
          val values = initializers.toMap
          NeutralProgram(program.statements.dropRight(1).filterNot(entry.contains).map {
            case definition: S.ClassDef if ownerClass.contains(definition) => definition.copy(fields = definition.fields.map(field =>
              values.get(field.name).fold(field)(value => field.copy(initial = Some(value)))))
            case other => other
          } :+ call)
        }
      case _ => program
    }
  }
}

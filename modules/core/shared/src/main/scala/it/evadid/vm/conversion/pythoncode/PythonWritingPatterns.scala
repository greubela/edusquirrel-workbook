package it.evadid.vm.conversion.pythoncode

import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, Python}
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.BeSequence
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeDefineVariable, BeVisibility}
import it.evadid.vm.code.usage.{BeAssignMember, BeAssignVariable, BeCallTarget, BeFunctionCall, BeMemberAccess, BeUseValue}
import it.evadid.vm.types.BeUseValueReference
import it.evadid.vm.conversion.layer.PipelineMessage
import it.evadid.vm.conversion.writing.{NamesKeptApart, WritingPattern, WritingRewrite}
import it.evadid.vm.naming.BeEntityName

/** What Python cannot hold as the shared tree has it, changed and reported before [[PythonWriter]] writes. Each change
  * stays when the written text is read back.
  */
private[conversion] object PythonWritingPatterns {
  /** Python defines one function per name in a module or class, while the shared tree tells overloads apart by their
    * number of parameters. Of the functions (or one class's methods) of one name, the one with the fewest parameters
    * keeps it, each other one is `name_<count>` (a name the program does not use otherwise), its calls too.
    */
  object OverloadsRenamed extends WritingRewrite {
    override val id = "python-overloads-renamed"
    override val relevant = true
    override val patternDescription: LanguageMap[HumanLanguage] = PipelineMessage(
      "Python defines one function per name: overloads are written as separately named functions (draw_1) and stay so.",
      "Python definiert eine Funktion je Namen: Überladungen werden als eigene Funktionen (draw_1) geschrieben und bleiben es.", "Python définit une fonction par nom : les surcharges sont écrites comme des fonctions de noms distincts (draw_1) et le restent.")

    override def rewrite(expression: BeExpression, humanLanguage: HumanLanguage): WritingPattern.Rewritten = {
      val overloads = renamed(expression, humanLanguage)
      WritingPattern.Rewritten(named(expression, overloads), overloads.map { overload =>
        val parameters = overload.definition.inputs.map(input => PythonNames(humanLanguage).entityName(input.name)).mkString(", ")
        val signature = s"${owner(overload.definition, humanLanguage).fold("")(_ + ".")}${overload.spelled}($parameters)"
        PipelineMessage(s"Python defines one function per name: the overload $signature is written as ${overload.written} and stays so.",
          s"Python definiert eine Funktion je Namen: die Überladung $signature wird als ${overload.written} geschrieben und bleibt es.", s"Python définit une fonction par nom : la surcharge $signature est écrite sous le nom ${overload.written} et le reste.")
      })
    }

    /** One overload written under another name. */
    private final case class Renamed(definition: BeDefineFunction, spelled: String, written: String)

    private def renamed(expression: BeExpression, humanLanguage: HumanLanguage): Vector[Renamed] = {
      val names = PythonNames(humanLanguage)

      def spelled(definition: BeDefineFunction) = names.entityName(definition.functionTypeInfo.displayName)

      val definitions = expression.subtree.collect {
        case definition: BeDefineFunction if definition.functionTypeInfo.isNamed.nonEmpty &&
          definition.functionTypeInfo.funcType != BeDefineFunction.Constructor => definition
      }
      val used = expression.subtree.flatMap {
        case definition: BeDefineFunction => definition.functionTypeInfo.isNamed.toSeq
        case variable: BeDefineVariable => Seq(variable.name)
        case owner: BeDefineClass => Seq(owner.name)
        case call: BeFunctionCall => call.funcDef.functionTypeInfo.isNamed.toSeq
        case _ => Nil
      }.map(names.entityName).toSet
      val overloads = definitions.groupBy(definition => key(definition)._1 -> spelled(definition)).toVector
        .sortBy(group => definitions.indexOf(group._2.head))
        .flatMap((_, group) => group.sortBy(_.inputs.size).dropWhile(_.inputs.size == group.map(_.inputs.size).min))
      overloads.foldLeft((Vector.empty[Renamed], used)) { case ((done, taken), definition) =>
        val base = s"${spelled(definition)}_${definition.inputs.size}"
        val written = (Iterator.single(base) ++ Iterator.from(2).map(index => s"${base}_$index")).find(!taken(_)).get
        (done :+ Renamed(definition, spelled(definition), written), taken + written)
      }._1
    }

    /** `expression` with the `renamed` overloads under their written names, their calls too. */
    private def named(expression: BeExpression, renamed: Vector[Renamed]): BeExpression = if renamed.isEmpty then expression else {
      val written = renamed.map(overload => key(overload.definition) -> BeEntityName.fromCodeString(overload.written)).toMap

      def rename(definition: BeDefineFunction) = written.get(key(definition)).fold(definition)(name =>
        definition.copy(functionTypeInfo = definition.functionTypeInfo.copy(isNamed = Some(name))))

      def rewrite(node: BeExpression): BeExpression = BeExpression.rewritten(node) {
        case definition: BeDefineFunction if written.contains(key(definition)) =>
          rename(definition).copy(body = rewrite(definition.body).asInstanceOf[BeSequence])
        case BeFunctionCall(target, arguments) if written.contains(key(target.definition)) =>
          val definition = rename(target.definition)
          BeFunctionCall(target match {
            case BeCallTarget.Function(_) => BeCallTarget.Function(definition)
            case BeCallTarget.InstanceMethod(instance, _) => BeCallTarget.InstanceMethod(rewrite(instance), definition)
            case BeCallTarget.StaticMethod(_) => BeCallTarget.StaticMethod(definition)
            case BeCallTarget.Constructor(_) => BeCallTarget.Constructor(definition)
          }, arguments.map((parameter, value) => parameter -> rewrite(value)))
      }

      rewrite(expression)
    }

    /** An overload's identity: its class, its name and its number of parameters. */
    private def key(definition: BeDefineFunction): (Option[String], String, Int) =
      (definition.functionTypeInfo.isMethodInClass.map(_.name.universalInterpretation()),
        definition.universalName, definition.inputs.size)
  }

  /** Python shows a member's visibility by its name (`_x` protected, `__x` private, [[PythonMemberVisibility]]); a
    * package-private member has no prefix, so it becomes public, as reading the written text gives it.
    */
  object PackageMembersPublic extends WritingRewrite {
    override val id = "python-package-members-public"
    override val relevant = true
    override val patternDescription: LanguageMap[HumanLanguage] = PipelineMessage(
      "Python cannot show package-private members: they are written as public members and stay public.",
      "Python kann paketsichtbare Elemente nicht zeigen: Sie werden als öffentliche Elemente geschrieben und bleiben öffentlich.", "Python ne peut pas montrer les membres visibles dans le paquet : ils sont écrits comme membres publics et restent publics.")

    override def rewrite(expression: BeExpression, humanLanguage: HumanLanguage): WritingPattern.Rewritten =
      WritingPattern.Rewritten(withVisibilities(expression)(member = {
        case BeVisibility.Package => BeVisibility.Public
        case other => other
      }, owner = identity), classes(expression).flatMap { owner =>
        val members = (owner.attributes ++ owner.staticAttributes).filter(_.visibility == BeVisibility.Package)
          .map(attribute => s"${className(owner, humanLanguage)}.${PythonNames(humanLanguage).entityName(attribute.name)}") ++
          owner.methods.filter(_.visibility == BeVisibility.Package).map(method => method.functionTypeInfo.funcType match {
            case BeDefineFunction.Constructor => s"${className(owner, humanLanguage)}()"
            case _ => s"${className(owner, humanLanguage)}.${PythonNames(humanLanguage).entityName(method.functionTypeInfo.displayName)}()"
          })
        members.map(member => PipelineMessage(
          s"Python cannot show package-private members: $member is written as a public member and stays public.",
          s"Python kann paketsichtbare Elemente nicht zeigen: $member wird als öffentliches Element geschrieben und bleibt öffentlich.", s"Python ne peut pas montrer les membres visibles dans le paquet : $member est écrit comme membre public et reste public."))
      })
  }

  /** Python shows no class visibility: a class other than package-private (Java's `public class`) becomes
    * package-private, as reading the written text gives it.
    */
  object ClassVisibilityDropped extends WritingRewrite {
    override val id = "python-class-visibility-dropped"
    override val relevant = true
    override val patternDescription: LanguageMap[HumanLanguage] = PipelineMessage(
      "Python cannot show a class's visibility: public classes are written without it and become package-private.",
      "Python kann die Sichtbarkeit einer Klasse nicht zeigen: Öffentliche Klassen werden ohne sie geschrieben und werden paketsichtbar.", "Python ne peut pas montrer la visibilité d’une classe : les classes publiques sont écrites sans elle et deviennent visibles dans le paquet.")

    override def rewrite(expression: BeExpression, humanLanguage: HumanLanguage): WritingPattern.Rewritten =
      WritingPattern.Rewritten(withVisibilities(expression)(member = identity, owner = _ => BeVisibility.Package),
        classes(expression).filter(_.visibility != BeVisibility.Package).map { owner =>
          val modifier = owner.visibility.toString.toLowerCase
          PipelineMessage(
            s"Python cannot show a class's visibility: $modifier class ${className(owner, humanLanguage)} is written without it and becomes package-private.",
            s"Python kann die Sichtbarkeit einer Klasse nicht zeigen: $modifier class ${className(owner, humanLanguage)} wird ohne sie geschrieben und wird paketsichtbar.", s"Python ne peut pas montrer la visibilité d’une classe : $modifier class ${className(owner, humanLanguage)} est écrite sans elle et devient visible dans le paquet.")
        })
  }

  /** A Python program starts in `def main()`, which the module calls at its end ([[BeToPython.entryPoint]]): the
    * writer moves the statements of startup there, keeping the definitions in the module, and declares the module
    * variables they assign above it with their types. It reports that as it writes ([[messageFor]]).
    */
  object StatementsInMain extends WritingPattern {
    override val id = "python-statements-in-main"
    override val relevant = true
    override val patternDescription: LanguageMap[HumanLanguage] = PipelineMessage(
      "A Python program starts in def main(), which the module calls at its end: its statements are written there, its definitions stay in the module.",
      "Ein Python-Programm startet in def main(), das das Modul am Ende aufruft: Seine Anweisungen werden dort geschrieben, seine Definitionen bleiben im Modul.",
      "Un programme Python démarre dans def main(), que le module appelle à la fin : ses instructions y sont écrites, ses définitions restent dans le module.")

    /** What writing `expression` moves into `def main()`, named in `humanLanguage`; none when it moves nothing. */
    def messageFor(expression: BeExpression, humanLanguage: HumanLanguage): Option[LanguageMap[HumanLanguage]] = {
      val (moved, declared) = BeToPython.movedIntoMain(expression)
      val names = PythonNames(humanLanguage)
      val declarations = Option.when(declared.nonEmpty)(declared.map(names.typed).mkString(", "))
      Option.when(moved.nonEmpty)(PipelineMessage(
        s"A Python program starts in def main(), which the module calls at its end: its ${moved.size} statement(s) outside definitions are written there." +
          declarations.fold("")(list => s" The module variables they assign are declared above it: $list."),
        s"Ein Python-Programm startet in def main(), das das Modul am Ende aufruft: Seine ${moved.size} Anweisung(en) außerhalb von Definitionen werden dort geschrieben." +
          declarations.fold("")(list => s" Die Modulvariablen, die sie zuweisen, werden darüber deklariert: $list."),
        s"Un programme Python démarre dans def main(), que le module appelle à la fin : ses ${moved.size} instruction(s) hors des définitions y sont écrites." +
          declarations.fold("")(list => s" Les variables du module qu’elles affectent sont déclarées au-dessus : $list.")))
    }
  }

  /** Python's rewrites in the order the writer applies them. */
  val rewrites: Vector[WritingRewrite] = Vector(OverloadsRenamed, PackageMembersPublic, ClassVisibilityDropped)

  /** Python's keywords and library names among the program's names ([[NamesKeptApart]]): a function `print` is
    * `print_`.
    */
  val NamesKeptApart: NamesKeptApart = new NamesKeptApart("python-names-kept-apart", Python, "Python", "lambda", "print")

  /** Python's patterns: its rewrites, then what the writer reports as it writes. */
  val all: Vector[WritingPattern] = rewrites ++ Vector(StatementsInMain, NamesKeptApart)

  /** `expression` with each member's visibility as `member` gives it and each class's as `owner` gives it, wherever the
    * tree holds a definition: the definitions themselves, calls, member reads and assignments, and the classes a
    * method names as its owner. Unchanged when nothing changes.
    */
  private def withVisibilities(expression: BeExpression)(member: BeVisibility => BeVisibility, owner: BeVisibility => BeVisibility): BeExpression = {
    def variableChanges(variable: BeDefineVariable) = member(variable.visibility) != variable.visibility

    def classChanges(definition: BeDefineClass): Boolean = owner(definition.visibility) != definition.visibility ||
      (definition.attributes ++ definition.staticAttributes).exists(variableChanges) || definition.methods.exists(functionChanges)

    def functionChanges(definition: BeDefineFunction): Boolean = member(definition.visibility) != definition.visibility ||
      definition.functionTypeInfo.isMethodInClass.exists(classChanges)

    def variable(definition: BeDefineVariable) = if variableChanges(definition) then definition.copy(visibility = member(definition.visibility)) else definition

    def ofClass(definition: BeDefineClass): BeDefineClass = definition.copy(visibility = owner(definition.visibility),
      attributes = definition.attributes.map(variable), staticAttributes = definition.staticAttributes.map(variable), methods = definition.methods.map(function))

    def function(definition: BeDefineFunction): BeDefineFunction = if !functionChanges(definition) then definition else
      definition.copy(visibility = member(definition.visibility), functionTypeInfo = definition.functionTypeInfo.copy(
        isMethodInClass = definition.functionTypeInfo.isMethodInClass.map(ofClass)))

    lazy val replaced: PartialFunction[BeExpression, BeExpression] = {
      case definition: BeDefineClass if classChanges(definition) => rewritten(ofClass(definition))
      case definition: BeDefineFunction if functionChanges(definition) => rewritten(function(definition))
      case definition: BeDefineVariable if variableChanges(definition) => rewritten(variable(definition))
      case BeFunctionCall(target, arguments) if functionChanges(target.definition) => rewritten(BeFunctionCall(target match {
        case BeCallTarget.Function(definition) => BeCallTarget.Function(function(definition))
        case BeCallTarget.InstanceMethod(instance, definition) => BeCallTarget.InstanceMethod(instance, function(definition))
        case BeCallTarget.StaticMethod(definition) => BeCallTarget.StaticMethod(function(definition))
        case BeCallTarget.Constructor(definition) => BeCallTarget.Constructor(function(definition))
      }, arguments))
      case BeMemberAccess(receiver, accessed) if variableChanges(accessed) => rewritten(BeMemberAccess(receiver, variable(accessed)))
      case BeAssignMember(receiver, assigned, value) if variableChanges(assigned) => rewritten(BeAssignMember(receiver, variable(assigned), value))
      case BeAssignVariable(target, value) if variableChanges(target) => rewritten(BeAssignVariable(variable(target), value))
      case BeUseValue(BeUseValueReference(used), context) if variableChanges(used) || context.exists(variableChanges) =>
        rewritten(BeUseValue(BeUseValueReference(variable(used)), context.map(variable)))
    }

    def rewritten(node: BeExpression): BeExpression = BeExpression.rewritten(node)(replaced)

    if expression.subtree.exists {
      case definition: BeDefineClass => classChanges(definition)
      case definition: BeDefineFunction => functionChanges(definition)
      case definition: BeDefineVariable => variableChanges(definition)
      case _ => false
    } then rewritten(expression) else expression
  }

  private def classes(expression: BeExpression): Vector[BeDefineClass] =
    expression.subtree.collect { case owner: BeDefineClass => owner }.toVector.distinctBy(_.name.universalInterpretation())

  private def className(owner: BeDefineClass, humanLanguage: HumanLanguage): String = PythonNames(humanLanguage).className(owner.name)

  private def owner(definition: BeDefineFunction, humanLanguage: HumanLanguage): Option[String] =
    definition.functionTypeInfo.isMethodInClass.map(owner => PythonNames(humanLanguage).className(owner.name))
}

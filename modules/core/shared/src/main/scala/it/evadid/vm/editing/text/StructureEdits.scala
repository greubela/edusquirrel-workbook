package it.evadid.vm.editing.text

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.code.defining.BeVisibility
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.layer.{
  AttributeDeclaration, FunctionDeclaration, ParameterDeclaration, SourceSpan, StructureDefinition,
  StructurePath, StructureType
}
import it.evadid.vm.naming.{BeEntityName, SourceNames}
import it.evadid.vm.state.ProgrammingStateTextBased.SingleModule

/** The structure editor's edits of a Java, Python or Scala module (adding a function, constructor or attribute, changing an
  * attribute, removing a definition) as edits of its text: the one place for them, language-neutral, with the
  * language's text written by its [[StructureWriter]]. Every target is named by its [[StructurePath]] and found through
  * the spans of its owner's definitions ([[it.evadid.vm.conversion.SourceView.definitions]]); nothing goes through
  * `BeExpression`, so the rest of the text stays as written. See [structure edits](docs/architecture/structure-edits.md).
  */
object StructureEdits {
  /** An attribute as a dialog asks for it; `typeText` and `initializer` are written in the module's language. */
  final case class Attribute(name: String, typeText: String = "", initializer: String = "",
      visibility: BeVisibility = BeVisibility.Private, isStatic: Boolean = false)

  /** A function as a dialog asks for it, written in the module's language. */
  final case class Function(name: String, parameters: String = "", returnType: String = "", isStatic: Boolean = false)

  /** What a dialog asks for. Parameters and types are written in the module's language; owners are classes or the module
    * code ([[ProgramOwners.path]]).
    */
  enum Request {
    case AddFunction(owner: StructurePath, function: Function)
    /** A constructor taking `parameters`, assigning those its language assigns ([[StructureWriter.assigns]]) when
      * `assignAttributes`.
      */
    case AddConstructor(owner: StructurePath, parameters: String, assignAttributes: Boolean)
    /** Adds `attribute`, or replaces the declaration of the attribute at `previous` by it. */
    case SetAttribute(owner: StructurePath, previous: Option[StructurePath], attribute: Attribute)
    case Remove(definition: StructurePath)
  }

  /** Why a request is refused. */
  enum Refusal {
    case InvalidName, MissingType, Exists, Unreadable, NotFound
    /** The module's language has no structure writer ([[StructureWriter.of]]). */
    case NoStructureWriter
    /** The definition shares its declaration with others (`int a, b;`) or is part of a function. */
    case Ambiguous
  }

  /** `module` with `request` applied and the path of the added or changed definition (of its owner after a removal). */
  def applied(module: SingleModule, request: Request): Either[Refusal, (SingleModule, StructurePath)] =
    StructureWriter.of(module.associatedLanguage).toRight(Refusal.NoStructureWriter).flatMap(writer => request match {
      case Request.AddFunction(owner, Function(name, parameters, returnType, isStatic)) =>
        if !SourceNames.validName(name.trim, writer.language) then Left(Refusal.InvalidName)
        else if writer.typesRequired && returnType.trim.isEmpty then Left(Refusal.MissingType)
        else ownerAt(module, owner, writer).flatMap(found =>
          found.added(writer.inserted(found.text, writer.function(name.trim, parameters.trim, returnType.trim, isStatic, found.inModuleCode),
            isStatic, found.inModuleCode), StructureType.Function).map(found.written))
      case Request.AddConstructor(owner, parameters, assign) =>
        ownerAt(module, owner, writer).flatMap { found =>
          val className = owner.definitions.lastOption.fold("")(_.identifierGiven)
          found.added(writer.withConstructor(found.text, className, parameters.trim, Vector.empty), StructureType.Function).flatMap { (text, path) =>
            val assigned = Option.when(assign)(found.copy(text = text).function(path)).flatten.toVector
              .flatMap(_.parameters.filterNot(_.isMarker).filter(writer.assigns(_, found.attributes)).map(_.name))
            if assigned.isEmpty then Right(text -> path)
            else found.added(writer.withConstructor(found.text, className, parameters.trim, assigned), StructureType.Function)
          }.map(found.written)
        }
      case Request.SetAttribute(owner, previous, attribute) =>
        val name = attribute.name.trim
        val path = owner / StructureDefinition(StructureType.Variable, name)
        val wanted = attribute.copy(name = name, typeText = attribute.typeText.trim, initializer = attribute.initializer.trim)

        def inserted(owner: Owner) = writer.inserted(owner.text, writer.attribute(wanted, owner.inModuleCode), wanted.isStatic, owner.inModuleCode)

        if !SourceNames.validName(name, writer.language) then Left(Refusal.InvalidName)
        else if writer.typesRequired && attribute.typeText.trim.isEmpty then Left(Refusal.MissingType)
        else ownerAt(module, owner, writer).flatMap { found =>
          if !previous.contains(path) && found.definitions.exists(_.path == path) then Left(Refusal.Exists)
          else previous.fold(found.added(inserted(found), StructureType.Variable))(old => found.located(old).flatMap(span =>
              found.attributeAt(span).flatMap(before => writer.changed(before, wanted, found.inModuleCode) match {
                case Some(declaration) => found.checked(found.text.take(span.start) + declaration + found.text.drop(span.end), path)
                case None => found.removed(span).flatMap(rest => found.checked(inserted(found.copy(text = rest)), path))
              })))
            .map(found.written)
        }
      case Request.Remove(definition) =>
        module.owners.collectFirst { case (key, text) if definition.startsWith(ProgramOwners.path(key)) &&
            definition.definitions.size > ProgramOwners.path(key).definitions.size => Owner(module, key, text, writer)
          }
          .toRight(Refusal.NotFound)
          .flatMap(found => found.located(definition).flatMap(found.removed).map(text => found.written(text -> found.path)))
    })

  /** The attribute at `path`, read for changing it, unless it shares its declaration with others or is one a function
    * sets (Python's `self.size = size`), which is changed there.
    */
  def attribute(module: SingleModule, path: StructurePath): Either[Refusal, AttributeDeclaration] =
    StructureWriter.of(module.associatedLanguage).toRight(Refusal.NoStructureWriter).flatMap(writer => module.owners.collectFirst { case (key, text) if path.startsWith(ProgramOwners.path(key)) => Owner(module, key, text, writer) }
      .toRight(Refusal.NotFound)
      .flatMap(found => found.located(path).flatMap(found.attributeAt)
        .filterOrElse(attribute => !found.view.declarations.allFunctions.exists(function => function.hasBody && function.span.contains(attribute.span)), Refusal.Ambiguous)))

  /** The source of a new class named `name` of `module`'s language and its owner path; placing it is the editor's (a Java
    * class becomes a module of its own, a Python class an owner of the module).
    */
  def newClass(module: SingleModule, name: String): Either[Refusal, (String, StructurePath)] =
    StructureWriter.of(module.associatedLanguage).toRight(Refusal.NoStructureWriter).flatMap { writer =>
      val key = BeEntityName.fromCodeString(name.trim)
      val source = writer.classSource(name.trim)
      if !SourceNames.validName(name.trim, writer.language) then Left(Refusal.InvalidName)
      else if module.definedClasses.keys.exists(ProgramOwners.sameName(_, key)) then Left(Refusal.Exists)
      else if !writer.readable(source) then Left(Refusal.Unreadable)
      else Right(source -> ProgramOwners.path(key))
    }

  private def ownerAt(module: SingleModule, path: StructurePath, writer: StructureWriter): Either[Refusal, Owner] =
    module.owners.collectFirst { case (key, text) if ProgramOwners.path(key) == path => Owner(module, key, text, writer) }
      .toRight(Refusal.NotFound)

  /** The owner stored as `key` of `module`, with its `text`. */
  private final case class Owner(module: SingleModule, key: BeEntityName, text: String, writer: StructureWriter) {
    val path: StructurePath = ProgramOwners.path(key)

    def inModuleCode: Boolean = path == StructurePath.moduleCode

    lazy val view = ProgrammingStateConverter.source(text, writer.language)

    lazy val definitions: Vector[StructurePath.Defined] = if inModuleCode then view.moduleCodeDefinitions else view.definitions

    /** The class's attributes that are not static. */
    def attributes: Vector[AttributeDeclaration] =
      view.declarations.classes.headOption.toVector.flatMap(_.attributes).filterNot(_.modifiers.isStatic)

    def function(at: StructurePath): Option[FunctionDeclaration] =
      definitions.find(_.path == at).flatMap(defined => view.declarations.allFunctions.find(_.span == defined.span))

    /** The span of the definition at `at`, unless it is missing or shares its span. */
    def located(at: StructurePath): Either[Refusal, SourceSpan] = definitions.filter(_.path == at) match {
      case Vector(defined) if definitions.count(_.span == defined.span) == 1 => Right(defined.span)
      case Vector() => Left(Refusal.NotFound)
      case _ => Left(Refusal.Ambiguous)
    }

    /** The attribute declared at `span`. */
    def attributeAt(span: SourceSpan): Either[Refusal, AttributeDeclaration] =
      view.declarations.classes.flatMap(_.attributes).concat(view.declarations.attributes).find(_.span == span).toRight(Refusal.NotFound)

    /** `edited`, this owner's text with a declaration more, and the path of the `kind` of definition it adds (a
      * constructor's assignments may add attributes besides it).
      */
    def added(edited: String, kind: StructureType): Either[Refusal, (String, StructurePath)] = {
      if !writer.readable(edited) then Left(Refusal.Unreadable)
      else {
        def counts(of: Vector[StructurePath.Defined]) = of.groupMapReduce(_.path)(_ => 1)(_ + _)

        val (before, after) = (counts(definitions), counts(copy(text = edited).definitions))
        after.filter((path, count) => count > before.getOrElse(path, 0) && path.definitions.lastOption.exists(_.typeToDefine == kind))
          .toVector match {
          case Vector((path, 1)) => Right(edited -> path)
          case _ => Left(Refusal.Exists)
        }
      }
    }

    /** `edited` and `expected`, if it reads and defines `expected` once. */
    def checked(edited: String, expected: StructurePath): Either[Refusal, (String, StructurePath)] =
      if !writer.readable(edited) then Left(Refusal.Unreadable)
      else if copy(text = edited).definitions.count(_.path == expected) != 1 then Left(Refusal.Exists)
      else Right(edited -> expected)

    /** The text without the definition at `span`, its line's indentation and line break; what the owner then needs instead
      * where it would not read ([[StructureWriter.placeholder]]).
      */
    def removed(span: SourceSpan): Either[Refusal, String] = {
      def lineEnd(from: Int) = text.indexOf('\n', from) match {
        case -1 => text.length
        case at => at + 1
      }

      val lineStart = text.lastIndexOf('\n', span.start - 1) + 1
      val start = if text.substring(lineStart, span.start).isBlank then lineStart else span.start
      val lineAfter = if text.substring(span.end, lineEnd(span.end)).isBlank then lineEnd(span.end) else span.end
      // Between two blank lines, one goes with the definition.
      val blankBefore = start == lineStart && start > 0 && text.substring(text.lastIndexOf('\n', start - 2) + 1, start).isBlank
      val blankAfter = lineAfter < text.length && text.substring(lineAfter, lineEnd(lineAfter)).isBlank
      val end = if blankBefore && blankAfter then lineEnd(lineAfter) else lineAfter
      val cut = text.take(start) + text.drop(end)
      if writer.readable(cut) then Right(cut)
      else writer.placeholder.map { placeholder =>
        val first = text.indexWhere(!_.isWhitespace, span.start).max(span.start)
        val indentation = text.substring(text.lastIndexOf('\n', first - 1) + 1, first).takeWhile(_.isWhitespace)
        text.take(start) + indentation + placeholder + "\n" + text.drop(end)
      }.filter(writer.readable).toRight(Refusal.Unreadable)
    }

    /** `module` with this owner's text replaced, and `edited`'s path. */
    def written(edited: (String, StructurePath)): (SingleModule, StructurePath) =
      module.withOwners(module.owners.map((owner, code) => owner -> (if owner == key then edited._1 else code))) -> edited._2
  }
}

/** The language-specific part of [[StructureEdits]]: names, declarations and where they go in an owner's text. */
trait StructureWriter {
  def language: ProgrammingLanguage

  /** Whether a function's return type and an attribute's type must be given. */
  def typesRequired: Boolean

  /** The visibilities a class's attribute is written with, in a dialog's order; none where the language writes none. */
  def visibilities: Vector[BeVisibility]

  /** The modifier written for `visibility`; empty where the language writes none for it. */
  def keyword(visibility: BeVisibility): String

  /** Whether a class can declare attributes of its own besides its objects'. */
  def staticAttributes: Boolean

  /** Whether a constructor's parameters become attributes, or are assigned to those the class has already. */
  def constructorAddsAttributes: Boolean

  /** What a dialog adding a function or an attribute starts with, and parameters as an example. */
  def newFunction: StructureEdits.Function

  def newAttribute: StructureEdits.Attribute

  def parametersExample: String

  /** Whether an owner's `code` reads completely. */
  def readable(code: String): Boolean

  def classSource(name: String): String

  def function(name: String, parameters: String, returnType: String, isStatic: Boolean, inModuleCode: Boolean): String

  /** `ownerText`, the class `className`, with a constructor taking `parameters` and assigning the attributes named
    * `assigned` from them.
    */
  def withConstructor(ownerText: String, className: String, parameters: String, assigned: Vector[String]): String

  /** Whether a constructor asked to assign attributes assigns `parameter`, given the class's non-static `attributes`. */
  def assigns(parameter: ParameterDeclaration, attributes: Vector[AttributeDeclaration]): Boolean

  def attribute(value: StructureEdits.Attribute, inModuleCode: Boolean): String

  /** The declaration standing for `before` once it is `after`; none where it then belongs elsewhere in its owner (Scala's
    * static attributes are its companion's).
    */
  def changed(before: AttributeDeclaration, after: StructureEdits.Attribute, inModuleCode: Boolean): Option[String] =
    Some(attribute(after, inModuleCode))

  /** `ownerText` with the member `declaration` inserted where its language puts new members, static ones or others. */
  def inserted(ownerText: String, declaration: String, isStatic: Boolean, inModuleCode: Boolean): String

  /** The statement standing for an owner's emptied body, where an empty one does not read. */
  def placeholder: Option[String]

  /** The key of the class owner stored as `owner` once its text is `code`, which `others` of the module's owners do not
    * hold ([[ProgramOwners.keyAfter]]): the first class it declares, unless `owner` or one of `others` already has that
    * name (so an edited declaration keeps its position under its new name).
    */
  def ownerAfter(owner: BeEntityName, code: String, others: Seq[BeEntityName]): BeEntityName =
    ProgrammingStateConverter.source(code, language).declarations.classes.headOption
      .map(declared => BeEntityName.fromCodeString(declared.name))
      .filterNot(name => (owner +: others).exists(ProgramOwners.sameName(_, name))).getOrElse(owner)
}

object StructureWriter {
  /** The languages with structure editing (Arduino C's sketches are edited as text). */
  val all: Vector[StructureWriter] = Vector(JavaStructureWriter, PythonStructureWriter, ScalaStructureWriter)

  /** The writer of a text-based module's language; none for a language without structure editing. */
  def of(language: ProgrammingLanguage): Option[StructureWriter] = all.find(_.language == language)
}

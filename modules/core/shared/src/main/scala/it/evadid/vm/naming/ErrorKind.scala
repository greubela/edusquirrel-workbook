package it.evadid.vm.naming

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python, Scala}

import scala.annotation.tailrec

/** What can go wrong when a program runs, named by its meaning, never by a language. Each kind is a built-in class of the
  * shared tree ([[it.evadid.vm.modules.ErrorFunctionality]]) deriving from its `broader` kind, if it has one.
  */
enum ErrorKind(val broader: Option[ErrorKind]) {
  /** Any error. */
  case General extends ErrorKind(None)
  case InvalidArgument extends ErrorKind(Some(ErrorKind.General))
  /** A text that should be a number. */
  case InvalidNumber extends ErrorKind(Some(ErrorKind.InvalidArgument))
  /** A position outside a list or text. */
  case IndexOutOfRange extends ErrorKind(Some(ErrorKind.General))
  /** A division by zero. */
  case Arithmetic extends ErrorKind(Some(ErrorKind.General))
  case InvalidState extends ErrorKind(Some(ErrorKind.General))
  case NotSupported extends ErrorKind(Some(ErrorKind.General))
  /** A member of no object. */
  case MissingObject extends ErrorKind(Some(ErrorKind.General))
  /** A key a dictionary does not have. */
  case MissingKey extends ErrorKind(Some(ErrorKind.General))

  /** The name of the kind's class: with a dot, so that no program can spell it. */
  lazy val className: BeEntityName = BeEntityName.fromCodeString("error." + NamingStyle.SnakeCase.applyStyle(NamingStyle.fromAnyNotationToParts(toString)))

  /** Whether an error of this kind is one of `kind` too: what a handler of `kind` catches. */
  @tailrec final def is(kind: ErrorKind): Boolean = this == kind || (broader match {
    case Some(next) => next.is(kind)
    case None => false
  })
}

object ErrorKind {
  private val byName: Map[String, ErrorKind] = values.map(kind => kind.className.universalInterpretation() -> kind).toMap

  /** The kind whose class is named `name`, if it is one's. */
  def named(name: BeEntityName): Option[ErrorKind] = byName.get(name.universalInterpretation())

  /** The first of `handlers` that never runs, as one before it catches everything it would, with that one; each catches
    * the kind `caught` gives.
    */
  def covered(handlers: Seq[ErrorKind], caught: ErrorKind => ErrorKind = identity): Option[(ErrorKind, ErrorKind)] =
    handlers.zipWithIndex.iterator.flatMap((kind, index) => handlers.take(index).find(earlier => caught(kind).is(caught(earlier))).map(kind -> _)).nextOption()
}

/** What the languages call the classes of each [[ErrorKind]]. Snap and Arduino C have none. */
object ErrorNames {
  /** What the class of each kind is called in the languages that have it. */
  private val names: Map[ErrorKind, Map[ProgrammingLanguage, String]] = Map(
    ErrorKind.General -> Map(Python -> "Exception", Java -> "RuntimeException", Scala -> "RuntimeException"),
    ErrorKind.InvalidArgument -> Map(Python -> "ValueError", Java -> "IllegalArgumentException", Scala -> "IllegalArgumentException"),
    ErrorKind.InvalidNumber -> Map(Java -> "NumberFormatException", Scala -> "NumberFormatException"),
    ErrorKind.IndexOutOfRange -> Map(Python -> "IndexError", Java -> "IndexOutOfBoundsException", Scala -> "IndexOutOfBoundsException"),
    ErrorKind.Arithmetic -> Map(Python -> "ZeroDivisionError", Java -> "ArithmeticException", Scala -> "ArithmeticException"),
    ErrorKind.InvalidState -> Map(Python -> "RuntimeError", Java -> "IllegalStateException", Scala -> "IllegalStateException"),
    ErrorKind.NotSupported -> Map(Python -> "NotImplementedError", Java -> "UnsupportedOperationException", Scala -> "UnsupportedOperationException"),
    ErrorKind.MissingObject -> Map(Java -> "NullPointerException", Scala -> "NullPointerException"),
    ErrorKind.MissingKey -> Map(Python -> "KeyError", Scala -> "NoSuchElementException"))

  /** Classes a language has beside [[names]], read as the kind closest to them. Every other error class is read as a
    * [[ErrorKind.General]] one where a program throws or catches it.
    */
  private val closest: Map[ProgrammingLanguage, Map[String, ErrorKind]] = {
    val ofJava = Map("Exception" -> ErrorKind.General, "Throwable" -> ErrorKind.General,
      "ArrayIndexOutOfBoundsException" -> ErrorKind.IndexOutOfRange, "StringIndexOutOfBoundsException" -> ErrorKind.IndexOutOfRange)
    Map(Python -> Map("BaseException" -> ErrorKind.General, "ArithmeticError" -> ErrorKind.Arithmetic), Java -> ofJava, Scala -> ofJava)
  }

  /** The kind `language` writes an error of `kind` as: the nearest broader one it has a class for, if not `kind` itself. */
  @tailrec def nearest(kind: ErrorKind, language: ProgrammingLanguage): ErrorKind = kind.broader match {
    case Some(next) if !names(kind).contains(language) => nearest(next, language)
    case _ => kind
  }

  /** The class `language` writes an error of `kind` as; none in a language without errors. */
  def nameIn(kind: ErrorKind, language: ProgrammingLanguage): Option[String] = names(nearest(kind, language)).get(language)

  /** The class of `kind` in the first language that has one, to name it where the target has none. */
  def nameElsewhere(kind: ErrorKind): String = names(kind).toSeq.sortBy(_._1.toString).map(_._2).headOption.mkString

  /** The kinds `language` has a class for, by its name. */
  def classesOf(language: ProgrammingLanguage): Map[String, ErrorKind] =
    names.toSeq.flatMap((kind, spelled) => spelled.get(language).map(_ -> kind)).toMap

  /** The kinds closest to the classes `language` has beside [[classesOf]], as far as they are known. */
  def closestIn(language: ProgrammingLanguage): Map[String, ErrorKind] = closest.getOrElse(language, Map.empty)
}

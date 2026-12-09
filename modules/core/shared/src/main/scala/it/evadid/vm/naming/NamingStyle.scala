package it.evadid.vm.naming

sealed trait NamingStyle {
  def applyStyle(parts: List[String]): String

  def stringToParts(string: String): List[String]
}

object NamingStyle {

  private def splitOnUnderscore(str: String): List[String] = str.split("[_]+").filter(_.nonEmpty).toList

  private def splitOnSpaces(str: String): List[String] = str.split("[\\s]+").toList

  private def splitOnUppercase(str: String): List[String] = {
    if (str.isEmpty) Nil
    else {
      val builder = List.newBuilder[String]
      val current = new StringBuilder
      str.foreach { char =>
        if (char.isUpper && current.nonEmpty) {
          builder += current.toString().toLowerCase
          current.clear()
        }
        current.append(char)
      }
      if (current.nonEmpty) builder += current.toString().toLowerCase
      builder.result()
    }
  }

  /** Whether `spelling` is a constant's: capital letters, digits and underscores, starting with a letter (`DEFAULT`,
    * `MAX_SIZE`, `A`). Such names keep their spelling, which no style's parts could restore.
    */
  def isConstant(spelling: String): Boolean = spelling.nonEmpty && spelling.head.isUpper && spelling.forall(char => char.isUpper || char.isDigit || char == '_')

  def fromAnyNotationToParts(stringWithUnknownStyle: String): List[String] = {
    val parts = splitOnSpaces(stringWithUnknownStyle).flatMap(splitOnUnderscore).flatMap(splitOnUppercase).filter(_.nonEmpty)
    // "_" is a real Python name. Splitting on underscores would drop it entirely.
    if parts.nonEmpty then parts
    else if stringWithUnknownStyle.nonEmpty && stringWithUnknownStyle.forall(_ == '_') then List(stringWithUnknownStyle)
    else Nil
  }

  case object CamelCase extends NamingStyle {
    def applyStyle(parts: List[String]): String = {
      parts.headOption.map(_.toLowerCase).getOrElse("") + parts.drop(1).map(_.toLowerCase.capitalize).mkString
    }

    def stringToParts(string: String): List[String] = {
      splitOnUppercase(string)
    }
  }

  case object SnakeCase extends NamingStyle {
    def applyStyle(parts: List[String]): String = {
      parts.map(_.toLowerCase).mkString("_")
    }

    def stringToParts(string: String): List[String] = {
      splitOnUnderscore(string.toLowerCase)
    }
  }

  case object AllcapsSchool extends NamingStyle {
    def applyStyle(parts: List[String]): String = {
      parts.map(_.toUpperCase).mkString("_")
    }

    def stringToParts(string: String): List[String] = {
      splitOnUnderscore(string.toLowerCase)
    }
  }

}

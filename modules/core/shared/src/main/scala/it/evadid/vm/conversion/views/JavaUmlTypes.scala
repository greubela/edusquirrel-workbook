package it.evadid.vm.conversion.views

import it.evadid.vm.conversion.javacode.JavaType

/** The classes a Java type refers to, for associations: a list, array or other collection refers to many. Types the
  * syntax tree has no form for (`Map<String, Player>`) are read from their text.
  */
private[views] object JavaUmlTypes {
  final case class Reference(classNames: Vector[String], many: Boolean)

  private val collections = Set("List", "ArrayList", "LinkedList", "Set", "HashSet", "TreeSet", "Map", "HashMap", "TreeMap",
    "Collection", "Queue", "Deque", "ArrayDeque")
  private val builtIn = JavaType.Primitive.values.map(_.spelling).toSet ++ Set(JavaType.Void.spelling, JavaType.Text.spelling, "extends", "super")
  private val qualifiedName = """[A-Za-z_$][\w$]*(?:\s*\.\s*[A-Za-z_$][\w$]*)*""".r

  /** A type as written. */
  def ofText(text: String): Reference = {
    val names = qualifiedName.findAllIn(text).map(simpleName).toVector
    Reference(names.filterNot(name => collections(name) || builtIn(name)), text.contains('[') || names.exists(collections))
  }

  /** A type's class without type arguments or package: `java.lang.Comparable<T>` is `Comparable`. */
  def simpleName(text: String): String = text.takeWhile(_ != '<').split('.').last.trim
}

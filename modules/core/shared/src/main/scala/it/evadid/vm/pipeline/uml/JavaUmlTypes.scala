package it.evadid.vm.pipeline.uml

import it.evadid.vm.pipeline.javacode.JavaType

/** The classes a Java type refers to, for associations: a list, array or other collection refers to many. Types the
  * syntax tree has no form for (`Map<String, Player>`) are read from their text.
  */
private[uml] object JavaUmlTypes {
  final case class Reference(classNames: Vector[String], many: Boolean)

  private val collections = Set("List", "ArrayList", "LinkedList", "Set", "HashSet", "TreeSet", "Map", "HashMap", "TreeMap",
    "Collection", "Queue", "Deque", "ArrayDeque")
  private val builtIn = JavaType.Primitive.values.map(_.spelling).toSet ++ Set(JavaType.Void.spelling, JavaType.Text.spelling, "extends", "super")
  private val qualifiedName = """[A-Za-z_$][\w$]*(?:\s*\.\s*[A-Za-z_$][\w$]*)*""".r

  def of(javaType: JavaType): Reference = javaType match {
    case _: JavaType.Primitive | JavaType.Void | JavaType.Text => Reference(Vector.empty, many = false)
    case JavaType.Named(name) => Reference(Vector(simpleName(name)), many = false)
    case JavaType.ListOf(_, element) => Reference(element.toVector.flatMap(of(_).classNames), many = true)
    case JavaType.SetOf(_, element) => Reference(element.toVector.flatMap(of(_).classNames), many = true)
    case JavaType.MapOf(_, types) => Reference(types.toVector.flatMap((key, value) => of(key).classNames ++ of(value).classNames), many = true)
    case JavaType.ArrayOf(element) => Reference(of(element).classNames, many = true)
  }

  /** A type as written. */
  def ofText(text: String): Reference = {
    val names = qualifiedName.findAllIn(text).map(simpleName).toVector
    Reference(names.filterNot(name => collections(name) || builtIn(name)), text.contains('[') || names.exists(collections))
  }

  /** A type's class without type arguments or package: `java.lang.Comparable<T>` is `Comparable`. */
  def simpleName(text: String): String = text.takeWhile(_ != '<').split('.').last.trim
}

package it.evadid.core.datastructures.uml

/** Where a class box comes from. Only the program's own classes can be edited; library classes are those of the
  * program's dependencies, and unknown classes are what the program uses without anything defining it, members of a
  * library class the library lacks included ([[UmlMember.implied]]).
  */
enum UmlClassOrigin {
  case Program, Library, Unknown

  def editable: Boolean = this == Program
}

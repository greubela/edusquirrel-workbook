package it.evadid.vm.types

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.naming.BeEntityName
import munit.FunSuite
import upickle.default.{read, write}

/** Lists, sets and dictionaries: their saved form, display and assignment rules. */
class CollectionTypesSpec extends FunSuite {
  private val nested: Seq[BeDataType] = Seq(
    BeDataType.SetType(BeDataType.Int),
    BeDataType.DictType(BeDataType.String, BeDataType.ListType(BeDataType.Numeric)),
    BeDataType.ListType(BeDataType.SetType(BeDataType.String)),
    BeDataType.DictType(BeDataType.Int, BeDataType.ClassType(BeEntityName.fromLiteral("Walker"))),
    BeDataType.SetType(BeDataType.AnyType))

  test("sets and dictionaries are saved under the literal tags setOf and dictOf and read back") {
    assertEquals(write[BeDataType](BeDataType.SetType(BeDataType.Int)), """{"setOf":"Int"}""")
    assertEquals(write[BeDataType](BeDataType.DictType(BeDataType.String, BeDataType.Int)), """{"dictOf":{"key":"String","value":"Int"}}""")
    nested.foreach(dataType => assertEquals(read[BeDataType](write(dataType)), dataType))
  }

  test("saved types written before sets and dictionaries read unchanged") {
    assertEquals(read[BeDataType]("""{"listOf":"Int"}"""), BeDataType.ListType(BeDataType.Int))
    assertEquals(read[BeDataType]("\"AnyType\""), BeDataType.AnyType)
    assertEquals(write[BeDataType](BeDataType.ListType(BeDataType.String)), """{"listOf":"String"}""")
  }

  test("type hints print as Python and Java spell them, with boxed Java items") {
    assertEquals(BeDataType.SetType(BeDataType.Int).formatTypeForDisplay.getInLanguage(Python), "set[int]")
    assertEquals(BeDataType.SetType(BeDataType.Int).formatTypeForDisplay.getInLanguage(Java), "Set<Integer>")
    val dict = BeDataType.DictType(BeDataType.String, BeDataType.Numeric)
    assertEquals(dict.formatTypeForDisplay.getInLanguage(Python), "dict[str, float]")
    assertEquals(dict.formatTypeForDisplay.getInLanguage(Java), "Map<String, Double>")
  }

  test("an untyped set or dictionary fits any of its kind, other kinds do not") {
    val ints = BeDataType.SetType(BeDataType.Int)
    assert(ints.canTakeValuesFrom(BeDataType.SetType(BeDataType.AnyType)).possibleWithoutSyntaxErrors)
    assert(!ints.canTakeValuesFrom(BeDataType.ListType(BeDataType.Int)).possibleWithoutSyntaxErrors)
    val dict = BeDataType.DictType(BeDataType.String, BeDataType.Int)
    assert(dict.canTakeValuesFrom(BeDataType.DictType(BeDataType.AnyType, BeDataType.AnyType)).possibleWithoutSyntaxErrors)
    assert(!dict.canTakeValuesFrom(BeDataType.DictType(BeDataType.Int, BeDataType.Int)).possibleWithoutSyntaxErrors)
    assert(!BeDataType.Int.canTakeValuesFrom(dict).possibleWithoutSyntaxErrors)
  }
}

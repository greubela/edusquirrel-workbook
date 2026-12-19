package it.evadid.vm.conversion.snapexpression

import it.evadid.vm.state.ProgramFixtures.distances
import it.evadid.core.datastructures.language.AppLanguage.{Python, SnapLanguage}
import it.evadid.vm.code.errors.ProgrammingConversionException
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.conversion.snapcode.SourceParsing
import it.evadid.vm.types.BeDataType
import it.evadid.vm.state.*
import munit.FunSuite

/** A Snap state's meta information: an attribute, written into and read from one JSON scene header entry. */
class SnapMetaHeaderSpec extends FunSuite {
  private val python = ProgrammingState.fromRaw("from turtle import *\n\nsize: int = 2\n\ndef step(times: int) -> int:\n    k: int = times * size\n" +
    "    forward(k)\n    return k\n\ndef main():\n    count: int = 3\n    forward(step(count))\n\nmain()\n", Python, KnownDependencies.libraries)

  private def name(text: String) = BeEntityName.fromCodeString(text)

  private def document(xml: String) = SourceParsing.snap(xml).syntax.fold(failure => fail(failure.message), identity)

  test("converter 3 records each variable's place and type and each block's types") {
    val snap = ProgrammingStateSnapStructured.of(python.toBeExpression)
    assertEquals(snap.metaInformation, SnapStateMetaInformation(python.availableDependencies,
      Map("size" -> VariableConfig(name("size"), BeDataType.Int, VariablePosition.Program),
        "count" -> VariableConfig(name("count"), BeDataType.Int, VariablePosition.LocalOf(name("main")))),
      Map("step" -> FunctionConfig(Map("times" -> BeDataType.Int), Some(BeDataType.Int), Map("k" -> BeDataType.Int)))))
    // The project's header holds the same libraries, variables and blocks, so raw reading of its XML gives the same state.
    assertEquals(SnapMetaHeader.of(snap.model), Some(snap.metaInformation))
    assertEquals(ProgrammingState.fromRaw(snap.toSnapXml, SnapLanguage), snap)
    assertEquals(snap.toPythonState.toString, python.toBeExpression.toPythonState.toString)
  }

  test("the attribute decides: XML is written with it, reading uses it, a different header is replaced") {
    val snap = ProgrammingStateSnapStructured.of(python.toBeExpression)
    val untyped = snap.copy(metaInformation = SnapStateMetaInformation(snap.availableDependencies))
    assertEquals(SnapMetaHeader.of(document(untyped.toSnapXml)), Some(untyped.metaInformation))
    assert(untyped.toPythonState.toString.contains("count: int"), untyped.toPythonState.toString)
    assertEquals(distances(untyped), distances(snap))
    // withMeta replaces the entry rather than adding one.
    val twice = SnapMetaHeader.withMeta(SnapMetaHeader.withMeta(snap.model, untyped.metaInformation), snap.metaInformation)
    assertEquals(twice.root.descendants.count(_.element.tag == SnapMetaHeader.Key), 1)
    assertEquals(SnapMetaHeader.of(twice).map(_.variables), Some(snap.metaInformation.variables))
  }

  test("XML without meta information stays as it is; every project variable is then the program's, typed by its values") {
    val xml = """<project name="p" app="Snap! 10" version="2"><scenes select="1"><scene name="p"><stage name="Stage"><sprites select="1"><sprite name="S"><scripts><script><block s="receiveGo"/><block s="doSetVar"><l>n</l><l>3</l></block><block s="doSetVar"><l>flag</l><l><bool>true</bool></l></block><block s="doSetVar"><l>m</l><block s="reportVariadicSum"><list><block var="n"/><l>1</l></list></block></block><block s="forward"><block var="m"/></block></script></scripts></sprite></sprites></stage><variables><variable name="n"><l>0</l></variable><variable name="flag"><l>0</l></variable><variable name="m"><l>0</l></variable></variables></scene></scenes></project>"""
    val state = ProgrammingStateSnapStructured.fromRaw(xml, KnownDependencies.libraries)
    assertEquals(ProgrammingStateSnapStructured.fromRaw(xml).toSnapXml, xml)
    assertEquals(SnapMetaHeader.of(document(state.toSnapXml)).map(_.availableDependencies), Some(KnownDependencies.libraries),
      "the libraries it is read with are written into its header")
    assertEquals(state.metaInformation.variables, Map.empty)
    val text = state.toPythonState.toString
    // n and m only hold whole numbers; flag only a truth value (its saved 0 is never read).
    Seq("n: int", "m: int", "flag: bool").foreach(line => assert(text.linesIterator.exists(_.startsWith(line)), s"$line in\n$text"))
    assert(!text.contains("    n: "), text)
    assertEquals(distances(state), List(4.0))
    // A variable given a number and then a truth value changes its type, which has no shared form.
    val mixed = xml.replace("""<l>flag</l><l><bool>true</bool></l>""", """<l>n</l><l><bool>true</bool></l>""")
    val error = intercept[ProgrammingConversionException](ProgrammingStateSnapStructured.fromRaw(mixed, KnownDependencies.libraries).toPythonState)
    assert(error.getMessage.contains("variabletypechanged"), error.getMessage)
  }

  test("an unreadable entry is no meta information") {
    assertEquals(SnapMetaHeader.read("{not json"), None)
    val snap = ProgrammingStateSnapStructured.of(python.toBeExpression)
    val damaged = snap.toSnapXml.replaceAll("<metaInformation>.*?</metaInformation>", "<metaInformation>{not json</metaInformation>")
    assertEquals(ProgrammingStateSnapStructured.fromRaw(damaged, KnownDependencies.libraries).metaInformation.variables, Map.empty)
  }
}

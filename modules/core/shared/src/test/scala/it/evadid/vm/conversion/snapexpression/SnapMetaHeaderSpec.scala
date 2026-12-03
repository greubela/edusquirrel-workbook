package it.evadid.vm.conversion.snapexpression

import it.evadid.core.datastructures.language.AppLanguage.{Python, SnapLanguage}
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.parsing.source.SourceParsing
import it.evadid.vm.parsing.source.SourceParsing.SourceLanguage
import it.evadid.vm.types.BeDataType
import it.evadid.workbook.interactions.programming.state.*
import munit.FunSuite

/** A Snap state's meta information: an attribute, written into and read from one JSON scene header entry. */
class SnapMetaHeaderSpec extends FunSuite {
  private val python = ProgrammingState.fromRaw("from turtle import *\n\nsize: int = 2\n\ndef step(times: int) -> int:\n    k: int = times * size\n" +
    "    forward(k)\n    return k\n\ndef main():\n    count: int = 3\n    forward(step(count))\n\nmain()\n", Python, KnownDependencies.libraries)
  private def name(text: String) = BeEntityName.fromCodeString(text)
  private def document(xml: String) = SourceParsing.parse(xml, SourceLanguage.Snap).syntax.fold(failure => fail(failure.message), identity)
  private def drawing(state: ProgrammingState) = state.toBeExpression.turtleCommandExecutionInfo.completedCommands.flatMap(_.args)

  test("converter 3 records each variable's place and type and each block's types") {
    val snap = ProgrammingStateSnapScalaModel.of(python.toBeExpression)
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
    val snap = ProgrammingStateSnapScalaModel.of(python.toBeExpression)
    val untyped = snap.copy(metaInformation = SnapStateMetaInformation(snap.availableDependencies))
    assertEquals(SnapMetaHeader.of(document(untyped.toSnapXml)), Some(untyped.metaInformation))
    assert(untyped.toPythonState.toString.contains("count: float"), untyped.toPythonState.toString)
    assertEquals(drawing(untyped), drawing(snap))
    // withMeta replaces the entry rather than adding one.
    val twice = SnapMetaHeader.withMeta(SnapMetaHeader.withMeta(snap.model, untyped.metaInformation), snap.metaInformation)
    assertEquals(twice.root.descendants.count(_.element.tag == SnapMetaHeader.Key), 1)
    assertEquals(SnapMetaHeader.of(twice).map(_.variables), Some(snap.metaInformation.variables))
  }

  test("XML without meta information stays as it is; every project variable is then the program's, typed by its values") {
    val xml = """<project name="p" app="Snap! 10" version="2"><scenes select="1"><scene name="p"><stage name="Stage"><sprites select="1"><sprite name="S"><scripts><script><block s="receiveGo"/><block s="doSetVar"><l>n</l><l>3</l></block><block s="doSetVar"><l>flag</l><l><bool>true</bool></l></block><block s="doSetVar"><l>mixed</l><l>1</l></block><block s="doSetVar"><l>mixed</l><l><bool>true</bool></l></block><block s="doSetVar"><l>m</l><block s="reportVariadicSum"><list><block var="n"/><l>1</l></list></block></block><block s="forward"><block var="m"/></block></script></scripts></sprite></sprites></stage><variables><variable name="n"><l>0</l></variable><variable name="flag"><l>0</l></variable><variable name="m"><l>0</l></variable><variable name="mixed"><l>0</l></variable></variables></scene></scenes></project>"""
    val state = ProgrammingStateSnapScalaModel.fromRaw(xml, KnownDependencies.libraries)
    assertEquals(ProgrammingStateSnapScalaModel.fromRaw(xml).toSnapXml, xml)
    assertEquals(SnapMetaHeader.of(document(state.toSnapXml)).map(_.availableDependencies), Some(KnownDependencies.libraries),
      "the libraries it is read with are written into its header")
    assertEquals(state.metaInformation.variables, Map.empty)
    val text = state.toPythonState.toString
    // n and m only hold numbers, a float as in Snap; flag only a truth value (its saved 0 is never read); mixed holds
    // both, so it stays untyped.
    Seq("n: float", "m: float", "flag: bool", "mixed: Any").foreach(line => assert(text.linesIterator.exists(_.startsWith(line)), s"$line in\n$text"))
    assert(!text.contains("    n: "), text)
    assertEquals(drawing(state), List(4.0))
  }

  test("an unreadable entry is no meta information") {
    assertEquals(SnapMetaHeader.read("{not json"), None)
    val snap = ProgrammingStateSnapScalaModel.of(python.toBeExpression)
    val damaged = snap.toSnapXml.replaceAll("<metaInformation>.*?</metaInformation>", "<metaInformation>{not json</metaInformation>")
    assertEquals(ProgrammingStateSnapScalaModel.fromRaw(damaged, KnownDependencies.libraries).metaInformation.variables, Map.empty)
  }

  test("legacy Snap states' type headers become their meta information") {
    val legacy = """<project name="p" app="Snap! 10" version="2"><scenes select="1"><scene name="p"><headers><variables>global size: int&#xD;count: int&#xD;global label</variables></headers><blocks><block-definition s="step %times" type="reporter" category="other"><header>def step(times: int) -&gt; int:
    k: int</header><inputs><input type="%n"></input></inputs></block-definition></blocks><stage name="Stage"><sprites select="1"><sprite name="S"><scripts/></sprite></sprites></stage></scene></scenes></project>"""
    assertEquals(SnapLegacyHeaders.metaInformation(document(legacy), Set(KnownDependencies.turtle)), SnapStateMetaInformation(Set(KnownDependencies.turtle),
      Map("size" -> VariableConfig(name("size"), BeDataType.Int, VariablePosition.Program),
        "count" -> VariableConfig(name("count"), BeDataType.Int, VariablePosition.LocalOf(name("main"))),
        "label" -> VariableConfig(name("label"), BeDataType.AnyType, VariablePosition.Program)),
      Map("step" -> FunctionConfig(Map("times" -> BeDataType.Int), Some(BeDataType.Int), Map("k" -> BeDataType.Int)))))
    // The codec reads a state of that schema with them.
    val saved = s"""{"$$type":"SnapModel","value":{"model":${upickle.default.write(document(legacy))},"usesDependencies":["Turtle"]}}"""
    ProgrammingState.serializer.deserialize(saved) match {
      case state: ProgrammingStateSnapScalaModel => assertEquals(state.metaInformation.variables("count").position, VariablePosition.LocalOf(name("main")))
      case other => fail(s"expected a Snap state, read $other")
    }
  }
}

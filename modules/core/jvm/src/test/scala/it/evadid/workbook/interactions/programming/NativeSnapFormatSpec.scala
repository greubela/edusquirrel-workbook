package it.evadid.workbook.interactions.programming

import it.evadid.vm.conversion.dependencies.KnownDependencies

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.vm.analysis.ProgramAnalysis
import it.evadid.vm.conversion.snapexpression.SnapCustomBlockRules
import it.evadid.vm.conversion.snapmodelxml.SnapModelToXml.*
import it.evadid.workbook.interactions.programming.state.*
import it.evadid.workbook.interactions.programming.state.snap.{SnapGeneratedImages, SnapScalaModel}
import it.evadid.workbook.interactions.programming.state.snap.SnapScalaModel.*
import it.evadid.workbook.interactions.programming.state.snap.SnapVocabulary.*
import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}
import munit.FunSuite
import upickle.default.{read, write}
import it.evadid.vm.code.errors.ProgrammingConversionException
import scala.jdk.CollectionConverters
import scala.util.Try

/** Projects saved by the bundled TurtleStitch editor read losslessly into the typed Snap model, every
  * attribute of a closed vocabulary has its typed value, and what our writer produces means the same
  * program after native Snap has loaded and saved it. See [[NativeSnapFixtures]] for regeneration.
  */
class NativeSnapFormatSpec extends FunSuite {
  /** XML files of a directory by file name, each read once and parsed once for the whole suite. */
  private def projects(directory: Path): Map[String, (String, ProgrammingStateSnapStructured)] = {
    val files = Files.list(directory)
    val names = try CollectionConverters.IteratorHasAsScala(files.iterator()).asScala
      .map(_.getFileName.toString).filter(_.endsWith(".xml")).toVector finally files.close()
    names.map { name =>
      val xml = Files.readString(directory.resolve(name), StandardCharsets.UTF_8)
      name -> (xml, ProgrammingStateSnapStructured.fromRaw(xml, KnownDependencies.libraries))
    }.toMap
  }

  private lazy val native = projects(NativeSnapFixtures.directory)
  private lazy val published = projects(NativeSnapFixtures.embroideryProjects)

  private def nativeState(name: String): ProgrammingStateSnapStructured = native(name)._2

  private def model(name: String): Document = nativeState(name).model

  private def nodes(document: Document): Vector[SnapElement] = document.root +: document.root.descendants

  private def python(state: ProgrammingState): String = state.toPythonState.toString

  test("native exports and published projects read losslessly, and the history codec drops only generated images") {
    assert(published.nonEmpty, "The published Snap project fixtures must be present.")
    val sources = native.toVector.map((name, project) => (name, project, true)) ++
      published.toVector.map((name, project) => (s"published $name", project, false))
    sources.foreach { case (name, (xml, state), savedNatively) =>
      val document = state.model
      assertEquals(document.toXml, xml, s"$name: the model writes back exactly what was saved")
      assertEquals(read[Document](write(document)), document, name)
      assertEquals(read[ProgrammingStateSnapStructured](write(state)).model.toXml,
        SnapGeneratedImages.remove(xml), name)
      assert(document.project.exists(_.scenes.nonEmpty), name)
      if savedNatively then assert(document.project.exists(_.app.exists(_.startsWith("Snap!"))), s"$name: saved by the bundled editor")
    }
  }

  NativeSnapFixtures.all.foreach { name =>
    test(s"$name: every native element has a typed node and every closed-vocabulary attribute a typed value") {
      val document = model(name)
      assertEquals(nodes(document).collect { case e: Extension => e.element.tag }.distinct, Vector.empty[String])

      def readable[A](present: SnapElement => Boolean, typed: SnapElement => Option[A], label: String): Unit =
        nodes(document).filter(present).foreach(node => assert(typed(node).nonEmpty, s"$label of ${node.element.tag}: ${node.element.attributes}"))

      def has(attribute: String)(node: SnapElement) = node.element.attribute(attribute).nonEmpty

      readable(n => n.isInstanceOf[Sprite] && has("pen")(n), { case s: Sprite => s.penPoint; case _ => None }, "pen")
      readable(n => n.isInstanceOf[Sprite] && has("rotation")(n), { case s: Sprite => s.rotationStyle; case _ => None }, "rotation")
      readable(n => n.isInstanceOf[Sprite] && has("color")(n), { case s: Sprite => s.color; case _ => None }, "sprite color")
      readable(n => n.isInstanceOf[Stage] && has("lines")(n), { case s: Stage => s.lineEnds; case _ => None }, "lines")
      readable(n => n.isInstanceOf[Stage] && has("color")(n), { case s: Stage => s.color; case _ => None }, "stage color")
      readable(_.isInstanceOf[Scene], { case s: Scene => s.colorModel; case _ => None }, "colormodel")
      readable(n => n.isInstanceOf[BlockDefinition], { case d: BlockDefinition => d.blockType; case _ => None }, "type")
      readable(n => n.isInstanceOf[BlockDefinition], { case d: BlockDefinition => d.category; case _ => None }, "category")
      readable(n => n.isInstanceOf[Watcher] && has("style")(n), { case w: Watcher => w.style; case _ => None }, "style")
      List("x", "y", "heading", "scale", "volume", "pan").foreach(attribute =>
        readable(n => n.isInstanceOf[Sprite] && has(attribute)(n), n => n.element.number(attribute), attribute))
    }
  }

  test("our writer's programs mean the same program after the native editor saved them") {
    NativeSnapFixtures.programs.foreach { (name, program) =>
      val ours = program.toSnapStructured
      val (xml, saved) = native(s"$name.xml")
      assertEquals(python(saved), python(ours), name)
      assertEquals(SnapCustomBlockRules.obsoleteCalls(xml), Nil, s"$name: every call resolves natively")
    }
  }

  test("the native editor keeps the meta information header, so types at function boundaries and of variables survive it") {
    val java = nativeState("java-types.xml").toJavaState.toString
    Seq("int count = 3;", "double size = 2.5;", "static int twice(int n)", "static void koch(double laenge, int tiefe)")
      .foreach(signature => assert(java.contains(signature), s"$signature after the native editor saved it:\n$java"))
    val locals = python(nativeState("py-local-types.xml"))
    Seq("def spiral(size: int, turns: int):", "    step: int = size * 2", "    done: bool = False", "    for k in range(turns):")
      .foreach(line => assert(locals.contains(line), s"$line after the native editor saved it:\n$locals"))
  }

  test("every native export draws the same turtle commands through its Python conversion") {
    def commands(state: ProgrammingState) =
      ProgramAnalysis.of(state).turtle.map(_.commands)

    native.foreach { case (name, (_, state)) =>
      val analysis = ProgramAnalysis.of(state)
      analysis.python.foreach { code =>
        assertEquals(commands(ProgrammingState.fromRaw(code, Python, KnownDependencies.libraries)), analysis.turtle.map(_.commands), s"$name via Python:\n$code")
      }
    }
  }

  test("published projects mean the same program before and after the native editor saved them") {
    published.foreach { case (name, (_, original)) =>
      val before = Try(python(original)).toEither
      val after = Try(python(nativeState(name))).toEither
      before match {
        case Right(source) => assertEquals(after, Right(source), name)
        case Left(error: ProgrammingConversionException) =>
          assert(error.getMessage.contains("Unsupported Snap blocks"), error.getMessage)
          assertEquals(after.left.map(_.getMessage), Left(error.getMessage), name)
        case Left(error) => throw error
      }
    }
  }

  test("the editor's wider vocabulary reads into typed values") {
    val document = model("features.xml")
    val scene = nodes(document).collectFirst { case s: Scene => s }.get
    assert(scene.unifiedPalette)
    assertEquals(scene.colorModel, Some(ColorModel.Hsv))
    val stage = scene.stage.get
    assertEquals(stage.lineEnds, Some(LineEnds.Flat))
    assertEquals(stage.sprites.map(s => (s.name.get, s.penPoint, s.rotationStyle, s.draggable)), Vector(
      ("Sprite", Some(PenPoint.Center), Some(RotationStyle.LeftRight), Some(false)),
      ("Helper", Some(PenPoint.Tip), Some(RotationStyle.DontRotate), Some(true))))
    val definitions = nodes(document).collect { case d: BlockDefinition => d }
    assertEquals(definitions.map(d => (d.spec.get, d.blockType, d.category, d.isRuleHat)), Vector(
      ("double %n", Some(BlockType.Reporter), Some(BlockCategory.Operators), false),
      ("is big %x", Some(BlockType.Predicate), Some(BlockCategory.Other), false),
      ("when ready", Some(BlockType.Hat), Some(BlockCategory.Control), true),
      ("stitch twice", Some(BlockType.Command), Some(BlockCategory.Embroidery), false)))
    assertEquals(definitions(1).inputs.map(input => (input.inputType, input.readonly)), Vector((Some("%s"), Some(true))))
    val lists = nodes(document).collect { case l: ListValue => l }
    assert(lists.exists(l => l.linked && l.isAtomic && l.atomicCsv.contains("head,tail")))
    assert(lists.exists(l => !l.isAtomic && l.items.size == 3))
    assertEquals(stage.watchers.map(w => (w.variable, w.style)), Vector((Some("score"), Some(WatcherStyle.Normal))))
    assertEquals(nodes(document).collect { case c: Comment => (c.text, c.collapsed) }, Vector(("A note", Some(false))))
  }

  test("definitions saved in a sprite are sprite-local, and the Python writer does not claim them") {
    val (xml, _) = native("features.xml")
    assertEquals(SnapCustomBlockRules.globalDefinitions(xml).map(_.spec), List("double %n", "is big %x", "when ready"))
    val local = SnapCustomBlockRules.localDefinitions(xml)
    assertEquals(local.map(block => (block.spec, block.isGlobal, block.category)), List(("stitch twice", false, BlockCategory.Embroidery)))
    assert(local.head.pythonIncompatibility.exists(_.contains("sprite-local")), local.head.pythonIncompatibility.toString)
    assertEquals(SnapCustomBlockRules.BuiltInCategories.last, "embroidery", "TurtleStitch's own category is built in")
  }
}

# Full Snap project model in shared core

`ProgrammingStateSnapStructured` represents the complete **saved Snap project**, independently of the smaller executable Turtle subset, together with its [meta information](programming-state-meta-information.md), kept in the project's scene header. XML enters through `ProgrammingState.fromRaw(xml, SnapLanguage)` (or `ProgrammingStateSnapStructured.fromRaw`) in [ProgrammingState.scala](../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/programming/state/ProgrammingState.scala) and leaves through `projectXml` (`toSnapXml` from any state).

[SnapScalaModel.scala](../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/programming/state/snap/SnapScalaModel.scala)
models the bundled Snap/TurtleStitch serializer vocabulary as immutable persistence data: no Morphic objects, script
execution or expanded cyclic references. Each node has one authoritative `Element` (ordered attributes and children);
typed accessors read it without inventing defaults (`Option` for absent values) or overwriting unrecognized values, and
`Extension` keeps unknown or version-specific elements, so new native fields survive before accessors exist.

## Closed vocabularies

Where the bundled serializer (`turtlestitchsrc/store.js`) writes a fixed set of values, the accessor is typed by
[SnapVocabulary.scala](../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/programming/state/snap/SnapVocabulary.scala):
`PenPoint`, `RotationStyle`, `LineEnds`, `ColorModel`, `BlockType`, `WatcherStyle` and `BlockCategory`
(Snap's built-ins, TurtleStitch's `embroidery`, or `Custom(name)` for a `<palette>` category; names are
case-sensitive). Flags written only in one spelling are booleans (`Scene.unifiedPalette`, `BlockDefinition.isRuleHat`,
`CustomBlock.isLocal`, `ListValue.isAtomic`). An absent or unrecognized value reads as `None`; the raw attribute stays
in the element. Slot types (`%n`, `%mult%s`, …) and a watcher's owner name remain strings.

## Conversion and editing

```scala
import it.evadid.workbook.interactions.programming.state.*
import it.evadid.core.datastructures.language.AppLanguage.SnapLanguage
import it.evadid.workbook.interactions.programming.state.snap.SnapScalaModel.*

val typed = ProgrammingStateSnapStructured.fromRaw(
  "<project name='Example'><scenes><scene><stage><sprites>" +
    "<sprite name='Turtle' x='0'><scripts/></sprite>" +
    "</sprites></stage></scene></scenes></project>"
)
val sprites: Vector[Sprite] = typed.model.project.get.scenes.head.stage.get.sprites
val x: Option[Double] = sprites.head.x

val changed = typed.copy(model = typed.model.transform {
  case sprite: Sprite if sprite.name.contains("Turtle") =>
    sprite.withAttribute("x", "12.5")
  case node => node
})
val savedXml: String = changed.toSnapXml
```

`transform` visits children before parents and keeps all other nodes, assets and extension content. Trees can also be
built directly (`Document(Vector(Project(Element("project", selfClosing = true))))`); attribute edits take decoded
values and escape them.

Malformed input is an error, never an incomplete project: `ProgrammingStateConverter.snapDocument` returns it, `fromRaw` throws it. The reader ([`SnapSource`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/snapcode/SnapSource.scala), [`SnapDocumentStep`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/snapcode/SnapDocumentStep.scala)) is shared Scala, with no browser DOM or XML-library dependency. Input limits are 64 MiB, one million nodes and 256 levels of nesting. DOCTYPE declarations and unknown DTD entities remain opaque: the reader never fetches external resources or expands entities.

## Round-trip contract

- XML → model → XML keeps content, order, references, assets, unknown metadata and opaque native data; the document
  codecs keep the whole tree. Entities read decoded, never recursively. Formatting identity is **not** a contract (the
  reader happens to keep spelling and whitespace), but whitespace inside text, literals and CSV is.
- The `ProgrammingStateSnapStructured` codec leaves generated thumbnails and pen trails out of histories; authored
  costumes, sounds and opaque data stay.
- Conversion to Python or Java uses the checked executable subset and may reject valid native Snap programs.

## Checks

```sh
sbt 'coreJVM/testOnly *ProgrammingStateSnapStructuredSpec *NativeSnapFormatSpec'
sbt 'client/testOnly *EvaEditorSpec *SnapCodeEditorSyncSpec'
```

Shared tests cover full and single-stage legacy projects, block libraries, media modules, immutable edits, malformed
input and serialization on both platforms. `NativeSnapFormatSpec` reads projects saved by the bundled TurtleStitch
editor itself (`modules/core/jvm/src/test/resources/snap-native/`: the published embroidery projects, our writer's
output for Python and Java programs, the editor's wider vocabulary): each must read losslessly, leave no element
unclassified, type every closed-vocabulary attribute and, for our programs, mean the same program after the editor
saved it. `NativeSnapFixtures` documents regeneration with `tools/dev/generate-native-snap-fixtures.mjs`, which uses
our editor's extra primitives (`SnapExtraPrimitives`).

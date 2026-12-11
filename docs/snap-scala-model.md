# Full Snap project model in shared core

`ProgrammingStateSnapStructured` represents the complete **saved Snap project**, independently of the smaller executable Turtle subset, together with its [meta information](programming-state-meta-information.md), kept in the project's scene header. XML enters through `ProgrammingState.fromRaw(xml, SnapLanguage)` (or `ProgrammingStateSnapStructured.fromRaw`) in [ProgrammingState.scala](../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/programming/state/ProgrammingState.scala) and leaves through `projectXml` (`toSnapXml` from any state).

All project node types live in
[SnapScalaModel.scala](../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/programming/state/snap/SnapScalaModel.scala).
They model the bundled Snap/TurtleStitch serializer vocabulary as immutable data.
This is a persistence model: it does not create Morphic objects, execute scripts
or expand cyclic references.

Each Snap node has one authoritative `Element` containing ordered attributes and child nodes. Its typed accessors expose numbers, booleans, geometry, scripts and other domain values. Optional accessors distinguish absent values from explicit values; they do not invent defaults or overwrite unrecognized attribute values. `Extension` retains unknown/version-specific elements and dynamic code-mapping tags. New native Snap fields therefore survive before Scala-specific accessors are added.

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

`transform` visits nodes from children to parents. Copies preserve the other nodes, assets, identities and extension content. To author a tree directly, construct typed nodes around `Element`, for example `Project(Element("project", selfClosing = true))` and `Document(Vector(project))`. Attribute edits accept decoded values and escape them for XML.

Malformed input is an error, never an incomplete project: `ProgrammingStateConverter.snapDocument` returns it, `fromRaw` throws it. The reader ([`SnapSource`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/snapcode/SnapSource.scala), [`SnapDocumentStep`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/snapcode/SnapDocumentStep.scala)) is shared Scala, with no browser DOM or XML-library dependency. Input limits are 64 MiB, one million nodes and 256 levels of nesting. DOCTYPE declarations and unknown DTD entities remain opaque: the reader never fetches external resources or expands entities.

## Round-trip contract

XML → typed model → XML preserves project content, ordering, references, assets
and unknown metadata. Numeric and predefined XML entities expose decoded values
without recursively decoding escaped text. Opaque native data remains intact.

Formatting identity is **not a required contract**. The current reader also retains source spelling and whitespace, but callers should depend on preservation of content and metadata. Whitespace inside text, literals and CSV can carry meaning and must remain intact.

- Document/node codecs retain the complete XML tree.
- The `ProgrammingStateSnapStructured` codec excludes generated thumbnails and pen trails from JSON/MessagePack history. Authored costumes, sounds and opaque data remain.
- XML → model conversion remains lossless. Python/Java conversion uses the checked executable subset and may reject valid native Snap programs.
- Opaque legacy floating data is retained. Schema changes remove saved answers (no migration readers).

## Checks

```sh
sbt 'coreJVM/testOnly *ProgrammingStateSnapStructuredSpec *NativeSnapFormatSpec'
sbt 'coreJVM/testOnly *ProgrammingStateSnapStructuredSpec'
sbt 'client/testOnly *EvaEditorSpec *SnapCodeEditorSyncSpec'
```

Shared tests cover full and single-stage legacy projects, block libraries, media modules, immutable edits, malformed
input and serialization on both platforms. `NativeSnapFormatSpec` reads projects saved by the bundled TurtleStitch
editor itself (`modules/core/jvm/src/test/resources/snap-native/`: the published embroidery projects, our writer's
output for Python and Java programs, the editor's wider vocabulary): each must read losslessly, leave no element
unclassified, type every closed-vocabulary attribute and, for our programs, mean the same program after the editor
saved it. `NativeSnapFixtures` documents regeneration with `tools/dev/generate-native-snap-fixtures.mjs`, which uses
our editor's extra primitives (`SnapExtraPrimitives`).

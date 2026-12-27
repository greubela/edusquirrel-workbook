# QR creation interaction

`CreateQrCodeInteraction` follows the [interaction architecture](workbook-interaction-architecture.md) (its renderer is
the example there): a card shows the saved symbol, requirement feedback and a button opening the fullscreen
`QrCodeEditor`, which regenerates a scannable SVG as the learner types. The test workbook holds a sample requiring at
least 32 payload bytes.

```scala
import it.evadid.workbook.interactions.qr.*

CreateQrCodeInteraction(
  elementId = ElementId("summary-create-qr"),
  requirements = QrCodeRequirements(minBytes = 32),
  initialCode = QrCode.fromText("")
)
```

Requirements may also fix a maximum byte count, a version, a mask and a minimum correction level. `evaluate` returns the
individual criteria, `isSatisfiedBy` and the interaction's `isPassed` the aggregate. The interaction renders this
feedback itself; it is not attached to `gradingElements` ([grading](workbook-interaction-architecture.md#grading-and-scaffolding)).

## Shared model

[`it.evadid.workbook.interactions.qr`](../../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/qr/QrCode.scala)
implements ISO/IEC 18004 QR Model 2 byte mode, versions 1–40 and correction levels L/M/Q/H, without a runtime QR
library; other modes, Micro QR and structured append are out of scope.

- Persistence stores payload and configuration, not module matrices; serialization rejects invalid configurations and
  oversized payloads. Equality covers bytes and resolved configuration.
- Encoding chooses version and mask automatically or keeps an explicit configuration. Text is UTF-8 with an ECI marker;
  byte requirements count the payload only, without headers or correction data.
- `QrCode.regions` / `regionAt(x, y)` give each module's purpose independently of mask and styling (header bits tracked
  through interleaving); the mask covers all non-function modules rather than an area of its own.

## Editor

Version and mask selectors default to automatic; feedback always shows the resolved ones. An oversized draft shows an
error and hides the stale preview but never replaces the last valid saved value, which reopening restores. The SVG keeps
the four-module quiet zone. Region colours are tokens in `homepage/css/generic/colors.css`, shared by SVG paths and
legend swatches (structure, mask/correction metadata, headers, payload/padding, parity); keep them dark on the light
background so codes stay scannable, or use the common dark token for a monochrome display. Labels are in the basic
language maps.

## Verification

`tools/dev/generate-qr-fixtures.py` generates the fixtures with test-only python-qrcode 8.2 and qrcodegen 1.8.0:
complete matrix checksums for every version/correction combination, full-capacity payloads at the length-field
boundaries (versions 1, 9/10, 26/27, 40) and UTF-8 automatic-mask examples. Tests also check that region styling covers
the symbol and the rendered result still decodes.

```sh
sbt 'coreJVM/testOnly *QrCodeSpec'
sbt 'client/testOnly *QrCode*Spec *WorkbookDefinitionsSpec'
```

The reference is exercise 1 of [LucasQR, Zusammenfassung](https://evadid.it/LucasQR/#zusammenfassung); exact parity
with that page has not been verified.

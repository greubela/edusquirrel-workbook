# EV3 robot workbook with Pybricks: discovery and concept

Status: phase 0 (discovery and concept, no product code). Branch `Roberta`.
Owner: Stephan. Target: a Roberta/Girls'Day workshop with ten LEGO MINDSTORMS
Education EV3 sets running the Pybricks firmware.

Learners program the robot in the regular Eva editor with a Roberta-filtered
Snap palette. The browser runs the program only as a simulation with a graphical
representation; Python and Java remain the usual alternative views of the same
`ProgrammingState`. Before a program is transferred to a brick, it is converted
to Pybricks MicroPython, compiled and checked again. The same checks are meant
to run during editing as scaffolding.

## Status (2026-12-09)

Phase 0, revised. After this concept was first written (2026-11-09) `main`
rebuilt the programming pipeline. `Roberta` was merged with `main` on
2026-12-09 and the architecture sections were rewritten against it; read
[programming conversions](programming-conversions.md),
[programming exercises](programming-exercises.md) and
[program analysis and execution](program-analysis-and-execution.md) first.

- **Decided (Stephan, 2026-12-09):** the robot is a library of its own, the
  Roberta library (D12).
- **Settled on `main`:** calls with a receiver and qualified library calls
  (`BeFunctionCall.target`), turtle as a library with its own import. The
  earlier alignment points "catalog kinds" and "dotted calls" are replaced by
  "Shared code that has to grow".
- **Not started:** product code. The library model below is a proposal that is
  reviewed with the first pull request.

## Decisions

| Id | Decision | Reason |
| --- | --- | --- |
| D1 | The host is the unified `ProgrammingExercise` in the Eva editor with its Snap, Python, Java and Blocks tabs, not a separate Blockly app. The Roberta block set is no palette preset: it follows from a `ProgrammingEditorConfig` that names the Roberta library and the permitted commands. | One programming surface for all workbooks; palettes derive from dependencies on `main`. The earlier Blockly plan (August 2026 hand-over in `Arbeit Uni\Roberta\Codes Work`) is superseded. |
| D2 | Generated code targets the public Pybricks Python API only. The official block editor module `pybricks-blocks` is proprietary and is never copied, decompiled or bypassed. | License boundary. Firmware, API, `pybricksdev`, `pybricks-code` and `mpy-cross` are MIT. |
| D3 | Hardware facts (motor ports and directions, wheel diameter, axle track, sensor ports) live in a typed hardware profile owned by the workbook content, never in block defaults or saved answers. | Ten builds may differ; the generator and the simulation read the same profile. |
| D4 | Phase 1 ships motor-level motion (degrees, rotations) plus display, light, sound, wait and console blocks. Distance/turn blocks in cm and degrees follow once wheel diameter and axle track are measured. | No assumed geometry; the connection test from the Roberta folder is the first reproducible target program. |
| D5 | Simulation follows the split on `main`. Static: the bounded `BeProgramInterpreter` records the robot's calls as typed commands with virtual time; timeline and robot path are drawn from them. Dynamic (Run, console): the written Pybricks Python runs in the Pyodide worker against a stub `pybricks` package that logs calls. Sensor reads take their values from a scenario in both. | Drawings are always static and console runs always dynamic on `main`; no client component executes a program to draw. |
| D6 | Transfer to the brick is a later phase and runs in the browser over WebUSB with the open Pybricks protocol, compiled with the `@pybricks/mpy-cross-v6` WASM compiler. Until then the workbook exports `main.py` for the institute's `pybricksdev` setup. | `pybricks-code` shows the whole chain is open; the thin protocol client is about 200 lines. |
| D7 | Java is one more written form of the same `BeExpression`: the Roberta library adds generated Java classes, as `JavaTurtleLibrary` does for turtle. There is no Java runtime; the brick receives Python. | Pybricks has no Java runtime; "no duplicated behavior" (EvaStructure). |
| D8 | Language switching is a requirement. Block labels, palette tab names and panel texts come from Snap translation dictionaries and language maps; German and English are mandatory, other languages fall back to English. No learner-visible text is hard-coded. | The workbook switches languages at runtime; the embroidery blocks already follow this pattern. |
| D9 | The learner's Python is real Pybricks code: a header (imports and device setup from the hardware profile) followed by calls such as `robot.straight(200)` and `ev3.screen.print("Hallo")`. The header is the Roberta library's Python definition, added by the writer. No helper-function layer. The same file is simulated, exported and transferred, and it runs unchanged in Pybricks Code. | Downloaded Python must run 1:1 in another IDE with its own imports (André, 2026-11-09). |
| D10 | Robot commands are library functions of their own, with their own intrinsic, spellings and Snap blocks. No turtle operation is reused, not even waiting; `TurtleFunctionality` and `TurtleIntrinsics` stay as they are. | Commands that look alike in different contexts map to different APIs and imports; sharing them breaks the 1:1 Python goal (André, 2026-11-09). |
| D11 | `BeExpression` is the single source of truth. Every conversion runs through the three converters of `ProgrammingStateConverter`; what a language cannot hold becomes an unsupported part or an explicit writing pattern with a warning, never a silent loss. No language-to-language converter and no side channel is added. | Hard rule in `AGENTS.md` on `main`. |
| D12 | The robot API is the Roberta library: a registered `BeDependency`, built like the turtle library. | Decision Stephan, 2026-12-09, after André's note that turtle and robot are the same problem (November 2026). |

## Discovery results

### Pybricks on EV3

- The new embedded EV3 firmware appeared with Pybricks 4.0.0b1 (2025-11-25);
  4.1.0 reached the stable channel on 2026-10-12 and 4.1.3 is current
  (2026-11-06). The legacy pages at pybricks.com still describe the ev3dev-based
  2.0 and are outdated for 4.x. The workshop firmware version must be pinned and
  verified on the institute bricks; it must not float to "latest".
- Verified at the institute (August 2026, folder `Arbeit Uni\Roberta`): LEGO
  firmware 1.10E recovery; Pybricks 4.0.1 flashed and run with `pybricksdev`
  2.3.2 over USB; Pybricks 4.1.0b3 installed through the beta web site, which
  recognizes the brick over USB. `pybricksdev` 2.3.2 cannot flash 4.1 images
  (firmware metadata 3.0.0). Reference program:
  `Roberta\programme\01_verbindungstest\main.py` (display, status light,
  battery voltage, console output, `wait`).
- API surface for the block set (docs.pybricks.com, "latest"):

| Device | Import | Calls used by the block set |
| --- | --- | --- |
| Brick | `from pybricks.hubs import EV3Brick` | `ev3.screen.print(*args)`, `ev3.screen.clear()`, `ev3.light.on(Color.X)`, `ev3.light.off()`, `ev3.speaker.beep(frequency, duration_ms)`, `ev3.buttons.pressed()`, `ev3.battery.voltage()` |
| Motor | `from pybricks.ev3devices import Motor` | `Motor(Port.B, positive_direction=Direction.CLOCKWISE)`, `run(speed_deg_s)`, `run_angle(speed, angle_deg)`, `run_time(speed, time_ms)`, `stop()`, `brake()`, `hold()`, `angle()` |
| Drive base | `from pybricks.robotics import DriveBase` | `DriveBase(left, right, wheel_diameter_mm, axle_track_mm)`, `straight(distance_mm)`, `turn(angle_deg)` (positive = right), `drive(speed_mm_s, turn_rate)`, `stop()`, `settings(...)` |
| Sensors | `from pybricks.ev3devices import TouchSensor, ColorSensor, UltrasonicSensor, GyroSensor` | `pressed()`, `color()`, `reflection()`, `ambient()`, `distance()` in mm, `angle()` |
| Parameters, tools | `from pybricks.parameters import Port, Color, Direction, Stop`; `from pybricks.tools import wait` | `Port.A..D`, `Port.S1..S4`, `Color.RED` etc., `wait(time_ms)` |

  The docs write sensor reads with `await`; without `run_task` they behave as
  plain calls, which is what the generator emits.

### pybricks-code (MIT, commit ea9af98d, 2026-04-02)

Analysis of the public repository, read only:

- Compilation happens in the browser with `@pybricks/mpy-cross-v6`
  (`compile(fileName, source, options, wasmUrl)`). `src/mpy/sagas.ts` packs each
  module as `u32 LE size + module name + NUL + .mpy bytes` ("MultiMpy6"). The
  format is chosen from the hub capability flag `UserProgramMultiMpy6`.
- The EV3 is connected with **WebUSB** (`navigator.usb`, interface class
  `0xFF/0xC5/0xF5`), not WebSerial. `src/usb/sagas.ts` opens the device, reads
  firmware version, name and capabilities (`maxWriteSize`, flags,
  `maxUserProgramSize`, slots) with control transfers, then exchanges messages on
  bulk endpoints: OUT `[0x01, subscribe]` / `[0x02, command...]`, IN
  `[0x01, u32 status]` / `[0x02, event...]`.
- Commands (`src/ble-pybricks-service/protocol.ts`, pure functions):
  `StopUserProgram=0`, `StartUserProgram=1 [slot]`, `WriteUserProgramMeta=3
  [u32 size]`, `WriteUserRam=4 [u32 offset, data]`, `WriteStdin=6`. Run
  sequence: meta(0), RAM chunks of `maxWriteSize - 5`, meta(size), start(slot).
  Stdout arrives as event `WriteStdout=1`; status reports carry the
  "program running" bit.
- No proprietary module, license check or premium gate exists in the public
  code; all `@pybricks/*` packages resolve from the public npm registry.
  Orchestration is redux-saga; the protocol encoders/decoders are reusable
  as-is.
- Constraints for us: Chromium browsers over HTTPS only; Windows may need a
  WinUSB binding for the interface; commands wait up to one second for the
  USB response; the profile version (1.5.0 at that commit) changes command
  details, so the client must branch on the reported software revision.

### Workbook architecture hooks

| Concern | Contract on `main` | What the Roberta library adds |
| --- | --- | --- |
| Library | A `BeDependency` holds a library's classes, functions and its definitions per language; [KnownDependencies.scala](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/dependencies/KnownDependencies.scala) registers it under a persisted name. A `BeIntrinsic` identifies its semantics, a `BeModule` owns its typed calls | A registered Roberta library with its device classes, its own intrinsic and a module with a typed robot command |
| Spellings | One theme per library in `vm.conversion.intrinsics` ([TurtleIntrinsics.scala](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/intrinsics/TurtleIntrinsics.scala)): the binder reads calls by name, the writers write them | A Roberta theme: Python paths such as `robot.straight` and `ev3.screen.print`, Java names, Snap selectors |
| Python and Java text | Writers add a required dependency's definition (`import turtle`, the generated `Turtle` class of `JavaTurtleLibrary`); reading masks a definition only when it matches exactly | Python definition: imports and device setup from the hardware profile. Java definition: generated classes with the same static methods |
| Snap blocks | [SnapTurtleCatalog.scala](../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/programming/state/snap/SnapTurtleCatalog.scala) maps selectors, names and input kinds; `SnapExtraPrimitives` injects the blocks vanilla Snap lacks; `SnapControlFlow` and `SnapExpressionSupport` decide what has a block | Robot blocks as injected primitives in a category of their own; sensors as predicate and reporter blocks |
| Palette and permissions | `ProgrammingEditorConfig` (`allowedDependencies`, `allowedCommands`, `allowedStructures`, `maxCommandUsage`); `ProgrammingPermissionsGrader` checks the parsed program | A configuration that names the Roberta library; no new palette type |
| Static analysis | `ProgramAnalysis.of` runs the bounded `BeProgramInterpreter`, which records library calls as `ModuleCommand`s; drawings read the turtle run | A robot run beside the turtle run: recorded robot commands, virtual time, sensor values from a scenario |
| Dynamic run | `ProgramTraceAnnotator` runs the program's Python form in the Pyodide worker; `PythonConsoleProgram` wraps it with a stub `turtle` module that logs calls | A stub `pybricks` package, wrapped the same way |
| Block editor | The Blocks tab offers `BeBlockLibrary` templates parsed from Python | A Roberta template set, once every writer has the library |
| Block labels | Snap labels come from the dictionary files `resources/programs/20260212TurtleStitch/adjusted/lang-<code>.js`; live editors relabel with `reflectLanguage` and reapply exercise libraries | One dictionary entry per robot block and language; task and panel texts through `resources/languageMaps/eva/ev3workbook/` |
| Workbook wiring | `ProgrammingExercise` in a workbook factory under `modules/client/.../workbook/content/`, an entry page `homepage/<page>/index.html`, a language-map group | `ev3Workbook` page, factory and `ev3workbook` language group (DE, EN) |

Turtle workbooks keep their behavior. Where shared code names turtle directly
today, it is generalized in place (next section); no aliases are introduced.

## The Roberta library on the shared pipeline

The robot follows the turtle library's pattern end to end. It needs no new
converter, no new state and no side channel (D11).

### Model

Proposal: every device object of the hardware profile is a class of static
functions named like its Python variable, as `turtle` is a class of static
functions on `main`. The shared call path is the Pybricks call itself:

| Shared call | Python, written and read | Snap |
| --- | --- | --- |
| `robot.straight(distance)` | `robot.straight(200)` | injected command block |
| `ev3.screen.print(text)` | `ev3.screen.print("Hallo")` | injected command block |
| `touch.pressed()`, a Boolean | `touch.pressed()` | injected predicate block |
| `ultrasonic.distance()`, a number | `ultrasonic.distance()` | injected reporter block |
| `wait(time)` | `wait(500)` | injected command block |

Java gets generated classes with the same static methods (D7); their names are
fixed in phase 1.

Why static functions and not instance methods on `DriveBase` or `Motor`
objects, although `BeCallTarget.InstanceMethod` exists:

- `BeModule` defines a library as static functions called as
  `<name>.<function>(…)`. The interpreter, permissions and usage limits
  (`BeCallableReference`) work on that shape.
- Snap has no block for object methods and constructors; a block "drive
  200 mm" has no receiver slot.
- The Python text is real Pybricks code either way, because the objects exist
  in the header.

Cost: blocks cannot create a second `Motor` object. Python text that does so
is ordinary user code calling a library the program does not have; it is
reported as an unknown dependency, not simulated. Accepted for the workshop.

### Header and hardware profile

The header (imports and device setup) is the library's Python definition,
built from the hardware profile (D3, D9). Two properties of `main` matter:

- Writers add the definition of every dependency the program calls, and the
  reader masks a definition only when it matches exactly. An edited header
  stops binding and is reported, instead of being simulated with other ports.
- A registered library persists by its name, so saved answers hold no hardware
  facts.

Constructing a device on an empty port fails on the brick. The header may
therefore declare only devices the program uses, which suggests one dependency
per device group (brick, drive base, each sensor), each required only when
called. Builds that differ need a registered profile each (open questions 1
and 8).

### Shared code that has to grow

These places name turtle or console output directly today. Items 1 to 3 are
additions by pattern. Items 4 to 7 change shared behavior that every
programming exercise uses, so they are announced to the team before they are
merged (EvaStructure: announce structure changes).

1. `BeIntrinsic`, `BeModules` and `ModuleCommand` are closed enumerations: new
   cases for the Roberta library and its typed command.
2. `KnownDependencies`: a registry entry with a persisted name and membership
   in `libraries`.
3. `IntrinsicSpellings.themes`: the Roberta theme.
4. Snap projection. The call check in `SnapControlFlow` accepts a static
   library call only for turtle and console output ("object methods and
   constructors have no Snap block representation"). `isSupportedCondition`
   and `isSupportedValue` list the built-ins that have reporter blocks; a robot
   function with a result needs a case there, otherwise
   `while not touch.pressed():` has no Snap form.
   `SnapExpressionSupport.snapSelectorOf` resolves selectors for
   `BeIntrinsic.Turtle` only. All three should ask the library tables.
5. Block definitions. `ExtraBlockSpec` has no block kind and
   `SnapExtraPrimitives.inject` writes `type = "command"` for every injected
   block; sensor blocks need `predicate` and `reporter`.
   `Primitive.turtleCommand` is turtle-specific, so robot primitives get a
   catalog of their own (D10).
6. Interpreter and analysis. `BeProgramInterpreter` records
   `ModuleCommand.Turtle`, and a value it cannot compute in advance (a random
   number) ends the static run. Robot functions need recorded commands with
   virtual time and sensor results from a scenario; `ProgramAnalysis` needs a
   robot run beside `turtle`.
7. Dynamic run. `PythonConsoleProgram.wrap` installs the stub `turtle` module;
   the stub `pybricks` package is installed the same way.

## Simulation options

Robot Karol Online (karol.arrrg.de, MIT, React/Vite, Blockly) was evaluated as
the graphical simulation, as suggested in the team kickoff:

- World model: a grid with bricks, marks and walls; the robot steps one cell
  and turns by 90°. Conditions are `IstWand`, `IstZiegel`, `IstMarke` and the
  four compass directions. No distance, color/reflection or touch sensing.
- Inputs: Karol language, Blockly, a Python mode with an undocumented API, a
  Java mode. No library or `postMessage` API; the only external hook loads a
  quest JSON through the URL hash. UI and commands are German only.

Assessment: the grid model does not fit a differential-drive robot that moves
in centimeters, turns in degrees and reads analog sensors; adapting it would
replace its command model, sensors, language handling and embedding. Its quest
format (start world, target world, comparison) is a useful pattern for task
definitions.

Decision: the workbook gets its own simulation, in three layers on the static
analysis of `main` (D5):

1. Event timeline from the recorded robot commands (display lines, light,
   sound, motor calls) with virtual time, shown as a log beside the editor.
   Phase 2, no geometry needed. Console output keeps coming from the dynamic
   run.
2. Robot path: `straight`/`turn` and motor-pair moves are converted to
   `TurtleCommand`s for drawing only; `TurtlePathBuilder` and the SVG renderer
   draw the path on a top-down plan, with the robot as a marker. Needs wheel
   diameter and axle track.
3. Environment: obstacles and colored lines on the plan feed distance and
   reflection values back into the scenario; task targets compare the final
   pose or path, like `RecreateShapeGrader`. Later phase, after the workshop
   tasks are fixed.

Karol remains an option for separate grid-based activities, not for the EV3
simulation.

## Block set draft

Labels below are the German dictionary entries; the English spec text is the
key in every translation file, and the Snap selector plus the shared call path
are the contract. The device objects (`ev3`, `robot`, `motor_b`, `touch`,
`ultrasonic`, `color`) are declared in the header; a block that names a port
picks among the profile's devices.

| Tab | Block (German label) | Python (Pybricks API) |
| --- | --- | --- |
| Robot (phase 1) | Motor `%port` um `%n` Grad drehen (Geschwindigkeit `%n`) | `motor_b.run_angle(200, 90)` |
| Robot (phase 1) | Motor `%port` `%n` Umdrehungen drehen | `motor_b.run_angle(200, 2 * 360)` |
| Robot (phase 1) | Motor `%port` starten mit `%n` Grad/s · anhalten | `motor_b.run(200)` · `motor_b.stop()` |
| Robot (phase 2) | `%n` cm vorwärts fahren · `%n` Grad drehen · anhalten | `robot.straight(200)` · `robot.turn(90)` · `robot.stop()` |
| Sensors (predicate, reporters) | Taster gedrückt? · Abstand in mm · Farbe · reflektiertes Licht | `touch.pressed()` · `ultrasonic.distance()` · `color.color()` · `color.reflection()` |
| Output | zeige `%s` · Display löschen · Ton `%n` Hz für `%n` ms · Licht `%color` an · Licht aus · in Konsole schreiben `%s` | `ev3.screen.print(text)` · `ev3.screen.clear()` · `ev3.speaker.beep(440, 200)` · `ev3.light.on(Color.GREEN)` · `ev3.light.off()` · `print(text)` |
| Control | warte `%n` ms (own block, not turtle `doWait`) · wiederhole · wiederhole fortlaufend · wenn/sonst · warte bis | `wait(1000)` · `for _ in range(n)` · `while True` · `if/else` · `while not cond:` |

Units follow the API (mm, degrees, ms) so the Python needs no conversion, and
phase 1 labels use the same units. Port and color slots are Snap dropdown
menus whose values are written as the device object or `Color.GREEN`.

Written program shape (D9), from the connection test. The header is the
library's Python definition; the program itself sits in the entry function, as
in every Python program written on `main`:

```python
from pybricks.hubs import EV3Brick
from pybricks.parameters import Color
from pybricks.tools import wait

ev3 = EV3Brick()

def main():
    ev3.screen.print("Pybricks laeuft")
    ev3.light.on(Color.GREEN)
    print("Verbindung zum EV3 hergestellt.")
    wait(5000)
    ev3.light.off()

main()
```

Reading the file back goes through the ordinary Python route: the unchanged
header is recognized as the library, calls bind to it by name, and a call the
library does not define is reported as an unknown dependency instead of being
dropped.

## Verification chain before transfer

1. Conversion check on `BeExpression`: the conversion analysis
   (`ProgrammingStateConverter.conversionAnalysis`) and `ProgramAnalysis`
   report unsupported parts and unknown dependencies with their location;
   `ProgrammingPermissionsGrader` reports calls outside the exercise's
   permitted commands.
2. The dynamic run in the worker against the `pybricks` stub, which also
   catches Python errors.
3. Bytecode compilation with `@pybricks/mpy-cross-v6` and a size check against
   the brick's `maxUserProgramSize`.
4. Only then transfer (phase 3) or export of `main.py`.

Steps 1 and 2 run during editing through the exercise's analysis and graders,
step 3 on request. Hints attach through the exercise's hint task
(`ProgrammingGraders.hintTask`).

## Phases

| Phase | Deliverable | Done when |
| --- | --- | --- |
| 0 | This document, revised against `main` on 2026-12-09 | Decisions confirmed, open questions assigned |
| 1 | Roberta library for the brick itself (display, light, sound, wait, console) and single motors: dependency, intrinsic theme, Python header from a hardware profile type, generated Java classes, injected Snap blocks with block kinds, an `ev3` editor configuration, German and English labels, `main.py` export (see [project formats](programming-project-formats.md)); the connection test rebuilt from blocks | Round trips between Snap, Python, Java and `BeExpression` in the conversion corpora on JVM and JS, without artificial fields; palette visible and switching languages |
| 2 | Static robot run with virtual time and a timeline panel; sensors as predicate and reporter blocks with scripted values; drive-base blocks and the robot path after measurement; `pybricks` stub for console runs | Browser checks for run, stop and unmount; path matches `TurtlePathBuilder` expectations |
| 3 | WebUSB transfer client in `it.evadid.facades`, mpy-cross compilation, stdout panel | Real EV3 run logged with firmware version; failures documented, never marked passed without a brick |
| 4 | `ev3Workbook` content: workshop tasks, DE/EN language maps, catalogue entry | Workbook browser suite passes; tasks reviewed with the workshop team |

## Open questions

1. Hardware profile values: motor ports and directions, wheel diameter, axle
   track, sensor ports per build; whether all ten robots are identical.
2. Firmware pin for the workshop: 4.0.1 (verified with `pybricksdev`) or a 4.1.x
   stable build with WebUSB; who installs it and how recovery is documented.
3. Windows USB driver for the Pybricks interface on the workshop PCs, and
   whether those PCs may run Chrome or Edge over HTTPS against evadid.it.
4. Java view for EV3: names and coverage of the generated classes, aligned
   with Ultrich's Java and scaffolding work.
5. Sensor simulation depth: scripted values versus an environment model with
   obstacles and lines.
6. Language switching (D8): robot block labels in the native Snap editor must
   follow a switch (`reflectLanguage`, then the exercise libraries are
   reapplied). The issue "SnapEditor: language switching and browser scaling"
   (Yanneck, November 2026) is re-checked on `main` with the injected turtle
   blocks first. The Blocks tab uses Eva's own labels.
7. Library model: static functions per device object versus instance methods
   (section "Model"); confirmed or changed with the first pull request.
8. Granularity: one dependency per device group, so that the header declares
   only used devices, and how hardware profiles map to registered library
   names.
9. Where the scenario for sensor values enters the static analysis and the
   dynamic run.
10. Merges into `main` need André's approval; none while an exercise book such
    as GdP runs, except urgent fixes.

## Verification

Phase 1 adds shared tests beside the turtle ones (`SnapTurtleCatalogSpec`, the
corpora of `CorpusRoundTripSpec` and `CrossLanguageRoundTripSpec`) and client
tests for the editor configuration:

```sh
sbt 'coreJVM/testOnly *Roberta*' 'coreJS/testOnly *Roberta*' 'client/testOnly *Roberta*'
```

Tests follow `AGENTS.md`: behavior, not design; unit tests before browser
tests. Round-trip tests must not be made green by artificial fields or
parameters that exist only to survive a conversion. Either a conversion
carries the information for real, or the loss is an explicit writing pattern
with a warning.

Hardware steps are recorded only after they were executed on a brick, with the
firmware version and the transport used.

# Network trainer

The network trainer builds, trains and tests a small fully connected network on images of a few pixels. It follows
NetVisard by Daniela Andres (<https://evadid.it/Netvisard/>, CC BY-NC-SA 4.0): the data sets in
`resources/workbookresources/networkTraining/` are NetVisard's but for the digits, and a network's text is NetVisard's file format.

## Interaction and answer

A [`NetworkTrainingInteraction`](../../../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/network/NetworkTrainingInteraction.scala)
names a built-in data set (`NetworkDataset`), optionally the network to start with, and optionally the percentage of test
images to reach, which makes it a graded task (`NetworkAccuracyGrader`). Its answer (`NetworkAnswer`) is the network and
how many images trained it. Training makes a new answer; how it was reached is only the interaction's history.

- **Format.** An answer is stored as the text NetVisard reads and writes (`NetVisardFormat`), so the editor's
  file and the saved answer are the same. The learning rate in it is ignored on reading and always written as `0.1`:
  NetVisard expects the line, but the rate is a setting of the open editor.
- **Bias.** Every layer but the output has a bias neuron with the value 1, last in its layer. Reading a file without
  bias neurons gives them the weight 0.
- **Thresholds.** A network whose initial activation is `Activation.Threshold` is built by hand, never trained: a neuron
  is 1 once its sum reaches its threshold, which is stored as the bias with the other sign. Its first weights are 0 or 1.
  Which activations an answer may have follows from the task (`NetworkTrainingInteraction.activations`, `accepts`), so an
  import cannot turn one kind into the other. NetVisard has no number for it, so it cannot read these files. The digits have no images to
  train with (`NetworkDataset.trains`), so the free trainer does not offer them.
- **No class.** Where several outputs share the highest value, the network recognises nothing (`NeuralNetwork.classify`).
- **Runs.** `NetworkRuns` trains and tests without the browser; a step's image order comes from its seed. Weights that
  grow beyond all numbers make no answer (`NeuralNetwork.isValid`): the editor keeps the network and says so.
- **Size.** `NeuralNetwork.areValid` limits the layers, so that a network can be drawn and trained while one waits; a
  step trains in one go.
- **Images.** `NetworkImages` reads a ZIP of PNG images named `<number>_Train_<class>.png` or
  `<number>_Test_<class>.png`. Editors and graders get the built-in sets from
  `ExecutionContextInformation.networkImages`, which `FullInfo` loads once per page.

## Editor

[`NetworkTrainerEditor`](../../../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/network/NetworkTrainerEditor.scala)
is built from the shared [`EditorModes` and `SideTabControls`](../editor-building-blocks.md#editormodes-and-sidetabcontrols):
the drawing (`NetworkDrawing`) with the mode's controls below it (for weights its hint above it), and `NetworkTrainerTabs` as side tabs, the same in every
mode. An interaction's `modes` (`NetworkTrainerMode`) are the ones its task offers, all unless it names fewer.
A network of thresholds has a drawing of its own
(`ThresholdNetworkDrawing`, `ThresholdNetworkLayout`), which shares lines, fields and choice with the other.
`NetworkLayout` in core places the neurons and the weights' fields and finds the connection under the pointer; a
`NetworkChoice` says whose weights are being changed. The fields are `NumberField`, the one of number answers. What the editor looks like and
says: [look and feel](../../lookandfeel/workbooks/network-trainer.md).

The page `homepage/editor/network-trainer/` shows the editor on its free answer, an interaction of the hidden
`CreateNetworkTrainerWorkbook`; with `?workbook=<id>&exercise=<id>` it shows that exercise beside its task
([`SingleExercise`](../../../modules/core/shared/src/main/scala/it/evadid/workbook/content/SingleExercise.scala)). The test
workbook holds two graded examples: weights set by hand without training (`network-weights-demo`) and all modes
(`network-training-demo`).

# Network trainer

The network trainer builds, trains and tests a small fully connected network on images of a few pixels. It follows
NetVisard by Daniela Andres (<https://evadid.it/Netvisard/>, CC BY-NC-SA 4.0): the data sets in
`resources/workbookresources/networkTraining/` are NetVisard's, and a network's text is NetVisard's file format.

## Interaction and answer

A [`NetworkTrainingInteraction`](../../../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/network/NetworkTrainingInteraction.scala)
names a built-in data set (`NetworkDataset`), optionally the network to start with, and optionally the share of test
images to reach, which makes it a graded task (`NetworkAccuracyGrader`). Its answer (`NetworkAnswer`) is the network and
how many images trained it. Training makes a new answer; how it was reached is only the interaction's history.

- **Format.** An answer is stored as the text NetVisard reads and writes (`NetVisardFormat`), so the editor's
  file and the saved answer are the same. The learning rate in it is ignored on reading and always written as `0.1`:
  NetVisard expects the line, but the rate is a setting of the open editor.
- **Bias.** Every layer but the output has a bias neuron with the value 1, last in its layer. Reading a file without
  bias neurons gives them the weight 0.
- **Runs.** `NetworkRuns` trains and tests without the browser; a step's image order comes from its seed. Weights that
  grow beyond all numbers make no answer (`NeuralNetwork.isValid`): the editor keeps the network and says so.
- **Images.** `NetworkImages` reads a ZIP of PNG images named `<number>_Train_<class>.png` or
  `<number>_Test_<class>.png`. Editors and graders get the built-in sets from
  `ExecutionContextInformation.networkImages`, which `FullInfo` loads once per page.

## Editor

[`NetworkTrainerEditor`](../../../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/network/NetworkTrainerEditor.scala)
shows the network's drawing with its modes as tabs above (`EditorModes` over `NetworkTrainerMode`) and the mode's
controls below: change the weights into a neuron, train, or test. `NetworkLayout` in core places the neurons and finds
the connection under the pointer, whose weight the drawing shows. The side tabs (`NetworkTrainerTabs`, built from
`SideTabControls`) are the same in every mode: structure and activation, data set, and file. A graded task fixes the data
set; otherwise any built-in set or an uploaded ZIP can be chosen, which is not saved.

The page `homepage/editor/network-trainer/` shows the editor on its free answer, an interaction of the hidden
`CreateNetworkTrainerWorkbook`; with `?workbook=<id>&exercise=<id>` it shows that exercise beside its task
([`SingleExercise`](../../../modules/core/shared/src/main/scala/it/evadid/workbook/content/SingleExercise.scala)). The test
workbook holds a graded example (`network-training-demo`).

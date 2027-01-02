# Image recognition workbook: scope and teaching limits

The native edition is Dominic Schattka's workbook (`resources/workbookpdfs/20260925Bilderkennung.zip`), texts in the
language map `imageRecognitionWorkbook` (`CreateImageRecognitionWorkbook`). English and Danish are translations of the
German original. The pictures are cut from the PDFs into `resources/workbookresources/imageRecognition/`; their texts
stay German. Remaining source content: [migration inventory](../../project/digital-workbook-migration.md).

## Structure

- Chapters 1.1, 1.2, 2 and 3 of the original are sections 0 to 3, box by box: reading boxes are stories, definitions
  (algorithm, neural network, feature importance) are terms, and each task box has a short title over the task
  sentence of the original. Section 0 opens with a digital question (can a model always be right?) that the learner
  revisits after chapter 4.
- Section 4 (robustness and generalization) and section 5 (school chatbots) are digital adaptations of chapter 4 and
  the closing activities, not transcriptions.

## Adaptations

- Answer lines become text fields and tables keep their rows and columns. Hazards are marked in
  the street picture, each with a line of text instead of the original's table "Gefahr | Beschreibung"
  ([marks in a picture](../image-marks.md)); this is ungraded, since many things can be a hazard. The cat photos are
  marked and graded; further groups of similar pictures are a written answer.
- Labelling the network diagram becomes a matching of the six terms with the marks A to F drawn into the picture.
- The partner game of chapter 3 is played against the computer ([guessing a covered picture](../pixel-guessing.md)): a
  wrong digit costs as much as a field instead of losing the round. The workbook still asks which fields helped.
- Drawing the network further (chapter 3, tasks 5 and 6) is one task in the [network trainer](network-trainer.md) with
  neurons of thresholds: of five hidden neurons the top and the middle row are given, learners connect the other three to
  pixels and build the outputs of at least four digits of their choice. Hidden neurons hang on any pixels, always with
  weight 1, so 2 and 5 can be told apart too. The simplified five-pixel network (option 2) is left out: the workbook has
  one path.
- Graded: the video table (LiDAR masters every situation, the camera car movement and sun only, as reported on the
  video), the pool algorithm (only Friday), the diagram terms, the output groups of the six/seven network, the binary
  week, the pool neuron and the digits' network (at least four of ten).

## Teaching limits

Neuron grading accepts any parameters matching the authored examples. These are inspectable fixed-rule experiments,
not network training or complete digit recognition; matching the examples does not establish generalization.

Robustness variants are explicitly identified digital counterfactuals, not exact reproductions of every source figure.
The workbook distinguishes distribution shift, adversarial examples and overfitting. It downloads no model or dataset.

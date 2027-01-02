# Network trainer: look and feel

The model behind it: [network trainer architecture](../../architecture/workbooks/network-trainer.md).

- **Drawing.** Layers stand from the input on the left to the classes on the right, the bias neuron last in its layer,
  dashed, with its value 1. Blue is positive and red negative, for weights and neuron values; a stronger weight is a
  thicker, more opaque line. A crowded layer draws its neurons smaller and closer,
  except while weights are changed. Pointing at a line thickens it
  and shows its weight and the two neurons it connects.
- **Weights.** Weights are changed where they are drawn, in the number field of number tasks; a hint above the drawing
  says how. Clicking a line opens its
  field on it, named by its two neurons. Clicking a neuron opens a field on every line into it, near the layer the lines
  come from, because they run together towards the neuron. The other lines fade. The drawing keeps
  room for the fields of every neuron: a small network fits the editor, a larger one or a narrow window scrolls. Escape
  or a click beside the lines closes the fields.
- **Train.** Learning rate and number of images, then one button that names how many images it trains. Below it stand
  the last image's class, what the network took it for, and the share of right answers before learning from each. Where
  the weights grow beyond all numbers, the network stays and a message suggests a smaller learning rate.
- **Test.** The share of test images recognised, up to date without a button, and every test image with what the network
  recognises, wrong ones framed in red. Clicking an image colours the neurons with its values.
- **Thresholds.** A network of thresholds over small images shows the image once on the left and each neuron of the first
  layer as a card with the same pixels, those it is connected to in the accent colour. A click on a pixel connects or cuts
  it. Every neuron names its threshold, there is no bias neuron, and the outputs carry their class. Clicking a card opens
  the field of its threshold in it, clicking an output those of its weights and its threshold. Active neurons turn
  yellow for the image clicked under Test. An image no single output is active for is recognised as “–”.
- **Side tabs.** Network (structure, activation, training so far, reset), data set, and file. A graded task shows its data
  set without a choice. A network that does not fit the data set says what it needs and where to make a new one.

A task that offers only some modes shows only their tabs, and none for a single one; without training it says nothing about
training so far, and its card in the workbook is called “Dein Netz”. The side tabs stay otherwise.

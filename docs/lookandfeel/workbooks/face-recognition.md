# Face recognition workbook: the original edition, box by box

The native edition is Martin Jakobs' `Arbeitsheft Gesichtserkennung.pdf` with its Python working material
(`resources/workbookpdfs/20251117ArbeitsheftGesichtserkennung.zip`), word for word in the language map
`faceRecognitionWorkbook` (`CreateFaceRecognitionWorkbook`). English and Danish are translations of the German
original. The figures are cut from the PDF and the ZIP into `resources/workbookresources/faceRecognition/`; their texts
stay German. Remaining source content: [migration inventory](../../project/digital-workbook-migration.md).

## Structure

- The nine chapters are sections. Every box of the original is a box; a task box has a short title naming its topic and
  its text opens with the task sentence. Task numbers and figure numbers are left out: texts say "the figure above", and
  references between tasks name the task by its topic ("the task on ties").
- The advanced part on k-means is a task box ("Der k-means-Algorithmus") with one hint box ("Für Fortgeschrittene") in it, the pseudocode as a code block.
- Material A and B of the reflection are term boxes; material B is a Markdown table.

## Adaptations

- Answer lines become text fields, the problem fields and the failed grids become tables with one row each.
- Fixed answers are graded: the three groups of the point figure and their number, the cluster of the black point (orange), the
  three nearest neighbours (points 3, 2, 4) and the colour they suggest (red), and the votes for k = 3, 1, 5, 2 (red,
  blue, red, a tie that leaves the assignment not unique), measured on the figures. The neighbours' colours and every
  reason stay ungraded.
- The areas of the point figure are marked by colouring its points ([groups of points](../point-groups.md)); the number
  of groups set there answers how many people they belong to.
- The task on the choice of k has the figure of the votes as a slideshow, a slide for each k from 1 to 7. They show
  blue for 1 and 7, red for 3 and 5, and a tie for every even k. It stands after the votes task, whose answers it shows.
- The source of "9 von 10 Fällen" is unknown, so the text states it as an assumption, not as a result.
- The three press photos of failed recognitions are links to their sources, not pictures. The LFW portraits are shown
  as in the original.
- The implementation chapter is one Python program written in two stages, `abstand()` and `knn()`, checked by the cases
  of the original's `test()`. Points and labels are two lists (`punkte`, `kennzeichnungen`) and the sorting is given as
  `reihenfolge_nach_abstand`, which returns the points' numbers (why: `CreateFaceRecognitionWorkbook.startingProgram`).
  The extra task on ties is a free-text answer.
- In the chapter on real image data, the five failed grids are pictures of each image beside its grid, as
  `Zeig_Bild_und_Gatter` showed them. A slideshow shows what k-nearest neighbours assigns on the
  LFW vectors (`test(k)`), a slide for each of several k and a last one with the hits of all; the algorithm is not run, which would need numpy and the face data in the browser. The hits are computed from
  the original's vectors: the first 40 pictures of each person are the database (308 usable vectors), picture 54 of
  each is assigned by Euclidean distance, and a tie goes to the colour of the nearest neighbour.
- Clear spelling and grammar slips of the original are corrected in all languages.

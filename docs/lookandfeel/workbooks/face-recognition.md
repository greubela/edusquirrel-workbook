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
- The advanced part on k-means is one hint box ("Für Fortgeschrittene"), with the pseudocode as a code block.
- Material A and B of the reflection are term boxes; material B is a Markdown table.

## Adaptations

- Answer lines become text fields, the problem fields and the failed grids become tables with one row each.
- Fixed answers are graded: the number of people in the point figure (3), the cluster of the black point (orange), the
  three nearest neighbours (points 3, 2, 4) and the colour they suggest (red), and the votes for k = 3, 1, 5, 2 (red,
  blue, red, a tie that leaves the assignment not unique), measured on the figures. The neighbours' colours and every
  reason stay ungraded.
- Marking the areas of the point figure in colours is not offered; the task asks to think about the areas and answers
  the count.
- The three press photos of failed recognitions are links to their sources, not pictures. The LFW portraits are shown
  as in the original.
- The implementation chapter is one Python program written in two stages, `abstand()` and `knn()`, checked by the cases
  of the original's `test()`. Points and labels are two lists with typed signatures (`punkte`, `kennzeichnungen`) and
  the given `reihenfolge_nach_abstand` returns the points' numbers, because the original's mixed list
  `[[x, y], label]` and its `sorted(key=lambda …)` have no shared form. The extra task on ties is a free-text answer.
- In the chapter on real image data, the five failed grids are pictures of each image beside its grid, as
  `Zeig_Bild_und_Gatter` showed them. Running k-nearest neighbours on the LFW vectors (`test(k)`) is not offered: it
  needs numpy and the data files.
- Clear spelling and grammar slips of the original are corrected in all languages.

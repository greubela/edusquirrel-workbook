# Compression workbook: lesson content and corrections

The workbook has seven chapters (written questions, capacity calculators, text/image experiments, file
simulations). Its implementation and the source sync are in the
[compression architecture](../../architecture/workbooks/compression.md).

## Accuracy notes

Where a statement would be wrong, the text itself is correct instead of carrying a note beside it; the text has no
hints that only defend the model ("no measured values").

- Base64 is encoding, not encryption. The encryption examples show real AES-128 ciphertext (and a Caesar shift of
  three) as columns joined by labelled arrows.
- Variable blocks and averaging illustrate information loss. Actual JPEG uses fixed 8×8 transforms and
  quantization; the JPEG slides explain that. Face/eye challenges use fixed parameter thresholds.
- ZIP usually compresses entries independently. The ZIP introduction lists what an archive format does.
- The storage scenarios use this arithmetic and these labels: steps of 1024, named GB and MB, a 16 GB card,
  fixed compression factors per file kind and 48 MB archive overhead.
- Video/photo calculators consistently use decimal MB.
- The screenshot material is `Screenshot.png` (it always contained PNG data); the experiment uses its real size.
- The inspector shows 13,460 bytes for the letter as DOCX; the TXT size is measured as UTF-8.
- RLE counts characters: two per tuple. The dictionary method counts the characters of the
  compressed text.

## Hints

Tips and sample solutions are hint cards on their answer, as described under
[hints and hint cards](../../architecture/interaction-formats-and-histories.md).
The two pseudocode tasks (run-length encoding 2b, dictionary method 3c) lead to their solution in steps: the general
idea, the steps of the encoding loop in words, the same steps with the code's variables and expressions, how to
reverse it, and the suggested solution as the last card. Only from the third card on do hints use code syntax.

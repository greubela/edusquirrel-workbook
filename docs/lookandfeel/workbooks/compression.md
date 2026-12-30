# Compression workbook: lesson content and corrections

The native edition keeps the original lesson text of the seven source chapters (written questions, capacity
calculators, text/image experiments, file simulations). Its implementation and the source sync are in the
[compression architecture](../../architecture/workbooks/compression.md).

## Accuracy notes

The original lesson text is retained. Where the source was wrong, the text itself is corrected (decided case by
case) instead of adding a note beside it; short hints that only defended the model ("no measured values") are dropped.

- Base64 is encoding, not encryption. The encryption examples show real AES-128 ciphertext (and a Caesar shift of
  three) as columns joined by labelled arrows.
- Variable blocks and averaging illustrate information loss. Actual JPEG uses fixed 8×8 transforms and
  quantization; the JPEG slides explain that. Face/eye challenges use the original parameter thresholds.
- ZIP usually compresses entries independently. The ZIP introduction lists what an archive format does.
- The storage scenarios keep the original arithmetic and labels: steps of 1024, named GB and MB, a 16 GB card,
  the source compression factors and 48 MB archive overhead.
- Video/photo calculators consistently use decimal MB.
- The screenshot material is `Screenshot.png` (it always contained PNG data); the experiment uses its real size.
- The inspector's 13,460-byte DOCX is the original's value for its letter document. The TXT size is measured as UTF-8.
- RLE counts characters as the original does: two per tuple. The dictionary method counts the characters of the
  compressed text.

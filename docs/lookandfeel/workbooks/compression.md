# Compression workbook: lesson content and corrections

The native edition keeps the original lesson text of the seven source chapters (written questions, capacity
calculators, text/image experiments, file simulations). Its implementation and the source sync are in the
[compression architecture](../../architecture/workbooks/compression.md).

## Accuracy notes

The original lesson text is retained. Explicit notes correct these source issues:

- Base64 is encoding, not encryption. The original strings remain visible with
  that correction, including in the optional encryption chapter.
- Variable blocks and averaging illustrate information loss. Actual JPEG uses
  fixed 8×8 transforms and quantization. Block and file-size estimates are teaching
  models, not JPEG encoding or measured file sizes. Face/eye challenges use the
  original parameter thresholds; learners must assess actual visibility.
- ZIP usually compresses entries independently. Shared dictionaries across files
  are available in solid 7z/RAR modes.
- The storage scenarios use 16×1024³ bytes, correctly labeled **16 GiB**, and the
  exact source compression factors with 48 MiB archive overhead. These are authored
  assumptions, not measured compression rates. Format conversion can discard
  formatting, image layers or working information.
- Video/photo calculators consistently use decimal MB. The standalone calculators
  mix binary and decimal assumptions for a “2 GB” card.
- The supplied `Screenshot.jpg` actually contains PNG data, also in the original
  embedded widget data. This is stated in the native screenshot experiment; its
  projected size is a teaching estimate, not a generated JPEG.
- The inspector's 13,460-byte DOCX is the original illustrative assumption, not the
  measured size of the supplied material DOCX. The TXT size is measured as UTF-8.
- RLE includes multi-digit counts and Unicode byte costs. The prose source's
  simplified “two characters per tuple” is not used as a general byte calculation.

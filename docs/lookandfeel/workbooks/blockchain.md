# Blockchain workbook: scope, models and source corrections

Remaining source content: [migration inventory](../../project/digital-workbook-migration.md).

The first native adaptation covers the learner activities through source page 29:
trust and ledgers, pseudonyms, square-middle/SHA-256 experiments, linked blocks,
mining/tampering, energy and final judgments. Initial claims and final assessments
are saved separately.

The shared models use exact arithmetic and explicit teaching assumptions. Mining
runs in bounded batches, yields to the UI and cancels on edits or close. The
simulator demonstrates proof of work; it does not implement a wallet, Bitcoin
header serialization, signature verification or network consensus. Research
questions record sources/dates rather than hard-code changing network facts.

Important source corrections are retained in the lesson:

- The square-middle solution sheet's 35/45 collision is incorrect; 35 and 65
  produce the same middle-digit hash under the stated rule.
- SHA-256 preimages are computationally infeasible, not mathematically impossible.
  Single-hash text experiments differ from Bitcoin block hashing.
- Longest-chain reasoning assumes equal difficulty; Bitcoin compares cumulative
  work. Addresses and signatures have different roles.
- The source's energy period is inconsistent. Classroom estimates state their
  assumptions, and allocated energy per transaction is not marginal energy cost.

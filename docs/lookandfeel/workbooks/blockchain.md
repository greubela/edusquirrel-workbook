# Blockchain workbook: scope, models and source corrections

Remaining source content: [migration inventory](../../project/digital-workbook-migration.md).

The workbook follows the learner PDF task by task, with the source's wording, tables
and help cards (as hint cards on text answers and tables). Task numbers come from
`Workbook.taskNumbers`, so boxes without an answer field (text-only tasks) carry no
number and the text references point to the generated numbers. Blue boxes (terms,
concepts, examples) are `TermLabel` elements ([text boxes](../workbook-boxes.md)) and the green story boxes are
`StoryLabel` elements titled “Hütten-Geschichte”. The sentence starters of
1.3 are hint cards (“Tipp: Satzanfang”). The payment flowchart (1.4) is a
[flowchart chain](../flow-chain.md) from “Ich (Sender)” to “Empfänger”. The suggested solutions close their task as `TeacherLabel` boxes
(“Lösungsvorschlag (Lehrkräfte)”), visible only in teacher mode; tasks without one in
the source have none.

Free text answers of tasks with a suggested solution are graded by an LLM on request
(`TextInteraction.llm`): each field sends its question, the task's suggested solution and
the task's criterion (`<task>Criterion`, one per task; for tasks with parts a, b, c it
covers every part and the question tells which one the field answers). The criteria say
what an answer must contain and accept every fitting wording or own example. Fields
without LLM grading: numeric answers (with a fixed check or ungraded), personal or live
answers (how the learner paid, the current block and its reward), parts the suggested
solution does not cover (the approach in 4.4, 5.5 d, the Anna question in 5.7, the
51 % guess) and the answer tables.

The blockchain editor mirrors the source's website: one row of five empty blocks that
scrolls sideways, each a form (nonce, data, previous, hash, “Mine”), four leading
zeros, green blocks when their hash fits and red otherwise. “Mine” searches in chunks
until a nonce fits, every nonce is tried, the learner stops it or the chain changes.
The simulator demonstrates proof of work; it does not implement a wallet, Bitcoin
header serialization, signature verification or network consensus.

Source corrections kept minimal in wording:

- SHA-256 preimages are practically, not mathematically, impossible to compute.
- The help card for 2.3 refers to Anna's balance, which the task is about.
- A wallet address, not a signature, is the Bitcoin pseudonym (3.5).
- The table in 3.4 points to 3.2 (how Timon gets his first points), not 3.3.
- The energy task (6.8) states that the 173 TWh are a yearly figure.
- Solutions: the collision in 4.3 is 45 and 55 (the source's 35 squares to 1225); 5.8
  divides by the 65,536 attempts of 5.7; 6.8 converts 173 TWh to 173 · 10⁹ kWh; 5.5 d
  points to the mining explanation that follows.

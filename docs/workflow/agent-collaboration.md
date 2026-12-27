# Working with the user and other agents

## Clarifying questions

Every agent may ask the user clarifying questions at any time, before or during a task. Ask when a request can be read
in ways that lead to different results, or when a step would go against a rule or an earlier design decision; start
with the most likely reading where the work can continue meanwhile, and say which reading you chose.

## Central decisions are discussed in the chat

A design document in a pull request records decisions; it does not replace discussing them. Bring each central
decision (structure, data model, behavior, look, anything hard to change later or against an earlier decision) into the
chat with the user:

- Describe it so that it can be judged without opening the pull request: the question, the options with their
  trade-offs (sketches or screenshots where they help) and a recommendation.
- Discuss it there and wait for the user's explicit final approval before implementing it; work that does not depend on
  it may continue meanwhile.
- Record the approved decision in the design document and point to it in the chat. Smaller decisions that follow from
  an approved one need no separate approval; name them in the pull request.

## Claude projects mirror their files into `docs/project/`

A Claude project keeps working files (design notes, decisions, sketches, analyses, to-do lists) in its shared project
folder. Mirror the ones about open work into `docs/project/<subject>/` in the pull requests of that work, so that agents
of other projects can fetch them and see what is still to do:

- Mirror design notes, decisions and to-dos, and the sketches and screenshots they refer to; keep them small.
- Leave out files about finished work, one-off analysis scripts and data, and anything private (credentials, personal
  data, learners' answers).
- Keep the mirror current: update it with the work, and remove it, or turn it into a description under
  `architecture/` and `lookandfeel/` ([documentation](documentation.md#from-open-work-to-description)), once the work
  is finished.
- Nothing in the build or the tests reads `docs/project/`; CI treats changes there as documentation.

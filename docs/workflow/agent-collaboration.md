# Working with the user and other agents

## Clarifying questions

Every agent may ask the user clarifying questions at any time, before or during a task. Ask when a request can be read
in ways that lead to different results, or when a step would go against a rule or an earlier design decision; start
with the most likely reading where the work can continue meanwhile, and say which reading you chose.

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

# Working with the user and other agents

## Clarifying questions

Every agent may ask the user clarifying questions at any time, before or during a task. Ask when a request can be read
in ways that lead to different results, or when a step would go against a rule or an earlier design decision; start
with the most likely reading where the work can continue meanwhile, and say which reading you chose.

## Technical analysis comes first

Before asking the first design question, analyse the change technically and show the result in the chat. It names
code, not intentions:

- **What exists already.** Search for structures that do the same or something similar: data types, registries and
  maps (e.g. the language map), settings, UI patterns (e.g. "X of Y"), pipelines. Name each with its type and file,
  and say how the change would use it. A new structure needs a reason why none of them fits.
- **Where it sits in the model.** Which existing concepts the change maps to, and whether it is a variant of one or a
  concept of its own (e.g. a separate language, not a flag on an existing one). Data says what it is through the
  same mechanism as similar data, not through a new format or an outside convention.
- **Same structure, not same behavior.** Where the change is meant to work "like X", show that it goes through X's
  types and functions, not through a copy that only behaves alike. Name the shared type or function.
- **What it touches.** Packages and modules, and whether the dependency direction holds.
- **What it costs.** Whether the abstractions the change touches become clearer or blurrier, and which near-duplicates,
  special cases, settings and dependencies it adds. Name the effort separately: it is no cost to the architecture
  ([Clarity is the measure, not effort](../../AGENTS.md#golden-rules)). Compare with a narrower variant or with leaving
  the feature out.

The structural decisions that come out of it are the first questions to the user; behavior and looks come after.
The pull request repeats the analysis briefly in its Structure section: which existing structures it uses and which
it adds, and why.

## Central decisions are discussed in the chat

A design document in a pull request records decisions; it does not replace discussing them. Split every design into
single decisions and bring each central one (structure, data model, behavior, look, anything hard to change later or
against an earlier decision) into the chat with the user, one at a time or as a short list of separate questions:

- Describe it so that it can be judged without opening the pull request: the question, the options with their
  trade-offs (cost to the architecture first, then behavior and looks; sketches or screenshots where they help) and a recommendation.
- Discuss it there and wait for the user's explicit final approval before implementing it; work that does not depend on
  it may continue meanwhile.
- Ask for approval per decision. Do not offer "approve everything at once" as an option: a bundled approval hides the
  single choices from the user. If the user approves several at once anyway, name each decision that approval covers.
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

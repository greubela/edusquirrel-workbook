# Flowchart chain

A [`FlowChainInteraction`](../architecture/workbook-interaction-architecture.md) reads like the paper flowchart it
replaces: boxes in one row joined by arrows, wrapping like text, each arrow staying with the box it leads to.

- The task's boxes are tinted like the page's coloured surfaces; the learner's stations are white boxes with a text
  field that grows with its text and shows "?" while empty. Every gap starts with one empty station.
- A gap ends in a dashed "+ Station" button that adds a station at its end; the ✕ in a station removes it. A gap may
  end up empty: then only its arrow and button remain.
- A station is dragged by its frame ([`PointerDrag`](../../modules/client/src/main/scala/it/evadid/homepage/webElements/basic/PointerDrag.scala),
  so mouse, touch and pen work alike) to any place in any gap; a bar before a box shows where it lands. The task's
  boxes never move.
- Inserting in the middle is done by adding at the end and dragging; one button per gap keeps the chain calm.

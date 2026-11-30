/**
 * Keeps a changed draft from being lost without a question (spec 009, "Drafts"). A change of page
 * is held back by the editor itself. Other steps take the editor away without one: collapsing the
 * article a reply is written below, or selecting another article in the classic view. Such a step
 * goes through `afterDraft`, and the editor with a changed draft asks "Discard draft?" first.
 *
 * One editor is open at a time.
 */

/** Asks the owner and runs the step when the draft may be discarded. */
type Ask = (step: () => void) => void

let askOfOpenDraft: Ask | null = null

/**
 * Called by an editor while its draft is changed.
 *
 * @returns what ends it: the draft was sent, given up or is unchanged again
 */
export function guardDraft(ask: Ask): () => void {
  askOfOpenDraft = ask
  return () => {
    if (askOfOpenDraft === ask) {
      askOfOpenDraft = null
    }
  }
}

/**
 * Runs a step that takes an open editor away: at once without a changed draft, otherwise when the
 * owner has agreed to discard it. When the owner keeps writing, the step does not run.
 */
export function afterDraft(step: () => void) {
  if (askOfOpenDraft === null) {
    step()
  } else {
    askOfOpenDraft(step)
  }
}

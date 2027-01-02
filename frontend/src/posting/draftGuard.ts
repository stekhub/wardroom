import { useSyncExternalStore } from 'react'

/**
 * Keeps a changed draft from being lost without a question (spec 009, "Drafts"). A change of page
 * is held back by the editor itself. Other steps take the editor away without one: collapsing the
 * article a reply is written below, or selecting another article in the classic view. Such a step
 * goes through `afterDraft`, and the editor with a changed draft asks "Discard draft?" first. What
 * happens without the owner choosing it, such as the end of the session or a window that becomes
 * narrow, waits until the draft is done; `useDraftOpen` says whether there is one.
 *
 * One editor is open at a time.
 */

/** Asks the owner and runs the step when the draft may be discarded. */
type Ask = (step: () => void) => void

let askOfOpenDraft: Ask | null = null

const listeners = new Set<() => void>()

function setAsk(ask: Ask | null) {
  askOfOpenDraft = ask
  for (const listener of listeners) {
    listener()
  }
}

function subscribe(listener: () => void) {
  listeners.add(listener)
  return () => {
    listeners.delete(listener)
  }
}

/** Whether an editor with a changed draft is open. */
export function useDraftOpen(): boolean {
  return useSyncExternalStore(subscribe, () => askOfOpenDraft !== null)
}

/**
 * Called by an editor while its draft is changed.
 *
 * @returns what ends it: the draft was sent, given up or is unchanged again
 */
export function guardDraft(ask: Ask): () => void {
  setAsk(ask)
  return () => {
    if (askOfOpenDraft === ask) {
      setAsk(null)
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

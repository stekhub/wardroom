import { useSyncExternalStore } from 'react'

/** Where the choice "Fixed width" is kept in the browser (spec 007). */
export const FIXED_WIDTH_STORAGE_KEY = 'wardroom.article.fixedWidth'

const listeners = new Set<() => void>()
let fixedWidth = readFixedWidth()

/** @returns the stored choice; off when nothing, something unknown or nothing readable is stored */
function readFixedWidth(): boolean {
  try {
    return window.localStorage.getItem(FIXED_WIDTH_STORAGE_KEY) === 'true'
  } catch {
    return false
  }
}

function subscribe(listener: () => void) {
  listeners.add(listener)
  return () => {
    listeners.delete(listener)
  }
}

/** Shows the text of all articles in a monospace font or not, and keeps the choice in this browser. */
export function chooseFixedWidth(chosen: boolean) {
  try {
    window.localStorage.setItem(FIXED_WIDTH_STORAGE_KEY, String(chosen))
  } catch {
    // The browser blocks storage: the choice applies until the page is reloaded.
  }
  fixedWidth = chosen
  for (const listener of listeners) {
    listener()
  }
}

/** Reads the stored choice again, as when the page loads. */
export function reloadFixedWidth() {
  fixedWidth = readFixedWidth()
  for (const listener of listeners) {
    listener()
  }
}

/** Whether article text is shown in a monospace font, for tables and drawings made of characters. */
export function useFixedWidth(): boolean {
  return useSyncExternalStore(subscribe, () => fixedWidth)
}

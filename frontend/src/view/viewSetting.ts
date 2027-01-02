import { useEffect, useState, useSyncExternalStore } from 'react'
import { useDraftOpen } from '@/posting/draftGuard'

/** Where the setting "View" is kept in the browser (spec 019). */
export const VIEW_STORAGE_KEY = 'wardroom.view'

/** The two ways to show a group: cards (spec 008) or the classic view (spec 019). */
export type ViewChoice = 'cards' | 'classic'

/** Where the place of the article in the classic view is kept in the browser (spec 019). */
export const ARTICLE_PLACE_STORAGE_KEY = 'wardroom.classic.article'

/** Where the classic view shows the selected article: beside the list of a group, or below it. */
export type ArticlePlace = 'beside' | 'below'

/** Below this width the card view is shown, whatever the choice. */
const WIDE_SCREEN_PIXELS = 768

/** Below this width the article is below the list, whatever the choice: three columns need room. */
const THREE_COLUMNS_PIXELS = 1100

const listeners = new Set<() => void>()
let choice = readViewChoice()
let articlePlace = readArticlePlace()

/** @returns the stored choice; cards when nothing, something unknown or nothing readable is stored */
export function readViewChoice(): ViewChoice {
  try {
    return window.localStorage.getItem(VIEW_STORAGE_KEY) === 'classic' ? 'classic' : 'cards'
  } catch {
    return 'cards'
  }
}

/** @returns the stored place; beside the list when nothing, something unknown or nothing readable is stored */
export function readArticlePlace(): ArticlePlace {
  try {
    return window.localStorage.getItem(ARTICLE_PLACE_STORAGE_KEY) === 'below' ? 'below' : 'beside'
  } catch {
    return 'beside'
  }
}

/** Switches the view of all groups at once and keeps the choice in this browser. */
export function chooseView(chosen: ViewChoice) {
  try {
    window.localStorage.setItem(VIEW_STORAGE_KEY, chosen)
  } catch {
    // The browser blocks storage: the choice applies until the page is reloaded.
  }
  choice = chosen
  for (const listener of listeners) {
    listener()
  }
}

/** Moves the article of the classic view and keeps the choice in this browser. */
export function chooseArticlePlace(chosen: ArticlePlace) {
  try {
    window.localStorage.setItem(ARTICLE_PLACE_STORAGE_KEY, chosen)
  } catch {
    // The browser blocks storage: the choice applies until the page is reloaded.
  }
  articlePlace = chosen
  for (const listener of listeners) {
    listener()
  }
}

/** Reads the stored choices again, as when the page loads. */
export function reloadViewSetting() {
  choice = readViewChoice()
  articlePlace = readArticlePlace()
  for (const listener of listeners) {
    listener()
  }
}

/** The view the owner chose. */
export function useViewChoice(): ViewChoice {
  return useSyncExternalStore(subscribe, () => choice)
}

function subscribe(listener: () => void) {
  listeners.add(listener)
  return () => {
    listeners.delete(listener)
  }
}

/** The place of the article the owner chose for the classic view. */
export function useArticlePlace(): ArticlePlace {
  return useSyncExternalStore(subscribe, () => articlePlace)
}

/** Whether the window is at least this wide. */
function useWindowAtLeast(pixels: number): boolean {
  const [wide, setWide] = useState(() => window.innerWidth >= pixels)
  useEffect(() => {
    const query = window.matchMedia(`(min-width: ${String(pixels)}px)`)
    const changed = () => {
      setWide(window.innerWidth >= pixels)
    }
    query.addEventListener('change', changed)
    changed()
    return () => {
      query.removeEventListener('change', changed)
    }
  }, [pixels])
  return wide
}

/**
 * Whether the groups are shown in the classic view: it is chosen, and the screen is wide. While a
 * draft is written the view stays as it is, also when the window becomes narrow or wide: the other
 * view would start with a new editor, and the text would be lost (spec 009, "Drafts").
 */
export function useClassicView(): boolean {
  const wide = useWindowAtLeast(WIDE_SCREEN_PIXELS)
  const wanted = useViewChoice() === 'classic' && wide
  const draftOpen = useDraftOpen()
  const [shown, setShown] = useState(wanted)
  if (!draftOpen && shown !== wanted) {
    setShown(wanted)
  }
  return draftOpen ? shown : wanted
}

/**
 * How the classic view is laid out: with the article beside the list, or below it. Below the list
 * is also what a window too narrow for three columns shows.
 */
export function useClassicLayout(): ArticlePlace {
  const roomForColumns = useWindowAtLeast(THREE_COLUMNS_PIXELS)
  return useArticlePlace() === 'beside' && roomForColumns ? 'beside' : 'below'
}

/**
 * Whether the list of the classic view is a table with columns: the owner chose the article below
 * the list, so the list has the width for it. A window too narrow for three columns is too narrow
 * for the columns of the table as well.
 */
export function useThreadTable(): boolean {
  const roomForColumns = useWindowAtLeast(THREE_COLUMNS_PIXELS)
  return useArticlePlace() === 'below' && roomForColumns
}

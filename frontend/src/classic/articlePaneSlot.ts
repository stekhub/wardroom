import { createContext } from 'react'

/**
 * The article pane of the classic view (spec 019): the element next to the list of a group into
 * which the selected article is drawn. The view of a group provides it, so the pane can stand
 * beside the header of the group and the list, at the full height of the window.
 */
export const ArticlePaneSlot = createContext<HTMLElement | null>(null)

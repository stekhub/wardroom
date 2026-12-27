import { type RefObject, useCallback, useEffect, useRef, useState } from 'react'

/** A smaller difference is rounding and not a scroll of the owner. */
const MOVED_PIXELS = 2

/** What the owner does to take over: from then on, the page no longer keeps the article in place. */
const OWNER_INPUTS = ['wheel', 'touchmove', 'pointerdown', 'keydown'] as const

interface OpeningPosition {
  /** The articles whose text is displayed, or could not be loaded. */
  shownIds: ReadonlySet<number>
  /** Whether the owner scrolled or went to another article: every article may load. */
  left: boolean
  /** To be called when the text of an article is displayed, or could not be loaded. */
  onShown: (articleId: number) => void
  /** To be called when the page goes to another article. */
  leaveOpened: () => void
}

/**
 * The thread page opened at one article (`?article=`, spec 014). The page scrolls to the article
 * and keeps it there while texts are loaded around it, until the owner scrolls, clicks or presses
 * a key.
 *
 * It also keeps what `placeThatLoadsNext` needs to say which articles may load.
 */
export function useOpeningPosition(
  list: RefObject<HTMLElement | null>,
  openedAtId: number | null,
): OpeningPosition {
  const [shownIds, setShownIds] = useState<ReadonlySet<number>>(() => new Set())
  const [left, setLeft] = useState(false)
  const ownerTookOver = useRef(false)
  /** Where the opened article was put, and how high the page was then. */
  const held = useRef<{ top: number; pageHeight: number } | null>(null)

  const openedElement = useCallback(
    () =>
      openedAtId === null
        ? null
        : (list.current?.querySelector(`[data-article-id="${String(openedAtId)}"]`) ?? null),
    [list, openedAtId],
  )

  const holdPosition = useCallback(() => {
    const element = openedElement()
    if (element === null || ownerTookOver.current) {
      return
    }
    element.scrollIntoView({ block: 'start' })
    held.current = { top: element.getBoundingClientRect().top, pageHeight: pageHeight() }
  }, [openedElement])

  const leaveOpened = useCallback(() => {
    ownerTookOver.current = true
    setLeft(true)
  }, [])

  const onShown = useCallback(
    (articleId: number) => {
      // Before the next article looks whether it is on screen, the opened one is back in its place.
      holdPosition()
      setShownIds((shown) => (shown.has(articleId) ? shown : new Set(shown).add(articleId)))
    },
    [holdPosition],
  )

  useEffect(() => {
    if (openedAtId === null || ownerTookOver.current) {
      return
    }
    holdPosition()

    const takeOver = () => {
      ownerTookOver.current = true
    }
    const scrolled = () => {
      if (!ownerTookOver.current) {
        // The scrollbar gives no input event. When the page has another height, a text was
        // loaded, and the observer below puts the article back.
        const top = openedElement()?.getBoundingClientRect().top
        const movedByOwner =
          held.current !== null &&
          top !== undefined &&
          pageHeight() === held.current.pageHeight &&
          Math.abs(top - held.current.top) > MOVED_PIXELS
        if (!movedByOwner) {
          return
        }
      }
      leaveOpened()
    }
    // Before the page is drawn with another height, the article is put back into its place.
    const resizeObserver = new ResizeObserver(holdPosition)
    resizeObserver.observe(document.body)
    for (const input of OWNER_INPUTS) {
      window.addEventListener(input, takeOver, { capture: true, passive: true })
    }
    window.addEventListener('scroll', scrolled, { passive: true })
    return () => {
      resizeObserver.disconnect()
      for (const input of OWNER_INPUTS) {
        window.removeEventListener(input, takeOver, { capture: true })
      }
      window.removeEventListener('scroll', scrolled)
    }
  }, [openedAtId, openedElement, holdPosition, leaveOpened])

  return { shownIds, left, onShown, leaveOpened }
}

/**
 * Which article may load next, from the opened one upwards. Before their texts are there, many
 * articles fit on the screen; if all of them were loaded, they would be marked as read although
 * the texts push most of them off the screen. So the opened article is loaded first, then the ones
 * above it, the nearest first: each looks whether it is still on screen when the one below it is
 * displayed. The articles below the opened one may load as soon as that one is displayed.
 *
 * @param isDone whether the article in a place is displayed, or displays no text at all
 * @returns the place of the article; -1 when all from the opened one upwards are done
 */
export function placeThatLoadsNext(openedPlace: number, isDone: (place: number) => boolean) {
  let place = openedPlace
  while (place >= 0 && isDone(place)) {
    place--
  }
  return place
}

function pageHeight(): number {
  return document.body.getBoundingClientRect().height
}

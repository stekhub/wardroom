import { type KeyboardEvent, type PointerEvent, type ReactNode, useRef, useState } from 'react'
import { cn } from '@/lib/utils'
import type { ArticlePlace } from '@/view/viewSetting'

/** The share of the list when the split was never moved, in percent. */
const LIST_SHARE: Record<ArticlePlace, number> = { beside: 40, below: 50 }

/** Neither the list nor the article can be made smaller than a fifth. */
const SMALLEST_SHARE = 20
const LARGEST_SHARE = 100 - SMALLEST_SHARE

/** How far one press of an arrow key moves the line, in percent. */
const KEY_STEP = 2

/** Where the split of a layout is kept in the browser (spec 019). */
function splitStorageKey(layout: ArticlePlace) {
  return `wardroom.classic.split.${layout}`
}

function withinLimits(share: number) {
  return Math.min(LARGEST_SHARE, Math.max(SMALLEST_SHARE, share))
}

/** @returns the stored share of the list; the first one when nothing, something unknown or nothing readable is stored */
function readShare(layout: ArticlePlace): number {
  try {
    const stored = Number.parseFloat(window.localStorage.getItem(splitStorageKey(layout)) ?? '')
    return Number.isFinite(stored) ? withinLimits(stored) : LIST_SHARE[layout]
  } catch {
    return LIST_SHARE[layout]
  }
}

function storeShare(layout: ArticlePlace, share: number) {
  try {
    window.localStorage.setItem(splitStorageKey(layout), String(share))
  } catch {
    // The browser blocks storage: the split is kept until the page is reloaded.
  }
}

/**
 * The list of a group and the article of the classic view (spec 019), with a line between them
 * that can be dragged, moved with the arrow keys and put back with a double click. The split is
 * kept in the browser, for each layout on its own.
 *
 * @param articleRef receives the element the selected article is drawn into
 */
export function ClassicSplit({
  layout,
  list,
  articleRef,
}: {
  layout: ArticlePlace
  list: ReactNode
  articleRef: (element: HTMLElement | null) => void
}) {
  const beside = layout === 'beside'
  const container = useRef<HTMLDivElement | null>(null)
  const [share, setShare] = useState(() => readShare(layout))
  // Each layout has its own split. The list and the article stay as they are when it changes.
  const [shareLayout, setShareLayout] = useState(layout)
  if (shareLayout !== layout) {
    setShareLayout(layout)
    setShare(readShare(layout))
  }
  const [dragging, setDragging] = useState(false)
  // How far from the split the line was taken hold of, so it does not jump to the pointer.
  const grabOffset = useRef(0)

  function moveTo(target: number, keep: boolean) {
    const limited = Math.round(withinLimits(target) * 10) / 10
    setShare(limited)
    if (keep) {
      storeShare(layout, limited)
    }
  }

  /** The share of the list that puts the line where the pointer is. */
  function shareAt(event: PointerEvent): number {
    const box = container.current?.getBoundingClientRect()
    const size = beside ? box?.width : box?.height
    if (box === undefined || size === undefined || size <= 0) {
      return share
    }
    const distance = beside ? event.clientX - box.left : event.clientY - box.top
    return (distance / size) * 100
  }

  function lineKey(event: KeyboardEvent) {
    if (event.ctrlKey || event.altKey || event.metaKey || event.shiftKey) {
      return
    }
    switch (event.key) {
      case beside ? 'ArrowLeft' : 'ArrowUp':
        moveTo(share - KEY_STEP, true)
        break
      case beside ? 'ArrowRight' : 'ArrowDown':
        moveTo(share + KEY_STEP, true)
        break
      case 'Home':
        moveTo(SMALLEST_SHARE, true)
        break
      case 'End':
        moveTo(LARGEST_SHARE, true)
        break
      default:
        return
    }
    event.preventDefault()
  }

  return (
    <div
      ref={container}
      // No text is selected while the line is dragged across it.
      className={cn(
        'flex h-full min-h-0',
        beside ? 'flex-row' : 'flex-col',
        dragging && 'select-none',
      )}
    >
      <div
        className="flex min-h-0 min-w-0 shrink-0 flex-col overflow-hidden"
        style={{ flexBasis: `${String(share)}%` }}
      >
        {list}
      </div>
      <div
        role="separator"
        tabIndex={0}
        aria-label="Size of the list and the article"
        // A line between a left and a right side is a vertical one.
        aria-orientation={beside ? 'vertical' : 'horizontal'}
        aria-valuenow={Math.round(share)}
        aria-valuemin={SMALLEST_SHARE}
        aria-valuemax={LARGEST_SHARE}
        data-dragging={dragging}
        onKeyDown={lineKey}
        onDoubleClick={() => {
          moveTo(LIST_SHARE[layout], true)
        }}
        onPointerDown={(event) => {
          if (event.button !== 0) {
            return
          }
          event.currentTarget.setPointerCapture(event.pointerId)
          grabOffset.current = shareAt(event) - share
          setDragging(true)
        }}
        onPointerMove={(event) => {
          if (dragging) {
            moveTo(shareAt(event) - grabOffset.current, false)
          }
        }}
        onPointerUp={(event) => {
          if (dragging) {
            moveTo(shareAt(event) - grabOffset.current, true)
            setDragging(false)
          }
        }}
        onLostPointerCapture={() => {
          setDragging(false)
        }}
        className={cn(
          'group flex shrink-0 touch-none items-center justify-center rounded-sm outline-none focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-inset',
          beside ? 'w-3 cursor-col-resize' : 'h-3 cursor-row-resize',
        )}
      >
        <span
          aria-hidden="true"
          className={cn(
            'rounded-full bg-border transition-colors group-hover:bg-muted-foreground group-focus-visible:bg-primary group-data-[dragging=true]:bg-primary motion-reduce:transition-none',
            beside ? 'h-10 w-1' : 'h-1 w-10',
          )}
        />
      </div>
      <div className="flex min-h-0 min-w-0 flex-1 flex-col overflow-hidden">
        <div
          ref={articleRef}
          role="region"
          aria-label="Article"
          tabIndex={0}
          className="min-h-0 flex-1 overflow-auto rounded-lg border p-4 outline-none focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-inset"
        />
      </div>
    </div>
  )
}

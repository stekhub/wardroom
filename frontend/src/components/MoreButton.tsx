import { type RefObject, useEffect, useRef } from 'react'
import { Button } from '@/components/ui/button'

/** What the button needs of a list that is loaded page by page. */
interface PagedList {
  fetchNextPage: () => Promise<unknown>
  isFetchingNextPage: boolean
  isFetchNextPageError: boolean
  error: { message: string } | null
}

/**
 * The end of a list that has more pages. The next page is loaded when the button scrolls into
 * view, a little before the end is reached, so the owner rarely sees it. When a page could not be
 * loaded, the reason is shown and only a click tries again: the button is still in view, so asking
 * by itself would repeat the request without end.
 */
export function MoreButton({
  list,
  label,
  scrollArea,
  small = false,
}: {
  list: PagedList
  label: string
  /** The element the list scrolls in; without it, the page. */
  scrollArea?: RefObject<HTMLElement | null>
  small?: boolean
}) {
  const { fetchNextPage, isFetchingNextPage, isFetchNextPageError } = list
  const button = useRef<HTMLButtonElement | null>(null)

  useEffect(() => {
    if (
      button.current === null ||
      isFetchingNextPage ||
      isFetchNextPageError ||
      typeof IntersectionObserver === 'undefined'
    ) {
      return
    }
    const observer = new IntersectionObserver(
      (entries) => {
        if (entries.some((entry) => entry.isIntersecting)) {
          void fetchNextPage()
        }
      },
      {
        root: scrollArea?.current ?? null,
        rootMargin: scrollArea === undefined ? '400px' : '200px',
      },
    )
    observer.observe(button.current)
    return () => {
      observer.disconnect()
    }
  }, [fetchNextPage, isFetchingNextPage, isFetchNextPageError, scrollArea])

  return (
    <div className="flex flex-col items-center gap-2">
      {isFetchNextPageError && !isFetchingNextPage && (
        <p role="alert" className="text-sm text-destructive">
          More could not be loaded: {list.error?.message}
        </p>
      )}
      <Button
        ref={button}
        type="button"
        variant="outline"
        size={small ? 'sm' : 'default'}
        disabled={isFetchingNextPage}
        onClick={() => void fetchNextPage()}
      >
        {isFetchingNextPage ? 'Loading…' : isFetchNextPageError ? 'Try again' : label}
      </Button>
    </div>
  )
}

import { useEffect, useRef } from 'react'
import { Link, useSearchParams } from 'react-router'
import { AuthorIcon } from '@/articles/AuthorIcon'
import { Button } from '@/components/ui/button'
import { Skeleton } from '@/components/ui/skeleton'
import { cn } from '@/lib/utils'
import { PageHeader } from '@/pages/PageHeader'
import { ReadingColumn } from '@/pages/ReadingColumn'
import { useSubscriptions } from '@/groups/subscriptionState'
import {
  searchAddress,
  type SearchResult,
  useSearchedGroupId,
  useSearchResults,
} from '@/search/searchState'
import { Time } from '@/threads/Time'
import { authorName } from '@/threads/times'

/** Results of the placeholder that stands in for the list while it loads. */
const SKELETON_RESULTS = 3

/**
 * The results of a search (spec 016): a list of articles, the best match first. Opening the page
 * marks nothing as read.
 */
export function SearchPage() {
  const [searchParams] = useSearchParams()
  const query = (searchParams.get('q') ?? '').trim()
  const groupId = useSearchedGroupId()
  const subscriptions = useSubscriptions()
  const groupName = subscriptions.data?.find((candidate) => candidate.groupId === groupId)?.name

  return (
    <ReadingColumn>
      <PageHeader title="Search results" />
      {query !== '' && (
        <p className="mb-6 text-sm text-muted-foreground">
          {groupId === null ? (
            'Results in all subscribed groups.'
          ) : (
            <>
              Results in{' '}
              <span className="break-all text-foreground">{groupName ?? 'one group'}</span>.{' '}
              <Link
                to={searchAddress(query)}
                className="rounded-sm text-primary underline underline-offset-4 outline-none focus-visible:ring-2 focus-visible:ring-ring"
              >
                Search all groups
              </Link>
            </>
          )}
        </p>
      )}
      {query === '' ? (
        <p className="text-sm text-muted-foreground">
          Type what you are looking for into the search field and press Enter.
        </p>
      ) : (
        // A new query starts with an empty list.
        <Results key={`${query}|${String(groupId)}`} query={query} groupId={groupId} />
      )}
    </ReadingColumn>
  )
}

function Results({ query, groupId }: { query: string; groupId: number | null }) {
  const results = useSearchResults(query, groupId)
  const { fetchNextPage, hasNextPage, isFetchingNextPage } = results
  const moreButton = useRef<HTMLButtonElement | null>(null)

  // More results are loaded when the end of the list scrolls into view, as in the thread list.
  useEffect(() => {
    const button = moreButton.current
    if (button === null || !hasNextPage || typeof IntersectionObserver === 'undefined') {
      return
    }
    const observer = new IntersectionObserver(
      (entries) => {
        if (entries.some((entry) => entry.isIntersecting) && !isFetchingNextPage) {
          void fetchNextPage()
        }
      },
      { rootMargin: '400px' },
    )
    observer.observe(button)
    return () => {
      observer.disconnect()
    }
  }, [fetchNextPage, hasNextPage, isFetchingNextPage])

  if (results.data === undefined) {
    if (results.error !== null && !results.isFetching) {
      return (
        <p role="alert" className="text-sm text-destructive">
          {results.error.status === 400
            ? results.error.message
            : `The search failed: ${results.error.message}`}
        </p>
      )
    }
    return (
      <div role="status" aria-label="Searching" className="flex flex-col gap-3">
        {Array.from({ length: SKELETON_RESULTS }, (_, result) => (
          <div key={result} className="rounded-xl border p-4">
            <Skeleton className="h-5 w-3/5" />
            <Skeleton className="mt-3 h-4 w-2/5" />
            <Skeleton className="mt-3 h-4 w-11/12" />
          </div>
        ))}
      </div>
    )
  }
  const found = results.data.pages.flatMap((page) => page.results)
  if (found.length === 0) {
    return (
      <p className="text-sm text-muted-foreground">
        No articles found. The text of an article is only searched once you have opened the article.
      </p>
    )
  }
  return (
    <>
      <ul aria-label="Results" className="flex flex-col gap-3">
        {found.map((result) => (
          <li key={result.articleId}>
            <ResultCard result={result} showGroup={groupId === null} />
          </li>
        ))}
      </ul>
      {hasNextPage && (
        <div className="mt-6 flex justify-center">
          <Button
            ref={moreButton}
            type="button"
            variant="outline"
            disabled={isFetchingNextPage}
            onClick={() => void fetchNextPage()}
          >
            {isFetchingNextPage ? 'Loading…' : 'Show more results'}
          </Button>
        </div>
      )}
    </>
  )
}

/**
 * One article that was found. The whole card opens its thread at that article. Subject, author,
 * group and excerpt are untrusted and shown as text only. The group is left out when one group was
 * searched, because it is the same on every card.
 */
function ResultCard({ result, showGroup }: { result: SearchResult; showGroup: boolean }) {
  const excerpt = result.excerpt ?? null
  return (
    <article className="relative rounded-xl border bg-card p-4 transition-shadow duration-150 focus-within:shadow-md hover:shadow-md motion-reduce:transition-none">
      <h2 className={cn('text-base leading-snug', result.unread ? 'font-bold' : 'font-medium')}>
        <Link
          to={`/groups/${String(result.groupId)}/threads/${String(result.threadArticleId)}?article=${String(result.articleId)}`}
          className="rounded-sm break-words outline-none after:absolute after:inset-0 after:rounded-xl focus-visible:after:ring-2 focus-visible:after:ring-ring"
        >
          {result.subject ?? '(no subject)'}
        </Link>
        {result.unread && <span className="sr-only"> (unread)</span>}
      </h2>
      <p className="mt-1.5 flex flex-wrap items-center gap-x-1.5 gap-y-1 text-sm text-muted-foreground">
        <AuthorIcon authorKey={result.authorKey ?? null} size="small" />
        <span className="max-w-64 truncate text-foreground">{authorName(result.author)}</span>
        <span aria-hidden="true">·</span>
        {showGroup && (
          <>
            <span className="break-all">{result.groupName}</span>
            <span aria-hidden="true">·</span>
          </>
        )}
        <Time millis={result.date} />
      </p>
      {excerpt !== null && (
        <p className="mt-2 line-clamp-3 text-sm break-words text-muted-foreground">
          {excerpt.map((part, index) =>
            part.match ? (
              <strong key={index} className="font-semibold text-foreground">
                {part.text}
              </strong>
            ) : (
              <span key={index}>{part.text}</span>
            ),
          )}
        </p>
      )}
    </article>
  )
}

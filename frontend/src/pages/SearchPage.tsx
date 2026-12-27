import { useEffect, useRef } from 'react'
import { Link, useSearchParams } from 'react-router'
import { ArticleCard } from '@/articles/ArticleCard'
import { articleAddress } from '@/articles/articleAddress'
import { Button } from '@/components/ui/button'
import { Skeleton } from '@/components/ui/skeleton'
import { PageHeader } from '@/pages/PageHeader'
import { ReadingColumn } from '@/pages/ReadingColumn'
import { useSubscriptions } from '@/groups/subscriptionState'
import {
  searchAddress,
  type SearchResult,
  useSearchedGroupId,
  useSearchResults,
} from '@/search/searchState'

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
 * One article that was found. The group is left out when one group was searched, because it is
 * the same on every card.
 */
function ResultCard({ result, showGroup }: { result: SearchResult; showGroup: boolean }) {
  const excerpt = result.excerpt ?? null
  return (
    <ArticleCard
      to={articleAddress(result.groupId, result.threadArticleId, result.articleId)}
      subject={result.subject}
      author={result.author}
      authorKey={result.authorKey}
      groupName={showGroup ? result.groupName : null}
      date={result.date}
      unread={result.unread}
    >
      {excerpt?.map((part, index) =>
        part.match ? (
          <strong key={index} className="font-semibold text-foreground">
            {part.text}
          </strong>
        ) : (
          <span key={index}>{part.text}</span>
        ),
      )}
    </ArticleCard>
  )
}

import { useEffect, useRef } from 'react'
import { Link } from 'react-router'
import { ArticleCard } from '@/articles/ArticleCard'
import { articleAddress } from '@/articles/articleAddress'
import { Button } from '@/components/ui/button'
import { Skeleton } from '@/components/ui/skeleton'
import { useSubscriptions } from '@/groups/subscriptionState'
import { useNewestArticles } from '@/newest/newestState'
import { PageHeader } from '@/pages/PageHeader'
import { ReadingColumn } from '@/pages/ReadingColumn'

/** Entries of the placeholder that stands in for the list while it loads. */
const SKELETON_ENTRIES = 3

/**
 * The newest articles of all subscribed groups (spec 021): single articles by their date, the
 * newest first. A card opens the thread at its article. Opening the page marks nothing as read.
 */
export function NewestPage() {
  const newest = useNewestArticles()
  const subscriptions = useSubscriptions()
  const { fetchNextPage, hasNextPage, isFetchingNextPage } = newest
  const moreButton = useRef<HTMLButtonElement | null>(null)
  const articles = newest.data?.pages.flatMap((page) => page.items)

  // More articles are loaded when the end of the list scrolls into view, as in the thread list.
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

  return (
    <ReadingColumn>
      <PageHeader title="Newest articles" />
      {articles === undefined ? (
        newest.error !== null && !newest.isFetching ? (
          <div role="alert" className="text-sm">
            <p className="text-destructive">
              The newest articles could not be loaded: {newest.error.message}
            </p>
            <Button
              type="button"
              variant="outline"
              className="mt-4"
              onClick={() => void newest.refetch()}
            >
              Try again
            </Button>
          </div>
        ) : (
          <div
            role="status"
            aria-label="Loading the newest articles"
            className="flex flex-col gap-3"
          >
            {Array.from({ length: SKELETON_ENTRIES }, (_, entry) => (
              <div key={entry} className="rounded-xl border p-4">
                <Skeleton className="h-5 w-3/5" />
                <Skeleton className="mt-3 h-4 w-2/5" />
                <Skeleton className="mt-3 h-4 w-11/12" />
              </div>
            ))}
          </div>
        )
      ) : articles.length === 0 ? (
        subscriptions.data?.length === 0 ? (
          <p className="text-sm text-muted-foreground">
            You have not subscribed to a group yet.{' '}
            <Link
              to="/discover"
              className="rounded-sm text-primary underline underline-offset-4 outline-none focus-visible:ring-2 focus-visible:ring-ring"
            >
              Discover groups
            </Link>
          </p>
        ) : (
          <p className="text-sm text-muted-foreground">
            Your subscribed groups have no articles yet.
          </p>
        )
      ) : (
        <>
          <ul aria-label="Newest articles" className="flex flex-col gap-3">
            {articles.map((article) => (
              <li key={article.articleId}>
                <ArticleCard
                  to={articleAddress(article.groupId, article.threadArticleId, article.articleId)}
                  subject={article.subject}
                  author={article.author}
                  authorKey={article.authorKey}
                  groupName={article.groupName}
                  date={article.date}
                  unread={article.unread}
                >
                  {article.excerpt}
                </ArticleCard>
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
                {isFetchingNextPage ? 'Loading…' : 'Show older articles'}
              </Button>
            </div>
          )}
        </>
      )}
    </ReadingColumn>
  )
}

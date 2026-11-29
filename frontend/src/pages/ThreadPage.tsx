import { ArrowLeft } from 'lucide-react'
import { type MouseEvent } from 'react'
import { Link, useLocation, useNavigate, useParams, useSearchParams } from 'react-router'
import { toast } from 'sonner'
import { Skeleton } from '@/components/ui/skeleton'
import {
  type Subscription,
  useReloadSubscriptions,
  useSubscriptions,
} from '@/groups/subscriptionState'
import { useNextUnread } from '@/keyboard/nextUnread'
import { GroupView } from '@/pages/GroupPage'
import { ReadingColumn } from '@/pages/ReadingColumn'
import { useOpenThread } from '@/threads/openThread'
import { ThreadActions, ThreadNotices } from '@/threads/ThreadParts'
import { ThreadArticles } from '@/threads/ThreadArticles'
import { DEFAULT_SORT, type ThreadPageState, useShownReadState } from '@/threads/threadState'
import { useClassicView } from '@/view/viewSetting'

/**
 * The thread page (spec 008): one thread with its replies nested, in the place of the thread list
 * of its group. The address can name any article of the thread; `?article=` scrolls to one of
 * them (spec 014).
 *
 * In the classic view (spec 019) the address opens the group with the thread open in the tree and
 * the article selected.
 */
export function ThreadPage() {
  const parameters = useParams()
  const groupId = Number(parameters.groupId)
  const articleId = Number(parameters.articleId)
  const subscriptions = useSubscriptions()
  const classic = useClassicView()
  const [searchParams] = useSearchParams()

  if (subscriptions.data === undefined) {
    return (
      <ReadingColumn>
        {subscriptions.isError ? (
          <p className="text-sm text-destructive">The discussion could not be loaded.</p>
        ) : (
          <ThreadSkeleton />
        )}
      </ReadingColumn>
    )
  }
  const subscription = subscriptions.data.find((candidate) => candidate.groupId === groupId)
  if (subscription === undefined) {
    return (
      <ReadingColumn>
        <h1 className="mb-2 text-xl font-semibold tracking-tight">Not a subscribed group</h1>
        <p className="text-sm text-muted-foreground">
          You are not subscribed to the group of this discussion. Find it in{' '}
          <Link to="/discover" className="font-medium text-foreground underline underline-offset-4">
            Discover groups
          </Link>{' '}
          and subscribe to it.
        </p>
      </ReadingColumn>
    )
  }
  if (classic) {
    const selectedArticleId = Number(searchParams.get('article') ?? Number.NaN)
    return (
      <GroupView
        key={articleId}
        subscription={subscription}
        sort={DEFAULT_SORT}
        openAt={{
          threadArticleId: articleId,
          articleId: Number.isInteger(selectedArticleId) ? selectedArticleId : articleId,
        }}
      />
    )
  }
  return (
    <ReadingColumn>
      <BackToGroup subscription={subscription} />
      <OpenThread key={articleId} subscription={subscription} articleId={articleId} />
    </ReadingColumn>
  )
}

/**
 * The way back to the thread list. Coming from the list, it goes back in the history, so the list
 * is at the scroll position it was left at (UI concept).
 */
function BackToGroup({ subscription }: { subscription: Subscription }) {
  const navigate = useNavigate()
  const location = useLocation()
  const cameFromList = (location.state as ThreadPageState | null)?.fromList === true

  function goBack(event: MouseEvent) {
    if (cameFromList) {
      event.preventDefault()
      void navigate(-1)
    }
  }

  return (
    <Link
      to={`/groups/${String(subscription.groupId)}`}
      onClick={goBack}
      aria-label={`Back to ${subscription.name}`}
      className="mb-4 inline-flex min-h-6 max-w-full items-center gap-1.5 rounded-sm text-sm text-muted-foreground outline-none hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring"
    >
      <ArrowLeft aria-hidden="true" className="size-4 shrink-0" />
      {/* The group name comes from the server and is shown as text only. */}
      <span className="truncate">{subscription.name}</span>
    </Link>
  )
}

function OpenThread({
  subscription,
  articleId,
}: {
  subscription: Subscription
  articleId: number
}) {
  const groupId = subscription.groupId
  const location = useLocation()
  const [searchParams] = useSearchParams()
  const pageState = location.state as ThreadPageState | null
  // "Next unread" follows the list the owner came from (spec 014).
  const listQuery = pageState?.listQuery ?? { sort: DEFAULT_SORT }
  const initialArticleId = Number(searchParams.get('article') ?? Number.NaN)
  const goToNextUnread = useNextUnread()
  const reloadSubscriptions = useReloadSubscriptions()
  const { showArticleRead, showArticleUnread } = useShownReadState()
  const { thread, markRead, ignoreThread, stopIgnoringThread, ignoreAuthorOf, showThreadAgain } =
    useOpenThread(groupId, articleId)

  if (thread.data === undefined) {
    if (thread.error === null || thread.isFetching) {
      return <ThreadSkeleton />
    }
    if (thread.error.status === 404) {
      return (
        <>
          <h1 className="mb-2 text-xl font-semibold tracking-tight">
            This discussion is no longer available
          </h1>
          <p className="text-sm text-muted-foreground">
            <Link
              to={`/groups/${String(groupId)}`}
              className="font-medium text-foreground underline underline-offset-4"
            >
              Back to the group
            </Link>
          </p>
        </>
      )
    }
    return (
      <p role="alert" className="text-sm text-destructive">
        The discussion could not be loaded: {thread.error.message}
      </p>
    )
  }

  const shownThread = thread.data
  const subject = shownThread.articles.find((article) => !article.isStub)?.subject ?? '(no subject)'

  return (
    <>
      <header className="mb-4 flex flex-wrap items-start justify-between gap-x-4 gap-y-2">
        {/* The subject comes from an article and is shown as text only. */}
        <h1 className="min-w-0 flex-1 text-xl font-semibold tracking-tight break-words">
          {subject}
        </h1>
        <ThreadActions
          thread={shownThread}
          onMarkRead={() => void markRead()}
          onIgnore={ignoreThread}
        />
      </header>
      <ThreadNotices thread={shownThread} onStopIgnoring={() => void stopIgnoringThread()} />
      <ThreadArticles
        thread={shownThread}
        onArticleRead={(article) => {
          // The unread count of a card leaves out ignored authors (spec 010).
          if ((article.otherGroup ?? null) === null && !article.ignoredAuthor) {
            showArticleRead(groupId, shownThread.rootId)
          }
        }}
        replies={{
          groupId,
          groupName: subscription.name,
          allowed: subscription.postingStatus !== 'NOT_ALLOWED',
          moderated: subscription.postingStatus === 'MODERATED',
          onPosted: () => {
            toast.success('Your post was sent')
            void showThreadAgain()
          },
        }}
        onStubFilled={() => void showThreadAgain()}
        onIgnoreAuthor={ignoreAuthorOf}
        initialArticleId={Number.isInteger(initialArticleId) ? initialArticleId : undefined}
        onNoUnreadLeft={() =>
          goToNextUnread(groupId, listQuery, shownThread.rootId, pageState?.fromList === true)
        }
        onMarkThreadRead={markRead}
        onArticleUnread={(article) => {
          if ((article.otherGroup ?? null) === null && !article.ignoredAuthor) {
            showArticleUnread(groupId, shownThread.rootId)
          }
          // The unread counts in the sidebar change.
          void reloadSubscriptions()
        }}
        onArticleGone={() => void thread.refetch()}
      />
    </>
  )
}

function ThreadSkeleton() {
  return (
    <div role="status" aria-label="Loading the discussion">
      <Skeleton className="h-6 w-2/3" />
      <div className="mt-6 flex items-center gap-2">
        <Skeleton className="size-8 rounded-full" />
        <Skeleton className="h-4 w-48" />
      </div>
      <Skeleton className="mt-3 h-4 w-11/12" />
      <Skeleton className="mt-2 h-4 w-4/5" />
    </div>
  )
}

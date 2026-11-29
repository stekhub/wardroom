import { CheckCheck, RefreshCw, SquarePen } from 'lucide-react'
import { useState } from 'react'
import { toast } from 'sonner'
import { Link, useNavigate, useParams, useSearchParams } from 'react-router'
import { api } from '@/api/client'
import { problemMessage, UNEXPECTED_ERROR } from '@/api/problem'
import { ArticlePaneSlot } from '@/classic/articlePaneSlot'
import { ClassicSplit } from '@/classic/ClassicSplit'
import { Badge } from '@/components/ui/badge'
import { LabelledIconButton } from '@/components/LabelledIconButton'
import { Button } from '@/components/ui/button'
import { Skeleton } from '@/components/ui/skeleton'
import { Tooltip, TooltipContent, TooltipTrigger } from '@/components/ui/tooltip'
import { DateView } from '@/groups/DateView'
import { endOfDay } from '@/groups/days'
import { GroupIcon } from '@/groups/GroupIcon'
import { JumpToDate } from '@/groups/JumpToDate'
import { SubscribeToggle } from '@/groups/SubscribeToggle'
import {
  type Subscription,
  useReloadSubscriptions,
  useSubscriptions,
} from '@/groups/subscriptionState'
import { cn } from '@/lib/utils'
import { ReadingColumn } from '@/pages/ReadingColumn'
import { ThreadList } from '@/threads/ThreadList'
import type { OpenAt } from '@/threads/ThreadRows'
import { DEFAULT_SORT, type Sort, SORTS, useShownReadState } from '@/threads/threadState'
import { useClassicLayout, useClassicView } from '@/view/viewSetting'

/**
 * The group view (UI concept): its header, with the large group icon, the name, the badges, the
 * subscribe toggle, the refresh button, the date picker (spec 005) and "Mark all as read"
 * (spec 004), and below it the threads of the group (spec 008). With `?until=YYYY-MM-DD` it is the
 * date view; otherwise `?sort=` chooses the order.
 */
export function GroupPage() {
  const groupId = Number(useParams().groupId)
  const [searchParams] = useSearchParams()
  const subscriptions = useSubscriptions()
  const day = searchParams.get('until')
  const until = day === null ? undefined : endOfDay(day)
  const sortInAddress = searchParams.get('sort')
  const sort = SORTS.find((candidate) => candidate === sortInAddress) ?? DEFAULT_SORT

  if (subscriptions.data === undefined) {
    if (subscriptions.isError) {
      return (
        <ReadingColumn>
          <p className="text-sm text-destructive">The group could not be loaded.</p>
        </ReadingColumn>
      )
    }
    return (
      <ReadingColumn>
        <div aria-hidden="true" className="flex items-center gap-4">
          <Skeleton className="size-16 rounded-full" />
          <Skeleton className="h-6 w-64 max-w-full" />
        </div>
      </ReadingColumn>
    )
  }
  const subscription = subscriptions.data.find((candidate) => candidate.groupId === groupId)
  if (subscription === undefined) {
    return (
      <ReadingColumn>
        <h1 className="mb-2 text-xl font-semibold tracking-tight">Not a subscribed group</h1>
        <p className="text-sm text-muted-foreground">
          You are not subscribed to this group. Find it in{' '}
          <Link to="/discover" className="font-medium text-foreground underline underline-offset-4">
            Discover groups
          </Link>{' '}
          and subscribe to it.
        </p>
      </ReadingColumn>
    )
  }
  return (
    <GroupView
      subscription={subscription}
      sort={sort}
      date={day !== null && until !== undefined ? { day, until } : undefined}
    />
  )
}

interface GroupViewProps {
  subscription: Subscription
  sort: Sort
  /** The day of the date view; without it, the thread list in the order of `sort`. */
  date?: { day: string; until: number }
  /** In the classic view: the thread to open and the article to select (spec 019). */
  openAt?: OpenAt
}

/**
 * The header of a group and its threads. In the classic view (spec 019) it fills the height of the
 * window: the list of the group with a compact header, and the selected article beside or below
 * it, each scrolling on its own. Otherwise the view is a reading column.
 */
export function GroupView({ subscription, sort, date, openAt }: GroupViewProps) {
  const classic = useClassicView()
  const layout = useClassicLayout()
  const groupId = subscription.groupId
  // The element the classic view draws the selected article into.
  const [articlePane, setArticlePane] = useState<HTMLElement | null>(null)
  const content = (
    <>
      <GroupHeader subscription={subscription} compact={classic} />
      {date !== undefined ? (
        <DateView key={date.day} subscription={subscription} day={date.day} until={date.until} />
      ) : (
        <ThreadList
          key={`${String(groupId)}:${sort}`}
          subscription={subscription}
          sort={sort}
          openAt={openAt}
        />
      )}
    </>
  )
  if (classic) {
    return (
      <ArticlePaneSlot.Provider value={articlePane}>
        {/* The height of the window without the top bar. */}
        <div className="h-[calc(100svh-3rem)] min-h-[36rem] p-4">
          {/* Each layout has its own split, so the other one starts anew. */}
          <ClassicSplit key={layout} layout={layout} list={content} articleRef={setArticlePane} />
        </div>
      </ArticlePaneSlot.Provider>
    )
  }
  return <ReadingColumn>{content}</ReadingColumn>
}

/**
 * The group name comes from the server and is shown as text only.
 *
 * @param compact the header of the classic view: a small icon and name, and buttons without labels
 */
function GroupHeader({ subscription, compact }: { subscription: Subscription; compact: boolean }) {
  const navigate = useNavigate()
  const reloadSubscriptions = useReloadSubscriptions()
  const { showGroupRead } = useShownReadState()

  async function markAllRead() {
    const { response } = await api.POST('/api/groups/{groupId}/mark-all-read', {
      params: { path: { groupId: subscription.groupId } },
    })
    if (response.ok) {
      showGroupRead(subscription.groupId)
    } else if (response.status !== 401) {
      toast.error(UNEXPECTED_ERROR)
    }
    await reloadSubscriptions()
  }

  /** The synchronization runs in the background; the subscription list says how it goes. */
  async function synchronize() {
    const { error, response } = await api.POST('/api/groups/{groupId}/sync', {
      params: { path: { groupId: subscription.groupId } },
    })
    if (!response.ok && response.status !== 401) {
      toast.error(problemMessage(error, UNEXPECTED_ERROR))
    }
    await reloadSubscriptions()
  }

  const synchronizing = subscription.sync.running

  return (
    <header
      className={cn(
        'flex flex-wrap items-center',
        compact ? 'mb-2 gap-x-2 gap-y-1' : 'mb-6 gap-x-4 gap-y-3',
      )}
    >
      <GroupIcon
        name={subscription.name}
        description={subscription.description}
        size={compact ? 'small' : 'large'}
      />
      {/* Narrow, the name keeps its room and its lines, and the buttons move below it. */}
      <div className="min-w-0 flex-1 max-md:min-w-40">
        <h1
          className={cn(
            'truncate font-semibold tracking-tight max-md:break-all max-md:whitespace-normal',
            compact ? 'text-base' : 'text-xl',
          )}
          title={subscription.name}
        >
          {subscription.name}
        </h1>
        <div className="mt-1 flex flex-wrap gap-2 empty:hidden">
          {subscription.postingStatus === 'MODERATED' && <Badge variant="outline">Moderated</Badge>}
          {subscription.postingStatus === 'NOT_ALLOWED' && (
            <Badge variant="outline">No posting</Badge>
          )}
          {subscription.removed && <Badge variant="outline">Removed from the server</Badge>}
        </div>
      </div>
      <div className={cn('flex flex-wrap items-center', compact ? 'gap-0.5' : 'gap-2')}>
        <SubscribeToggle
          groupId={subscription.groupId}
          groupName={subscription.name}
          subscribed
          onUnsubscribed={() => {
            // Without a subscription the group has no view (spec 004).
            void navigate('/discover')
          }}
        />
        <Tooltip>
          <TooltipTrigger asChild>
            <Button
              type="button"
              variant="ghost"
              size="icon-sm"
              aria-label={synchronizing ? 'Synchronizing' : 'Refresh'}
              onClick={() => void synchronize()}
            >
              <RefreshCw
                className={synchronizing ? 'animate-spin motion-reduce:animate-none' : undefined}
              />
            </Button>
          </TooltipTrigger>
          <TooltipContent>{synchronizing ? 'Synchronizing…' : 'Refresh'}</TooltipContent>
        </Tooltip>
        <JumpToDate groupId={subscription.groupId} />
        {subscription.postingStatus !== 'NOT_ALLOWED' && (
          <LabelledIconButton
            icon={<SquarePen />}
            label="New discussion"
            iconOnly={compact}
            variant={compact ? 'ghost' : 'outline'}
            to={`/groups/${String(subscription.groupId)}/new`}
          />
        )}
        <LabelledIconButton
          icon={<CheckCheck />}
          label="Mark all as read"
          iconOnly={compact}
          variant={compact ? 'ghost' : 'outline'}
          onClick={() => void markAllRead()}
        />
      </div>
    </header>
  )
}

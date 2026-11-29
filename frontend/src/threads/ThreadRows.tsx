import type { ReactNode } from 'react'
import { ClassicThreads } from '@/classic/ClassicThreads'
import type { Subscription } from '@/groups/subscriptionState'
import { ThreadCards } from '@/threads/ThreadCards'
import type { ThreadListQuery, useThreadList } from '@/threads/threadState'
import { useClassicView } from '@/view/viewSetting'

/** The thread to open in the tree of the classic view, and the article to select (spec 019). */
export interface OpenAt {
  /** Any article of the thread. */
  threadArticleId: number
  articleId: number
}

export interface ThreadRowsProps {
  subscription: Subscription
  list: ReturnType<typeof useThreadList>
  /** What the list was asked for; "next unread" follows the same order and limits (spec 014). */
  listQuery: ThreadListQuery
  /** Shown instead of the threads when the list has none. */
  empty: ReactNode
  /** Shown below the last thread once every page is loaded. */
  end: ReactNode
  openAt?: OpenAt
}

/**
 * The threads of a list in the view the owner chose: cards (spec 008), or the tree with the
 * article below it (spec 019).
 */
export function ThreadRows({ subscription, list, listQuery, empty, end, openAt }: ThreadRowsProps) {
  const classic = useClassicView()
  if (classic) {
    return (
      <ClassicThreads
        subscription={subscription}
        list={list}
        listQuery={listQuery}
        empty={empty}
        end={end}
        openAt={openAt}
      />
    )
  }
  return (
    <ThreadCards
      groupId={subscription.groupId}
      list={list}
      listQuery={listQuery}
      empty={empty}
      end={end}
    />
  )
}

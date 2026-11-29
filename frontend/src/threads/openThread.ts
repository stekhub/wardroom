import { useQuery, useQueryClient } from '@tanstack/react-query'
import { toast } from 'sonner'
import { UNEXPECTED_ERROR } from '@/api/problem'
import { type IgnoreRule, useIgnoring } from '@/ignoring/ignoreState'
import {
  fetchThread,
  type RequestFailure,
  type Thread,
  type ThreadArticle,
  threadKey,
  useShownReadState,
} from '@/threads/threadState'

/** How a thread that is shown is asked for and kept; the tree of the classic view uses the same. */
export function openThreadQuery(groupId: number, articleId: number) {
  return {
    queryKey: threadKey(groupId, articleId),
    queryFn: () => fetchThread(groupId, articleId),
    // The thread stays as it is while it is read; opening it again asks again.
    staleTime: Infinity,
    gcTime: 0,
    retry: false,
    refetchOnWindowFocus: false,
    refetchOnReconnect: false,
  } as const
}

/**
 * A thread that is shown, on the thread page (spec 008) or in the classic view (spec 019), and
 * what its buttons do. Changes are shown in the loaded thread without asking for it again.
 *
 * @param articleId any article of the thread
 */
export function useOpenThread(groupId: number, articleId: number) {
  const queryClient = useQueryClient()
  const { markThreadRead } = useShownReadState()
  const { ignore, stopIgnoring } = useIgnoring()
  const key = threadKey(groupId, articleId)
  const thread = useQuery<Thread, RequestFailure>(openThreadQuery(groupId, articleId))

  function change(changed: (shown: Thread) => Thread) {
    queryClient.setQueryData<Thread>(key, (shown) => (shown === undefined ? shown : changed(shown)))
  }

  /** "Mark thread as read"; says whether the backend did it. */
  async function markRead(): Promise<boolean> {
    const rootId = thread.data?.rootId
    if (rootId === undefined) {
      return false
    }
    if (!(await markThreadRead(groupId, articleId, rootId))) {
      toast.error(UNEXPECTED_ERROR)
      return false
    }
    change((shown) => ({
      ...shown,
      articles: shown.articles.map((article) =>
        article.isStub || (article.otherGroup ?? null) !== null
          ? article
          : { ...article, read: true },
      ),
    }))
    return true
  }

  /** Shows the thread as ignored by the rule, or as not ignored. */
  function showThreadIgnored(rule: IgnoreRule | null) {
    change((shown) => ({
      ...shown,
      ignored: rule !== null,
      ignoreRuleIds: rule === null ? [] : [rule.id],
    }))
  }

  function ignoreThread() {
    void ignore('THREAD', articleId, showThreadIgnored)
  }

  async function stopIgnoringThread() {
    if (await stopIgnoring(thread.data?.ignoreRuleIds ?? [])) {
      showThreadIgnored(null)
    } else {
      toast.error(UNEXPECTED_ERROR)
    }
  }

  /** Every article of the author in the thread is shown as ignored, or as before. */
  function ignoreAuthorOf(article: ThreadArticle) {
    const authorKey = article.authorKey ?? null
    void ignore('AUTHOR', article.id, (rule) => {
      change((shown) => ({
        ...shown,
        articles: shown.articles.map((candidate) =>
          (candidate.authorKey ?? null) === authorKey
            ? { ...candidate, ignoredAuthor: rule !== null }
            : candidate,
        ),
      }))
    })
  }

  /** Shows one article of the thread as read or as unread. */
  function showArticleReadState(shownArticleId: number, read: boolean) {
    change((shown) => ({
      ...shown,
      articles: shown.articles.map((article) =>
        article.id === shownArticleId ? { ...article, read } : article,
      ),
    }))
  }

  /**
   * Asks for the thread again and keeps the unread markers: after a stub was fetched, whose author,
   * date and maybe place in the thread are known now, and after a reply was sent.
   */
  async function showThreadAgain() {
    let current: Thread
    try {
      current = await fetchThread(groupId, articleId)
    } catch {
      // The thread stays as it is shown.
      return
    }
    queryClient.setQueryData<Thread>(key, (shown) => {
      // An article that is shown as unread keeps its marker.
      const shownAsNew = new Set(
        shown?.articles.filter((article) => !article.isStub && !article.read).map(({ id }) => id),
      )
      return {
        ...current,
        articles: current.articles.map((article) =>
          shownAsNew.has(article.id) ? { ...article, read: false } : article,
        ),
      }
    })
  }

  return {
    thread,
    markRead,
    ignoreThread,
    stopIgnoringThread,
    ignoreAuthorOf,
    showArticleReadState,
    showThreadAgain,
  }
}

/** Whether the thread has an article of this group that is not read. */
export function hasUnreadInGroup(thread: Thread): boolean {
  return thread.articles.some(
    (article) => !article.isStub && !article.read && (article.otherGroup ?? null) === null,
  )
}

import { useQueries, useQueryClient } from '@tanstack/react-query'
import { ArrowDown, ArrowUp, ChevronDown, ChevronRight, EyeOff } from 'lucide-react'
import { type KeyboardEvent, type RefObject, useContext, useEffect, useRef, useState } from 'react'
import { createPortal } from 'react-dom'
import { Link, useNavigate } from 'react-router'
import { toast } from 'sonner'
import { UNEXPECTED_ERROR } from '@/api/problem'
import { AuthorIcon } from '@/articles/AuthorIcon'
import { ArticlePaneSlot } from '@/classic/articlePaneSlot'
import { Button } from '@/components/ui/button'
import { Skeleton } from '@/components/ui/skeleton'
import { useReloadSubscriptions } from '@/groups/subscriptionState'
import { useNextUnread } from '@/keyboard/nextUnread'
import { scrollBehavior, useShortcuts } from '@/keyboard/shortcuts'
import { cn } from '@/lib/utils'
import { afterDraft } from '@/posting/draftGuard'
import { openThreadQuery, useOpenThread } from '@/threads/openThread'
import { ThreadActions, ThreadNotices } from '@/threads/ThreadParts'
import { ThreadArticles } from '@/threads/ThreadArticles'
import type { ThreadRowsProps } from '@/threads/ThreadRows'
import {
  DEFAULT_SORT,
  fetchThread,
  isUnreadInGroup,
  RequestFailure,
  type Sort,
  type Thread,
  type ThreadArticle,
  type ThreadCard,
  threadKey,
  useShownReadState,
} from '@/threads/threadState'
import { Time } from '@/threads/Time'
import { authorName } from '@/threads/times'
import { useThreadTable } from '@/view/viewSetting'

/** Rows of the placeholder that stands in for the tree while it loads. */
const SKELETON_ROWS = 6

/** Indentation grows up to this level; deeper replies are shown at it. The list is a narrow column. */
const MAX_INDENT = 4

/** In the table the subject has more room, so replies are indented further. */
const MAX_INDENT_IN_TABLE = 8

/** The columns of the table: the subject takes what the other columns leave. */
const TABLE_COLUMNS =
  'grid grid-cols-[minmax(0,1fr)_20rem_9rem_4rem_4rem] items-center gap-x-3 pr-3'

/** Subject, author, date, unread and replies. */
const TABLE_COLUMN_COUNT = 5

/** How many more pages of the list are loaded to find the thread that "next unread" leads to. */
const PAGES_TO_FIND_A_THREAD = 3

/** What stays visible of the screen before when `Space` scrolls the article, so the owner keeps the place. */
const SPACE_OVERLAP_PIXELS = 48

/** The article that is shown below the tree, and its thread. */
interface Selection {
  rootId: number
  articleId: number
}

/** One row of the tree: a thread, an article below an open thread, or the state of a thread that loads. */
interface TreeRow {
  key: string
  kind: 'thread' | 'article' | 'loading' | 'failed'
  rootId: number
  /** The article the row stands for; `null` for a row that only says how the thread loads. */
  articleId: number | null
  /** 1 for a thread, 2 for a reply to its first article. */
  level: number
  subject: string
  author: string
  date: number | null
  /** The key the author icon is derived from; `null` for an article that is not available. */
  authorKey: string | null
  unread: boolean
  /** Written by an author the owner ignores (spec 010). */
  ignoredAuthor: boolean
  /** A thread with replies can be opened and closed. */
  expandable: boolean
  open: boolean
  /** The replies of a closed thread. */
  replyCount: number
  /** The unread articles of a closed thread. */
  unreadCount: number
  failure?: RequestFailure
}

function threadRowKey(rootId: number) {
  return `t${String(rootId)}`
}

function articleRowKey(articleId: number) {
  return `a${String(articleId)}`
}

/** The card of a thread that the list has not loaded, built from the thread itself. */
function cardOf(thread: Thread): ThreadCard | null {
  const cardArticle = thread.articles.find((article) => !article.isStub) ?? thread.articles[0]
  if (cardArticle === undefined) {
    return null
  }
  const inGroup = thread.articles.filter(
    (article) => !article.isStub && (article.otherGroup ?? null) === null,
  )
  return {
    rootId: thread.rootId,
    cardArticleId: cardArticle.id,
    subject: cardArticle.subject,
    from: cardArticle.from,
    authorKey: cardArticle.authorKey,
    date: cardArticle.date,
    excerpt: null,
    messageCount: inGroup.length,
    latestActivity: null,
    unreadCount: inGroup.filter((article) => isUnreadInGroup(article, article.read)).length,
  }
}

function articleRow(rootId: number, article: ThreadArticle, level: number): TreeRow {
  return {
    key: level === 1 ? threadRowKey(rootId) : articleRowKey(article.id),
    kind: level === 1 ? 'thread' : 'article',
    rootId,
    articleId: article.id,
    level,
    subject: article.subject ?? '(no subject)',
    author: article.isStub ? 'Not available locally' : authorName(article.from),
    date: article.date ?? null,
    authorKey: article.isStub ? null : (article.authorKey ?? null),
    unread: isUnreadInGroup(article, article.read),
    ignoredAuthor: article.ignoredAuthor,
    expandable: false,
    open: false,
    replyCount: 0,
    unreadCount: 0,
  }
}

/**
 * The classic view of a thread list (spec 019): a compact tree of the threads, and beside or below
 * it the article that is selected. The tree and the article scroll on their own. Beside the
 * article, a row has two lines: the subject, and below it the author, the date and the number of
 * replies. Above the article the tree has the width for a table: a row has one line, with a
 * column for each of them.
 *
 * A thread is closed at first; its row stands for the card article. Opening it loads the thread
 * and shows its articles nested below. The tree is a WAI-ARIA tree grid: the arrow keys move
 * through the rows and show the article of the row they reach, right opens a thread and left
 * closes it.
 * The keys of spec 014 work on the selection: `N` and `Space` go to the next unread article, `J`
 * and `K` select the next and the previous row, `R` replies and `C` marks the thread as read.
 */
export function ClassicThreads({
  subscription,
  list,
  listQuery,
  empty,
  end,
  openAt,
}: ThreadRowsProps) {
  const groupId = subscription.groupId
  const navigate = useNavigate()
  const queryClient = useQueryClient()
  const reloadSubscriptions = useReloadSubscriptions()
  const { fetchNextPage, hasNextPage, isFetchingNextPage } = list
  const [openRootIds, setOpenRootIds] = useState<ReadonlySet<number>>(() => new Set())
  const [selection, setSelection] = useState<Selection | null>(null)
  const [activeKey, setActiveKey] = useState<string | null>(null)
  // Threads that are shown although the list has not loaded them: the one of the address, and one
  // that "next unread" led to.
  const [extraCards, setExtraCards] = useState<readonly ThreadCard[]>([])
  const [openAtFailure, setOpenAtFailure] = useState<RequestFailure | null>(null)
  const tree = useRef<HTMLDivElement | null>(null)
  // The article pane: the element beside the list, or the one drawn here without it.
  const paneSlot = useContext(ArticlePaneSlot)
  const table = useThreadTable()
  const ownPane = useRef<HTMLDivElement | null>(null)
  const moreButton = useRef<HTMLButtonElement | null>(null)
  // The row that becomes active gets the keyboard focus once it is drawn.
  const focusActiveRow = useRef(false)
  const selectedThread = useRef<SelectedThreadActions | null>(null)

  const listCards = list.data?.pages.flatMap((page) => page.items) ?? []
  const listedRootIds = new Set(listCards.map((card) => card.rootId))
  const cards = [...extraCards.filter((card) => !listedRootIds.has(card.rootId)), ...listCards]

  // The threads whose articles the tree or the article pane needs.
  const neededRootIds = [...new Set([...openRootIds, ...(selection ? [selection.rootId] : [])])]
    .filter((rootId) => cards.some((card) => card.rootId === rootId))
    .sort((first, second) => first - second)
  const threadQueries = useQueries({
    queries: neededRootIds.map((rootId) => openThreadQuery(groupId, rootId)),
  })
  const threads = new Map(neededRootIds.map((rootId, index) => [rootId, threadQueries[index]]))

  const rows: TreeRow[] = []
  for (const card of cards) {
    const query = threads.get(card.rootId)
    const thread = query?.data
    const open = openRootIds.has(card.rootId)
    const first = thread?.articles[0]
    // A loaded thread knows best what is left to read in it.
    const unreadCount =
      thread === undefined
        ? card.unreadCount
        : thread.articles.filter((article) => isUnreadInGroup(article, article.read)).length
    if (open && thread !== undefined && first !== undefined) {
      rows.push({
        ...articleRow(card.rootId, first, 1),
        // A stub has no subject of its own; the thread is known by the one of its card.
        subject: first.isStub
          ? (card.subject ?? '(no subject)')
          : (first.subject ?? '(no subject)'),
        expandable: thread.articles.length > 1,
        open: true,
      })
      for (const article of thread.articles.slice(1)) {
        rows.push(articleRow(card.rootId, article, article.depth + 1))
      }
      continue
    }
    rows.push({
      key: threadRowKey(card.rootId),
      kind: 'thread',
      rootId: card.rootId,
      articleId: card.cardArticleId,
      level: 1,
      subject: card.subject ?? '(no subject)',
      author: authorName(card.from),
      date: card.date ?? null,
      authorKey: card.authorKey ?? null,
      unread: unreadCount > 0,
      ignoredAuthor: false,
      expandable: card.messageCount > 1 || (thread?.articles.length ?? 0) > 1,
      open,
      replyCount: Math.max(0, card.messageCount - 1),
      unreadCount,
    })
    if (open && query !== undefined) {
      const failure = query.error as RequestFailure | null
      rows.push({
        key: `s${String(card.rootId)}`,
        kind: failure !== null && !query.isFetching ? 'failed' : 'loading',
        rootId: card.rootId,
        articleId: null,
        level: 2,
        subject: '',
        author: '',
        date: null,
        authorKey: null,
        unread: false,
        ignoredAuthor: false,
        expandable: false,
        open: false,
        replyCount: 0,
        unreadCount: 0,
        failure: failure ?? undefined,
      })
    }
  }
  const articleRows = rows.filter((row) => row.articleId !== null)
  const selectedKey =
    selection === null
      ? null
      : (articleRows.find((row) => row.articleId === selection.articleId)?.key ??
        threadRowKey(selection.rootId))
  // The row the Tab key reaches: the one that was active last, otherwise the selected or the first.
  const tabKey =
    articleRows.find((row) => row.key === activeKey)?.key ?? selectedKey ?? articleRows[0]?.key

  // What happens later reads the tree as it is then.
  const latest = useRef({ cards, selection })
  useEffect(() => {
    latest.current = { cards, selection }
  })

  function select(row: TreeRow, focus: boolean) {
    if (row.articleId === null) {
      return
    }
    const articleId = row.articleId
    const show = () => {
      focusActiveRow.current = focus
      setActiveKey(row.key)
      setSelection({ rootId: row.rootId, articleId })
    }
    if (articleId === selection?.articleId) {
      show()
    } else {
      // Another article takes the place of the one a reply may be written to (spec 009, "Drafts").
      afterDraft(show)
    }
  }

  function setOpen(rootId: number, open: boolean) {
    setOpenRootIds((opened) => {
      const changed = new Set(opened)
      if (open) {
        changed.add(rootId)
      } else {
        changed.delete(rootId)
      }
      return changed
    })
  }

  /**
   * Shows a thread in the tree, open, with one of its articles selected: the first unread one, or
   * the one that is asked for. A thread the list has not loaded is looked for on its next pages
   * and otherwise shown at the top.
   */
  async function showThread(thread: Thread, articleId?: number) {
    let listed = latest.current.cards.some((card) => card.rootId === thread.rootId)
    for (let page = 0; !listed && page < PAGES_TO_FIND_A_THREAD; page++) {
      const loaded = await fetchNextPage()
      if (!loaded.hasNextPage && loaded.data === undefined) {
        break
      }
      listed =
        loaded.data?.pages.some((loadedPage) =>
          loadedPage.items.some((card) => card.rootId === thread.rootId),
        ) ?? false
      if (!loaded.hasNextPage) {
        break
      }
    }
    const card = listed ? null : cardOf(thread)
    if (card !== null) {
      setExtraCards((extra) =>
        extra.some((shown) => shown.rootId === card.rootId) ? extra : [card, ...extra],
      )
    }
    const target =
      thread.articles.find((article) => article.id === articleId) ??
      thread.articles.find((article) => isUnreadInGroup(article, article.read)) ??
      thread.articles[0]
    if (target === undefined) {
      return
    }
    const show = () => {
      setOpen(thread.rootId, true)
      focusActiveRow.current = true
      setActiveKey(
        target.id === thread.articles[0]?.id
          ? threadRowKey(thread.rootId)
          : articleRowKey(target.id),
      )
      setSelection({ rootId: thread.rootId, articleId: target.id })
    }
    if (target.id === latest.current.selection?.articleId) {
      show()
    } else {
      afterDraft(show)
    }
  }
  /** Shows a thread that was just asked for; the tree and the article pane use what came back. */
  async function showFetchedThread(thread: Thread, articleId?: number) {
    queryClient.setQueryData(threadKey(groupId, thread.rootId), thread)
    await showThread(thread, articleId)
  }
  const showFetchedThreadNow = useRef(showFetchedThread)
  useEffect(() => {
    showFetchedThreadNow.current = showFetchedThread
  })

  // The address of a thread page opens that thread in the tree, with its article selected.
  const openAtThreadArticleId = openAt?.threadArticleId
  const openAtArticleId = openAt?.articleId
  useEffect(() => {
    if (openAtThreadArticleId === undefined) {
      return
    }
    let stopped = false
    fetchThread(groupId, openAtThreadArticleId).then(
      (thread) => {
        if (!stopped) {
          void showFetchedThreadNow.current(thread, openAtArticleId)
        }
      },
      (failure: unknown) => {
        if (!stopped) {
          setOpenAtFailure(
            failure instanceof RequestFailure ? failure : new RequestFailure(UNEXPECTED_ERROR, 0),
          )
        }
      },
    )
    return () => {
      stopped = true
    }
  }, [groupId, openAtThreadArticleId, openAtArticleId])

  const goToNextUnread = useNextUnread(async (_groupId, threadArticleId) => {
    await showFetchedThread(await fetchThread(groupId, threadArticleId))
  })

  /** `N`: the next unread article of the selected thread, then the next thread, then the next group. */
  async function nextUnread() {
    const selected = latest.current.selection
    // The thread as it is shown now; a change made a moment ago, as by `C`, counts.
    const thread =
      selected === null
        ? undefined
        : queryClient.getQueryData<Thread>(threadKey(groupId, selected.rootId))
    if (selected !== null && thread !== undefined) {
      const index = thread.articles.findIndex((article) => article.id === selected.articleId)
      const target = thread.articles
        .slice(index + 1)
        .find((article) => isUnreadInGroup(article, article.read))
      if (target !== undefined) {
        await showThread(thread, target.id)
        return
      }
    }
    const onlyHere = await goToNextUnread(groupId, listQuery, selected?.rootId)
    if (!onlyHere) {
      return
    }
    // Only the selected thread still has unread articles, above the selected one.
    const target = thread?.articles.find((article) => isUnreadInGroup(article, article.read))
    if (thread === undefined || target === undefined) {
      toast('No unread articles')
    } else {
      await showThread(thread, target.id)
    }
  }

  /** A column header that stands for a sort order shows the group in it, as "Sort by" does. */
  function sortBy(sort: Sort) {
    void navigate(`/groups/${String(groupId)}${sort === DEFAULT_SORT ? '' : `?sort=${sort}`}`)
  }

  /** `J` and `K`: the next or the previous row is selected; without a selection, the first. */
  function step(by: 1 | -1) {
    const from = articleRows.findIndex((row) => row.key === (selectedKey ?? activeKey))
    const target = from === -1 ? articleRows[0] : articleRows[from + by]
    if (target !== undefined) {
      select(target, true)
    }
  }

  useShortcuts({
    n: () => void nextUnread(),
    ' ': () => {
      const article = paneSlot ?? ownPane.current
      if (
        article === null ||
        article.scrollTop + article.clientHeight >= article.scrollHeight - 2
      ) {
        void nextUnread()
      } else {
        article.scrollBy({
          top: article.clientHeight - SPACE_OVERLAP_PIXELS,
          behavior: scrollBehavior(),
        })
      }
    },
    j: () => {
      step(1)
    },
    k: () => {
      step(-1)
    },
    c: () => {
      void selectedThread.current?.markRead().then((done) => {
        if (done) {
          void nextUnread()
        }
      })
    },
  })

  /** The keys of a tree grid. The rows that only say how a thread loads are passed over. */
  function treeKey(event: KeyboardEvent<HTMLDivElement>) {
    if (event.ctrlKey || event.altKey || event.metaKey || event.shiftKey) {
      return
    }
    const rowElement = (event.target as HTMLElement).closest<HTMLElement>('[data-row-key]')
    // A key in a button of a row belongs to the button.
    if (rowElement === null || event.target !== rowElement) {
      return
    }
    const index = articleRows.findIndex((row) => row.key === rowElement.dataset.rowKey)
    const row = articleRows[index]
    if (row === undefined) {
      return
    }
    // The row a key reaches is selected, so its article is shown, as classic newsreaders do.
    function moveTo(target: TreeRow | undefined) {
      if (target !== undefined) {
        select(target, true)
      }
    }
    switch (event.key) {
      case 'ArrowDown':
        moveTo(articleRows[index + 1])
        break
      case 'ArrowUp':
        moveTo(articleRows[index - 1])
        break
      case 'Home':
        moveTo(articleRows[0])
        break
      case 'End':
        moveTo(articleRows.at(-1))
        break
      case 'ArrowRight':
        if (row.kind === 'thread' && row.expandable && !row.open) {
          setOpen(row.rootId, true)
        } else if (row.kind === 'thread' && row.open) {
          moveTo(articleRows[index + 1]?.rootId === row.rootId ? articleRows[index + 1] : undefined)
        }
        break
      case 'ArrowLeft':
        if (row.kind === 'thread' && row.open) {
          setOpen(row.rootId, false)
        } else if (row.kind === 'article') {
          // The article it answers: the nearest row above that is less indented.
          moveTo(
            articleRows
              .slice(0, index)
              .reverse()
              .find((candidate) => candidate.level < row.level),
          )
        }
        break
      case 'Enter':
        select(row, true)
        break
      default:
        return
    }
    event.preventDefault()
  }

  // The row that becomes active is scrolled into view and, after a key, gets the focus. A row of
  // a thread that is still loading is drawn later, so the rows are looked at again when their
  // number changes. A row that was scrolled to is left alone after that: opening another thread
  // must not move the list back to it.
  const rowCount = rows.length
  const scrolledToKey = useRef<string | null>(null)
  useEffect(() => {
    if (activeKey === null) {
      scrolledToKey.current = null
      return
    }
    const rowElement = tree.current?.querySelector<HTMLElement>(`[data-row-key="${activeKey}"]`)
    if (rowElement == null) {
      return
    }
    if (scrolledToKey.current !== activeKey) {
      scrolledToKey.current = activeKey
      rowElement.scrollIntoView({ block: 'nearest' })
    }
    if (focusActiveRow.current) {
      focusActiveRow.current = false
      rowElement.focus({ preventScroll: true })
    }
  }, [activeKey, rowCount])

  // Another article starts at its top.
  const selectedArticleId = selection?.articleId
  useEffect(() => {
    ;(paneSlot ?? ownPane.current)?.scrollTo({ top: 0 })
  }, [selectedArticleId, paneSlot])

  // The next page is loaded when the end of the loaded rows scrolls into view, as with the cards.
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
      { root: tree.current, rootMargin: '200px' },
    )
    observer.observe(button)
    return () => {
      observer.disconnect()
    }
  }, [fetchNextPage, hasNextPage, isFetchingNextPage])

  const groupGone = list.error?.status === 404
  useEffect(() => {
    if (groupGone) {
      // The group was unsubscribed while it was open (spec 008, "Error handling").
      void reloadSubscriptions()
      void navigate('/discover')
    }
  }, [groupGone, navigate, reloadSubscriptions])

  if (list.data === undefined) {
    if (list.error !== null && !list.isFetching) {
      return (
        <p role="alert" className="text-sm text-destructive">
          The discussions could not be loaded: {list.error.message}
        </p>
      )
    }
    return (
      <div role="status" aria-label="Loading the discussions" className="flex flex-col gap-2">
        {Array.from({ length: SKELETON_ROWS }, (_, row) => (
          <Skeleton key={row} className="h-6 w-full" />
        ))}
      </div>
    )
  }

  const article =
    selection !== null ? (
      <SelectedThread
        // Another article starts anew; the same one stays as it is while its thread changes.
        key={selection.articleId}
        subscription={subscription}
        selection={selection}
        actionsRef={selectedThread}
      />
    ) : openAtFailure !== null ? (
      <p role="alert" className="text-sm text-muted-foreground">
        {openAtFailure.status === 404 ? (
          <>
            This discussion is no longer available.{' '}
            <Link
              to={`/groups/${String(groupId)}`}
              className="font-medium text-foreground underline underline-offset-4"
            >
              Back to the group
            </Link>
          </>
        ) : (
          `The discussion could not be loaded: ${openAtFailure.message}`
        )}
      </p>
    ) : (
      <p className="text-sm text-muted-foreground">Select an article to read it.</p>
    )

  return (
    <div className="flex min-h-0 flex-1 flex-col gap-3">
      <div
        ref={tree}
        className="min-h-0 flex-1 overflow-auto rounded-lg border bg-card"
        data-classic-tree=""
      >
        {cards.length === 0 ? (
          <div className="p-4">{empty}</div>
        ) : (
          <div role="treegrid" aria-label="Threads" onKeyDown={treeKey} className="text-sm">
            {table && (
              <div
                role="row"
                className={cn(
                  TABLE_COLUMNS,
                  'sticky top-0 z-10 h-8 border-b bg-card text-xs font-medium text-muted-foreground',
                )}
              >
                {/* As far in as the subjects, after the arrow and the dot of a row. */}
                <div role="columnheader" className="pl-12">
                  Subject
                </div>
                <div role="columnheader">Author</div>
                <SortHeader
                  label="Date"
                  descending="newest"
                  ascending="oldest"
                  shownSort={listQuery.sort}
                  onSort={sortBy}
                />
                <div role="columnheader" className="text-right">
                  Unread
                </div>
                <SortHeader
                  label="Replies"
                  descending="discussed"
                  ascending="least-discussed"
                  shownSort={listQuery.sort}
                  onSort={sortBy}
                  alignRight
                />
              </div>
            )}
            {rows.map((row) =>
              row.articleId === null ? (
                <div key={row.key} role="row" aria-level={row.level} className="flex min-h-8">
                  <div
                    role="gridcell"
                    aria-colspan={table ? TABLE_COLUMN_COUNT : undefined}
                    className="flex flex-wrap items-center gap-x-3 gap-y-1 py-1 pr-2 pl-10 text-muted-foreground"
                  >
                    {row.kind === 'failed' ? (
                      <>
                        <span role="alert" className="text-destructive">
                          The discussion could not be loaded: {row.failure?.message}
                        </span>
                        <Button
                          type="button"
                          variant="outline"
                          size="xs"
                          onClick={() => void threads.get(row.rootId)?.refetch()}
                        >
                          Try again
                        </Button>
                      </>
                    ) : (
                      <span role="status">Loading the discussion…</span>
                    )}
                  </div>
                </div>
              ) : (
                <div
                  key={row.key}
                  role="row"
                  data-row-key={row.key}
                  aria-level={row.level}
                  aria-expanded={row.expandable ? row.open : undefined}
                  aria-selected={row.key === selectedKey}
                  tabIndex={row.key === tabKey ? 0 : -1}
                  onClick={() => {
                    select(row, false)
                  }}
                  className={cn(
                    'cursor-pointer border-b border-border/60 outline-none [content-visibility:auto] hover:bg-muted/60 focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-inset',
                    table
                      ? cn(TABLE_COLUMNS, 'h-8 [contain-intrinsic-size:auto_2rem]')
                      : 'flex h-12 items-center [contain-intrinsic-size:auto_3rem]',
                    row.key === selectedKey && 'bg-primary/10 hover:bg-primary/10',
                  )}
                >
                  {table ? (
                    <TableCells
                      row={row}
                      onToggle={() => {
                        setOpen(row.rootId, !row.open)
                      }}
                    />
                  ) : (
                    <TwoLineCell
                      row={row}
                      onToggle={() => {
                        setOpen(row.rootId, !row.open)
                      }}
                    />
                  )}
                </div>
              ),
            )}
          </div>
        )}
        {hasNextPage ? (
          <div className="flex justify-center p-3">
            <Button
              ref={moreButton}
              type="button"
              variant="outline"
              size="sm"
              disabled={isFetchingNextPage}
              onClick={() => void fetchNextPage()}
            >
              {isFetchingNextPage ? 'Loading…' : 'Show more discussions'}
            </Button>
          </div>
        ) : (
          <div className="pb-3 empty:hidden [&>div]:mt-3">{end}</div>
        )}
      </div>
      {paneSlot !== null ? (
        createPortal(article, paneSlot)
      ) : (
        <div
          ref={ownPane}
          role="region"
          aria-label="Article"
          tabIndex={0}
          className="min-h-0 flex-1 overflow-auto rounded-lg border p-4 outline-none focus-visible:ring-2 focus-visible:ring-ring"
        >
          {article}
        </div>
      )}
    </div>
  )
}

/**
 * The header of a column the list can be sorted by. In a list with a sort order it is a button:
 * the first click sorts with the largest value first, the second with the smallest first, and the
 * third puts the list back into its usual order. In the date view, which has one order only, it is
 * a label.
 */
function SortHeader({
  label,
  descending,
  ascending,
  shownSort,
  onSort,
  alignRight = false,
}: {
  label: string
  /** The order by this column with the largest value first. */
  descending: Sort
  /** The same order the other way round. */
  ascending: Sort
  /** The order of the list; `undefined` for a list that cannot be sorted. */
  shownSort: Sort | undefined
  onSort: (sort: Sort) => void
  alignRight?: boolean
}) {
  const direction =
    shownSort === descending ? 'descending' : shownSort === ascending ? 'ascending' : undefined
  const next =
    direction === 'descending' ? ascending : direction === 'ascending' ? DEFAULT_SORT : descending
  return (
    <div
      role="columnheader"
      aria-sort={direction}
      className={cn('flex', alignRight && 'justify-end')}
    >
      {shownSort === undefined ? (
        label
      ) : (
        <button
          type="button"
          onClick={() => {
            onSort(next)
          }}
          className={cn(
            'flex items-center gap-0.5 rounded-sm outline-none hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring',
            direction !== undefined && 'text-foreground',
          )}
        >
          {label}
          {direction === 'descending' && <ArrowDown aria-hidden="true" className="size-3" />}
          {direction === 'ascending' && <ArrowUp aria-hidden="true" className="size-3" />}
        </button>
      )}
    </div>
  )
}

/** Whether a row says how much of its thread is unread: a closed thread with replies. */
function showsUnreadCount(row: TreeRow) {
  return !row.open && row.replyCount > 0 && row.unreadCount > 0
}

interface RowCellsProps {
  row: TreeRow
  /** Opens or closes the thread of the row. */
  onToggle: () => void
}

/** How far a row is indented, by its level. */
function indent(row: TreeRow, maxIndent: number) {
  return `${String(0.25 + 0.75 * Math.min(row.level - 1, maxIndent))}rem`
}

/** What every row starts with: the arrow that opens and closes a thread, and the dot of an unread article. */
function RowStart({ row, onToggle }: RowCellsProps) {
  return (
    <>
      {row.expandable ? (
        <button
          type="button"
          tabIndex={-1}
          aria-label={row.open ? 'Close the thread' : 'Open the thread'}
          onClick={(event) => {
            event.stopPropagation()
            onToggle()
          }}
          className="flex size-6 shrink-0 items-center justify-center rounded-sm text-muted-foreground hover:text-foreground"
        >
          {row.open ? (
            <ChevronDown aria-hidden="true" className="size-4" />
          ) : (
            <ChevronRight aria-hidden="true" className="size-4" />
          )}
        </button>
      ) : (
        <span aria-hidden="true" className="size-6 shrink-0" />
      )}
      <span
        className={cn('size-2 shrink-0 rounded-full', row.unread ? 'bg-primary' : 'bg-transparent')}
      >
        {row.unread && <span className="sr-only">Unread</span>}
      </span>
    </>
  )
}

/** The subject of a row. It comes from an article and is shown as text only. */
function RowSubject({ row }: { row: TreeRow }) {
  return (
    <span
      data-subject=""
      className={cn(
        'truncate',
        row.unread && 'font-bold',
        row.ignoredAuthor && 'text-muted-foreground',
      )}
    >
      {row.subject}
    </span>
  )
}

/** A row beside the article: the author icon, the subject, and below it author, date and replies. */
function TwoLineCell({ row, onToggle }: RowCellsProps) {
  return (
    <div
      role="gridcell"
      className="flex min-w-0 flex-1 items-center gap-1.5 pr-2"
      style={{ paddingLeft: indent(row, MAX_INDENT) }}
    >
      <RowStart row={row} onToggle={onToggle} />
      <AuthorIcon authorKey={row.authorKey} size="small" />
      <span className="flex min-w-0 flex-1 flex-col leading-tight">
        <RowSubject row={row} />
        <span className="flex min-w-0 items-center gap-1 text-xs text-muted-foreground">
          {row.ignoredAuthor && <EyeOff aria-label="Ignored author" className="size-3 shrink-0" />}
          {/* The author comes from an article and is shown as text only. */}
          <span className={cn('truncate', row.unread && 'text-foreground')}>{row.author}</span>
          {row.date !== null && (
            <>
              <span aria-hidden="true">·</span>
              <span className="shrink-0">
                <Time millis={row.date} />
              </span>
            </>
          )}
          {!row.open && row.replyCount > 0 && (
            <>
              <span aria-hidden="true">·</span>
              <span className="shrink-0">
                {String(row.replyCount)} {row.replyCount === 1 ? 'reply' : 'replies'}
              </span>
            </>
          )}
          {showsUnreadCount(row) && (
            <>
              <span aria-hidden="true">·</span>
              <span className="shrink-0 font-medium text-foreground">
                {String(row.unreadCount)} unread
              </span>
            </>
          )}
        </span>
      </span>
    </div>
  )
}

/** A row of the table: one line, with a cell for the subject, the author, the date, the unread articles and the replies. */
function TableCells({ row, onToggle }: RowCellsProps) {
  return (
    <>
      <div
        role="gridcell"
        className="flex min-w-0 items-center gap-1.5"
        style={{ paddingLeft: indent(row, MAX_INDENT_IN_TABLE) }}
      >
        <RowStart row={row} onToggle={onToggle} />
        <RowSubject row={row} />
      </div>
      <div
        role="gridcell"
        className={cn('flex min-w-0 items-center gap-1.5', !row.unread && 'text-muted-foreground')}
      >
        <AuthorIcon authorKey={row.authorKey} size="small" />
        {row.ignoredAuthor && <EyeOff aria-label="Ignored author" className="size-3 shrink-0" />}
        {/* The author comes from an article and is shown as text only. */}
        <span className="truncate">{row.author}</span>
      </div>
      <div role="gridcell" className="truncate text-muted-foreground">
        {row.date !== null && <Time millis={row.date} />}
      </div>
      <div role="gridcell" className="text-right font-medium tabular-nums">
        {showsUnreadCount(row) && String(row.unreadCount)}
      </div>
      <div role="gridcell" className="text-right text-muted-foreground tabular-nums">
        {!row.open && row.replyCount > 0 && String(row.replyCount)}
      </div>
    </>
  )
}

/** What the keys of the tree do with the thread of the selected article. */
interface SelectedThreadActions {
  markRead: () => Promise<boolean>
}

/**
 * The article pane: the selected article with the header, the menu and the text it has on the
 * thread page, and the buttons of its thread.
 */
function SelectedThread({
  subscription,
  selection,
  actionsRef,
}: {
  subscription: ThreadRowsProps['subscription']
  selection: Selection
  actionsRef: RefObject<SelectedThreadActions | null>
}) {
  const groupId = subscription.groupId
  const reloadSubscriptions = useReloadSubscriptions()
  const { showArticleRead, showArticleUnread } = useShownReadState()
  const {
    thread,
    markRead,
    ignoreThread,
    stopIgnoringThread,
    ignoreAuthorOf,
    showArticleReadState,
    showThreadAgain,
  } = useOpenThread(groupId, selection.rootId)

  useEffect(() => {
    actionsRef.current = { markRead }
    return () => {
      actionsRef.current = null
    }
  })

  if (thread.data === undefined) {
    if (thread.error === null || thread.isFetching) {
      return (
        <div role="status" aria-label="Loading the article">
          <Skeleton className="h-6 w-2/3" />
          <Skeleton className="mt-4 h-4 w-11/12" />
          <Skeleton className="mt-2 h-4 w-4/5" />
        </div>
      )
    }
    return (
      <p role="alert" className="text-sm text-destructive">
        {thread.error.status === 404
          ? 'This discussion is no longer available.'
          : `The discussion could not be loaded: ${thread.error.message}`}
      </p>
    )
  }
  const shownThread = thread.data
  // An article that is gone meanwhile gives way to the first one of its thread.
  const article =
    shownThread.articles.find((candidate) => candidate.id === selection.articleId) ??
    shownThread.articles[0]
  if (article === undefined) {
    return <p className="text-sm text-muted-foreground">This discussion is no longer available.</p>
  }
  const countsInGroup = (shown: ThreadArticle) =>
    (shown.otherGroup ?? null) === null && !shown.ignoredAuthor

  return (
    <div className="w-full max-w-4xl">
      <header className="mb-1 flex flex-wrap items-start justify-between gap-x-4 gap-y-2">
        {/* The subject comes from an article and is shown as text only. */}
        <h2 className="min-w-0 flex-1 text-base font-semibold tracking-tight break-words">
          {article.isStub
            ? (shownThread.articles.find((candidate) => !candidate.isStub)?.subject ??
              '(no subject)')
            : (article.subject ?? '(no subject)')}
        </h2>
        <ThreadActions
          thread={shownThread}
          onMarkRead={() => void markRead()}
          onIgnore={ignoreThread}
        />
      </header>
      <ThreadNotices thread={shownThread} onStopIgnoring={() => void stopIgnoringThread()} />
      <ThreadArticles
        single
        thread={{ ...shownThread, articles: [{ ...article, depth: 0 }] }}
        onArticleRead={(read) => {
          showArticleReadState(read.id, true)
          // The unread count of a thread leaves out ignored authors (spec 010).
          if (countsInGroup(read)) {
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
        onNoUnreadLeft={() => Promise.resolve(false)}
        onMarkThreadRead={markRead}
        onArticleUnread={(unread) => {
          showArticleReadState(unread.id, false)
          if (countsInGroup(unread)) {
            showArticleUnread(groupId, shownThread.rootId)
          }
          // The unread counts in the sidebar change.
          void reloadSubscriptions()
        }}
        onArticleGone={() => void thread.refetch()}
      />
    </div>
  )
}

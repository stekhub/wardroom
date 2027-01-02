import { act, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { App } from '@/App'
import type { components } from '@/api/schema'
import {
  backendLoggedIn,
  problem,
  testSubscription,
  testThreadArticle,
  testThreadCard,
  testThreadPage,
} from '@/test/backend'
import { server } from '@/test/server'
import {
  ARTICLE_PLACE_STORAGE_KEY,
  chooseArticlePlace,
  chooseView,
  reloadViewSetting,
  VIEW_STORAGE_KEY,
} from '@/view/viewSetting'

type Subscription = components['schemas']['Subscription']
type ThreadArticle = components['schemas']['ThreadArticle']
type ThreadCard = components['schemas']['ThreadCard']

/** The width of a window in the tests: wide enough for the classic view, not for three columns. */
const WIDE = window.innerWidth

/** A window with room for three columns. */
const THREE_COLUMNS = 1440

beforeEach(() => {
  chooseView('classic')
})

afterEach(() => {
  window.innerWidth = WIDE
  window.localStorage.removeItem(VIEW_STORAGE_KEY)
  window.localStorage.removeItem(ARTICLE_PLACE_STORAGE_KEY)
  window.localStorage.removeItem('wardroom.classic.split.beside')
  window.localStorage.removeItem('wardroom.classic.split.below')
  reloadViewSetting()
})

interface Reading {
  subscriptions?: Subscription[]
  cards?: ThreadCard[]
  /** The articles of each thread, by its root. */
  threads?: Record<number, ThreadArticle[]>
  /** The answer of "next unread" to the parameters it was asked with: a thread, or none. */
  nextUnread?: (parameters: URLSearchParams) => number | null
  /** Threads the backend fails to load, until the test empties the set. */
  failingThreads?: Set<number>
}

/** A thread of four articles: 1201 and 1203 are read, 1202 and 1204 are not. */
const FOUR_ARTICLES: ThreadArticle[] = [
  testThreadArticle(1201, null, 0, { subject: 'Lighthouse' }),
  testThreadArticle(1202, 1201, 1, {
    subject: 'Re: Lighthouse',
    read: false,
    from: 'Bob <bob@example.org>',
  }),
  testThreadArticle(1203, 1201, 1, { subject: 'Re: Lighthouse (lamp)' }),
  testThreadArticle(1204, 1203, 2, { subject: 'Re: Lighthouse (fog)', read: false }),
]

const TWO_THREADS: ThreadCard[] = [
  testThreadCard(1201, 'Lighthouse', { messageCount: 4, unreadCount: 2 }),
  testThreadCard(1301, 'Harbour', { unreadCount: 1 }),
]

/** A backend with the subscribed group 5 and the threads of a test; it records what was asked. */
function backendForReading(reading: Reading = {}) {
  backendLoggedIn()
  const state = {
    nextUnreadRequests: [] as URLSearchParams[],
    readIds: [] as number[],
    unreadIds: [] as number[],
    threadsMarkedRead: [] as number[],
    threadRequests: [] as number[],
  }
  const threads = reading.threads ?? {}
  server.use(
    http.get('/api/subscriptions', () =>
      HttpResponse.json(
        reading.subscriptions ?? [testSubscription(5, 'example.talk', { unreadCount: 3 })],
      ),
    ),
    http.get('/api/groups/:groupId/threads', () =>
      HttpResponse.json(testThreadPage(reading.cards ?? TWO_THREADS)),
    ),
    // Before the thread itself, whose path would take "next-unread" for an article ID.
    http.get('/api/groups/:groupId/threads/next-unread', ({ request }) => {
      const parameters = new URL(request.url).searchParams
      state.nextUnreadRequests.push(parameters)
      const next = reading.nextUnread?.(parameters) ?? null
      return next === null
        ? new HttpResponse(null, { status: 204 })
        : HttpResponse.json({ threadArticleId: next })
    }),
    http.get('/api/groups/:groupId/threads/:articleId', ({ params }) => {
      const articleId = Number(params.articleId)
      state.threadRequests.push(articleId)
      if (reading.failingThreads?.has(articleId) === true) {
        return problem(500, 'The database is busy.')
      }
      // Any article of a thread names it.
      const rootId =
        Object.keys(threads)
          .map(Number)
          .find((root) => threads[root]?.some((article) => article.id === articleId)) ?? articleId
      return HttpResponse.json({
        rootId,
        ignored: false,
        ignoreRuleIds: [],
        articles: threads[rootId] ?? [
          testThreadArticle(rootId, null, 0, { subject: 'Harbour', read: false }),
        ],
      })
    }),
    http.post('/api/groups/:groupId/threads/:articleId/mark-read', ({ params }) => {
      state.threadsMarkedRead.push(Number(params.articleId))
      return new HttpResponse(null, { status: 204 })
    }),
    http.get('/api/articles/:articleId/content', ({ params }) =>
      HttpResponse.json({
        articleId: Number(params.articleId),
        body: `Text of ${String(params.articleId)}`,
        flowed: false,
        delSp: false,
        truncated: false,
        omittedParts: [],
        rawHeaders: 'Subject: Hello\r\nNewsgroups: example.talk\r\n',
      }),
    ),
    http.put('/api/articles/:articleId/read', ({ params }) => {
      state.readIds.push(Number(params.articleId))
      return new HttpResponse(null, { status: 204 })
    }),
    http.delete('/api/articles/:articleId/read', ({ params }) => {
      state.unreadIds.push(Number(params.articleId))
      return new HttpResponse(null, { status: 204 })
    }),
    http.get('/api/servers/:serverId/identity', () =>
      HttpResponse.json({ name: 'Jane Doe', email: 'jane@example.org', signature: null }),
    ),
  )
  return state
}

function openAt(path: string) {
  window.history.replaceState(null, '', path)
  return render(<App />)
}

async function tree() {
  return screen.findByRole('treegrid', { name: 'Threads' })
}

/** The rows of the tree with an article, by their subject, in the order they are shown. */
function subjects(treeGrid: HTMLElement): string[] {
  return Array.from(treeGrid.querySelectorAll('[data-row-key] [data-subject]')).map(
    (subject) => subject.textContent,
  )
}

function row(treeGrid: HTMLElement, subject: string) {
  const found = within(treeGrid)
    .getAllByRole('row')
    .find((candidate) => candidate.querySelector('[data-subject]')?.textContent === subject)
  if (found === undefined) {
    throw new Error(`No row "${subject}" in the tree`)
  }
  return found
}

/** Whether the row is shown as unread: its subject is bold. */
function isBold(treeRow: HTMLElement) {
  return treeRow.querySelector('[data-subject]')?.classList.contains('font-bold') === true
}

function articlePane() {
  return screen.getByRole('region', { name: 'Article' })
}

/** The line between the list and the article. */
function split() {
  return screen.getByRole('separator', { name: 'Size of the list and the article' })
}

// The setting

test('the setting "View" switches every group to the classic view and is kept in the browser', async () => {
  chooseView('cards')
  backendForReading()
  openAt('/settings/preferences')

  const classic = await screen.findByRole('radio', { name: 'Classic' })
  expect(screen.getByRole('radio', { name: 'Cards' })).toBeChecked()
  expect(screen.getByText(/Only on wide screens/)).toBeVisible()

  await userEvent.click(classic)

  expect(window.localStorage.getItem(VIEW_STORAGE_KEY)).toBe('classic')
  await userEvent.click(await screen.findByRole('link', { name: /example\.talk/ }))
  expect(await tree()).toBeVisible()
  expect(screen.queryByRole('list', { name: 'Discussions' })).not.toBeInTheDocument()
  expect(articlePane()).toHaveTextContent('Select an article to read it.')
})

test('a narrow screen shows the cards, whatever the choice', async () => {
  window.innerWidth = 375
  backendForReading()
  openAt('/groups/5')

  expect(await screen.findByRole('list', { name: 'Discussions' })).toBeVisible()
  expect(screen.queryByRole('treegrid')).not.toBeInTheDocument()
})

test('the setting "Reading pane" is offered with the classic view and is kept in the browser', async () => {
  chooseView('cards')
  backendForReading()
  openAt('/settings/preferences')
  const classic = await screen.findByRole('radio', { name: 'Classic' })
  expect(screen.queryByRole('radio', { name: 'At the bottom' })).not.toBeInTheDocument()

  await userEvent.click(classic)

  // The choices say what they are for.
  expect(screen.getByRole('radiogroup', { name: 'Reading pane of the classic view' })).toBeVisible()
  expect(screen.getByRole('radio', { name: 'At the bottom' })).toHaveAccessibleDescription(
    /table with columns/,
  )
  expect(screen.getByRole('radio', { name: 'On the right' })).toBeChecked()
  await userEvent.click(screen.getByRole('radio', { name: 'At the bottom' }))

  expect(window.localStorage.getItem(ARTICLE_PLACE_STORAGE_KEY)).toBe('below')
  expect(screen.getByRole('radio', { name: 'At the bottom' })).toBeChecked()
})

// The layouts

test('beside the list, the article is a column next to rows of two lines', async () => {
  window.innerWidth = THREE_COLUMNS
  backendForReading({ threads: { 1201: FOUR_ARTICLES } })
  openAt('/groups/5')
  const treeGrid = await tree()

  // A line that separates a left from a right side is a vertical one.
  expect(split()).toHaveAttribute('aria-orientation', 'vertical')
  expect(within(treeGrid).queryByRole('columnheader')).not.toBeInTheDocument()
  expect(within(row(treeGrid, 'Lighthouse')).getAllByRole('gridcell')).toHaveLength(1)
  expect(within(row(treeGrid, 'Lighthouse')).getByText('3 replies')).toBeVisible()
  // A closed thread with replies says how much of it is unread.
  expect(within(row(treeGrid, 'Lighthouse')).getByText('2 unread')).toBeVisible()
  expect(within(row(treeGrid, 'Harbour')).queryByText(/unread$/)).not.toBeInTheDocument()
})

test('below the list, the list is a table with a column for subject, author, date, unread and replies', async () => {
  window.innerWidth = THREE_COLUMNS
  chooseArticlePlace('below')
  const state = backendForReading({ threads: { 1201: FOUR_ARTICLES } })
  openAt('/groups/5')
  const treeGrid = await tree()

  expect(split()).toHaveAttribute('aria-orientation', 'horizontal')
  expect(
    within(treeGrid)
      .getAllByRole('columnheader')
      .map((header) => header.textContent),
  ).toEqual(['Subject', 'Author', 'Date', 'Unread', 'Replies'])
  const cells = within(row(treeGrid, 'Lighthouse')).getAllByRole('gridcell')
  expect(cells).toHaveLength(5)
  expect(cells[0]).toHaveTextContent('Lighthouse')
  expect(cells[1]).toHaveTextContent('Ada Lovelace')
  // The author icon stands in front of the name.
  expect(cells[1]?.querySelector('svg.lucide-user')).not.toBeNull()
  expect(cells[2]?.querySelector('time')).not.toBeNull()
  expect(cells[3]).toHaveTextContent(/^2$/)
  expect(cells[4]).toHaveTextContent(/^3$/)
  expect(isBold(row(treeGrid, 'Lighthouse'))).toBe(true)
  // A thread without replies is bold; a number would say nothing more.
  expect(within(row(treeGrid, 'Harbour')).getAllByRole('gridcell')[3]).toBeEmptyDOMElement()

  // The table is the same tree: it opens, and the keys show the articles.
  await userEvent.click(
    within(row(treeGrid, 'Lighthouse')).getByRole('button', { name: 'Open the thread' }),
  )
  await waitFor(() => {
    expect(subjects(treeGrid)).toHaveLength(5)
  })
  expect(row(treeGrid, 'Re: Lighthouse (fog)')).toHaveAttribute('aria-level', '3')
  row(treeGrid, 'Lighthouse').focus()
  await userEvent.keyboard('{ArrowDown}')
  expect(row(treeGrid, 'Re: Lighthouse')).toHaveFocus()
  expect(await within(articlePane()).findByText('Text of 1202')).toBeVisible()
  await waitFor(() => {
    expect(state.readIds).toEqual([1202])
  })
  expect(screen.getByRole('region', { name: 'Discussions' })).not.toContainElement(articlePane())
})

test('a window without room for three columns shows the article below rows of two lines, whatever the choice', async () => {
  chooseArticlePlace('below')
  backendForReading()
  openAt('/groups/5')
  const treeGrid = await tree()

  expect(split()).toHaveAttribute('aria-orientation', 'horizontal')
  expect(within(treeGrid).queryByRole('columnheader')).not.toBeInTheDocument()
  expect(within(row(treeGrid, 'Lighthouse')).getAllByRole('gridcell')).toHaveLength(1)
})

test('the line between list and article is moved with the arrow keys and put back with a double click', async () => {
  window.innerWidth = THREE_COLUMNS
  backendForReading()
  openAt('/groups/5')
  await tree()

  expect(split()).toHaveAttribute('tabindex', '0')
  expect(split()).toHaveAttribute('aria-valuenow', '40')
  split().focus()
  expect(split()).toHaveFocus()
  await userEvent.keyboard('{ArrowRight}{ArrowRight}')

  expect(split()).toHaveAttribute('aria-valuenow', '44')
  expect(window.localStorage.getItem('wardroom.classic.split.beside')).toBe('44')

  // Neither side gets smaller than a fifth.
  await userEvent.keyboard('{Home}{ArrowLeft}')
  expect(split()).toHaveAttribute('aria-valuenow', '20')
  await userEvent.keyboard('{End}{ArrowRight}')
  expect(split()).toHaveAttribute('aria-valuenow', '80')

  await userEvent.dblClick(split())
  expect(split()).toHaveAttribute('aria-valuenow', '40')
  expect(window.localStorage.getItem('wardroom.classic.split.beside')).toBe('40')
})

test('a split that was moved is there again when the group is opened', async () => {
  window.innerWidth = THREE_COLUMNS
  window.localStorage.setItem('wardroom.classic.split.beside', '61.5')
  backendForReading()
  openAt('/groups/5')
  await tree()

  expect(split()).toHaveAttribute('aria-valuenow', '62')
})

test('a column header sorts with the first click, turns the order with the second and removes it with the third', async () => {
  window.innerWidth = THREE_COLUMNS
  chooseArticlePlace('below')
  backendForReading()
  openAt('/groups/5')
  const header = async (name: string) => within(await tree()).getByRole('columnheader', { name })
  const click = async (name: string) => {
    await userEvent.click(within(await header(name)).getByRole('button', { name }))
  }

  expect(await header('Date')).not.toHaveAttribute('aria-sort')
  // Subject, author and unread are no sort orders of the list.
  expect(within(await header('Subject')).queryByRole('button')).not.toBeInTheDocument()

  await click('Date')
  await waitFor(() => {
    expect(window.location.search).toBe('?sort=newest')
  })
  await waitFor(async () => {
    expect(await header('Date')).toHaveAttribute('aria-sort', 'descending')
  })

  await click('Date')
  await waitFor(() => {
    expect(window.location.search).toBe('?sort=oldest')
  })
  await waitFor(async () => {
    expect(await header('Date')).toHaveAttribute('aria-sort', 'ascending')
  })
  expect(screen.getByRole('combobox', { name: 'Sort by' })).toHaveValue('oldest')

  await click('Date')
  await waitFor(() => {
    expect(window.location.search).toBe('')
  })
  await waitFor(async () => {
    expect(await header('Date')).not.toHaveAttribute('aria-sort')
  })

  await click('Replies')
  await waitFor(() => {
    expect(window.location.search).toBe('?sort=discussed')
  })
  await click('Replies')
  await waitFor(() => {
    expect(window.location.search).toBe('?sort=least-discussed')
  })
})

// The tree

test('a thread is closed at first and shows its replies nested when it is opened', async () => {
  const state = backendForReading({ threads: { 1201: FOUR_ARTICLES } })
  openAt('/groups/5')
  const treeGrid = await tree()

  expect(subjects(treeGrid)).toEqual(['Lighthouse', 'Harbour'])
  const thread = row(treeGrid, 'Lighthouse')
  expect(thread).toHaveAttribute('aria-expanded', 'false')
  expect(thread).toHaveAttribute('aria-level', '1')
  expect(thread).toHaveTextContent('3 replies')
  // A thread of one article has nothing to open.
  expect(row(treeGrid, 'Harbour')).not.toHaveAttribute('aria-expanded')
  expect(state.threadRequests).toEqual([])

  await userEvent.click(within(thread).getByRole('button', { name: 'Open the thread' }))

  await waitFor(() => {
    expect(subjects(treeGrid)).toEqual([
      'Lighthouse',
      'Re: Lighthouse',
      'Re: Lighthouse (lamp)',
      'Re: Lighthouse (fog)',
      'Harbour',
    ])
  })
  expect(row(treeGrid, 'Lighthouse')).toHaveAttribute('aria-expanded', 'true')
  expect(row(treeGrid, 'Re: Lighthouse')).toHaveAttribute('aria-level', '2')
  expect(row(treeGrid, 'Re: Lighthouse (fog)')).toHaveAttribute('aria-level', '3')
  expect(within(row(treeGrid, 'Re: Lighthouse')).getByText('Bob')).toBeVisible()
  // Opening a thread shows no article and marks nothing as read.
  expect(articlePane()).toHaveTextContent('Select an article to read it.')
  expect(state.readIds).toEqual([])

  await userEvent.click(
    within(row(treeGrid, 'Lighthouse')).getByRole('button', { name: 'Close the thread' }),
  )

  expect(subjects(treeGrid)).toEqual(['Lighthouse', 'Harbour'])
})

test('opening a thread does not scroll the list back to the selected row', async () => {
  backendForReading({ threads: { 1201: FOUR_ARTICLES } })
  const scrolledIntoView = vi.spyOn(Element.prototype, 'scrollIntoView')
  openAt('/groups/5')
  const treeGrid = await tree()

  await userEvent.click(row(treeGrid, 'Harbour'))
  // The row that was selected is brought into view, once.
  await waitFor(() => {
    expect(scrolledIntoView).toHaveBeenCalledTimes(1)
  })
  expect(scrolledIntoView.mock.contexts[0]).toBe(row(treeGrid, 'Harbour'))

  await userEvent.click(
    within(row(treeGrid, 'Lighthouse')).getByRole('button', { name: 'Open the thread' }),
  )
  await waitFor(() => {
    expect(subjects(treeGrid)).toContain('Re: Lighthouse (fog)')
  })

  expect(scrolledIntoView).toHaveBeenCalledTimes(1)
  scrolledIntoView.mockRestore()
})

test('unread rows are bold and have a dot with a text; a click shows the article and marks it read', async () => {
  const state = backendForReading({ threads: { 1201: FOUR_ARTICLES } })
  openAt('/groups/5')
  const treeGrid = await tree()
  await userEvent.click(
    within(row(treeGrid, 'Lighthouse')).getByRole('button', { name: 'Open the thread' }),
  )
  const unreadRow = await waitFor(() => row(treeGrid, 'Re: Lighthouse'))
  expect(isBold(unreadRow)).toBe(true)
  expect(within(unreadRow).getByText('Unread')).toBeInTheDocument()
  expect(isBold(row(treeGrid, 'Re: Lighthouse (lamp)'))).toBe(false)

  await userEvent.click(unreadRow)

  expect(await within(articlePane()).findByText('Text of 1202')).toBeVisible()
  expect(within(articlePane()).getByRole('heading', { level: 2 })).toHaveTextContent(
    'Re: Lighthouse',
  )
  expect(row(treeGrid, 'Re: Lighthouse')).toHaveAttribute('aria-selected', 'true')
  await waitFor(() => {
    expect(state.readIds).toEqual([1202])
  })
  await waitFor(() => {
    expect(isBold(row(treeGrid, 'Re: Lighthouse'))).toBe(false)
  })
  // The thread still has an unread article.
  expect(isBold(row(treeGrid, 'Re: Lighthouse (fog)'))).toBe(true)
})

test('the arrow keys move through the rows and show their article, right opens a thread and left closes it', async () => {
  const state = backendForReading({ threads: { 1201: FOUR_ARTICLES } })
  openAt('/groups/5')
  const treeGrid = await tree()
  const first = row(treeGrid, 'Lighthouse')
  expect(first).toHaveAttribute('tabindex', '0')
  expect(row(treeGrid, 'Harbour')).toHaveAttribute('tabindex', '-1')
  first.focus()
  expect(articlePane()).toHaveTextContent('Select an article to read it.')

  await userEvent.keyboard('{ArrowDown}')
  expect(row(treeGrid, 'Harbour')).toHaveFocus()
  expect(row(treeGrid, 'Harbour')).toHaveAttribute('aria-selected', 'true')
  expect(await within(articlePane()).findByText('Text of 1301')).toBeVisible()
  await userEvent.keyboard('{ArrowUp}')
  expect(row(treeGrid, 'Lighthouse')).toHaveFocus()
  expect(await within(articlePane()).findByText('Text of 1201')).toBeVisible()

  // Right opens the thread and, once more, leads to its first reply.
  await userEvent.keyboard('{ArrowRight}')
  await waitFor(() => {
    expect(subjects(treeGrid)).toHaveLength(5)
  })
  expect(within(articlePane()).getByText('Text of 1201')).toBeVisible()
  await userEvent.keyboard('{ArrowRight}')
  expect(row(treeGrid, 'Re: Lighthouse')).toHaveFocus()
  expect(await within(articlePane()).findByText('Text of 1202')).toBeVisible()
  await userEvent.keyboard('{ArrowDown}{ArrowDown}')
  expect(row(treeGrid, 'Re: Lighthouse (fog)')).toHaveFocus()
  expect(await within(articlePane()).findByText('Text of 1204')).toBeVisible()
  await waitFor(() => {
    expect(state.readIds).toContain(1204)
  })

  // Left leads to the article that is answered, and then to the thread, which it closes.
  await userEvent.keyboard('{ArrowLeft}')
  expect(row(treeGrid, 'Re: Lighthouse (lamp)')).toHaveFocus()
  await userEvent.keyboard('{ArrowLeft}')
  expect(row(treeGrid, 'Lighthouse')).toHaveFocus()
  await userEvent.keyboard('{ArrowLeft}')
  expect(subjects(treeGrid)).toEqual(['Lighthouse', 'Harbour'])

  await userEvent.keyboard('{End}')
  expect(row(treeGrid, 'Harbour')).toHaveFocus()
  await userEvent.keyboard('{Home}')
  expect(row(treeGrid, 'Lighthouse')).toHaveFocus()
  expect(row(treeGrid, 'Lighthouse')).toHaveAttribute('aria-selected', 'true')
})

test('the article is beside the list, and a row has the author icon, the author, the date and the replies', async () => {
  backendForReading({ threads: { 1201: FOUR_ARTICLES } })
  openAt('/groups/5')
  const treeGrid = await tree()

  const thread = row(treeGrid, 'Lighthouse')
  expect(within(thread).getByText('Ada Lovelace')).toBeVisible()
  expect(within(thread).getByText('3 replies')).toBeVisible()
  expect(thread.querySelector('time')).not.toBeNull()
  expect(thread.querySelector('svg.lucide-user')).not.toBeNull()
  // The article pane is not inside the list of the group.
  expect(screen.getByRole('region', { name: 'Discussions' })).not.toContainElement(articlePane())
  // The header of the group is compact: its buttons have no visible labels.
  expect(
    screen.getByRole('link', { name: 'New discussion' }).querySelector('.sr-only'),
  ).not.toBeNull()
})

test('the sort order is a menu in the classic view', async () => {
  backendForReading()
  openAt('/groups/5')
  await tree()
  expect(screen.queryByRole('navigation', { name: 'Sort order' })).not.toBeInTheDocument()

  // It stands in the header of the group, next to its name, not above the list.
  const menu = screen.getByRole('combobox', { name: 'Sort by' })
  expect(screen.getByRole('heading', { level: 1 }).closest('header')).toContainElement(menu)
  expect(screen.getByRole('region', { name: 'Discussions' })).not.toContainElement(menu)
  await userEvent.selectOptions(menu, 'Newest')

  await waitFor(() => {
    expect(window.location.search).toBe('?sort=newest')
  })
  expect(await tree()).toBeVisible()
  expect(screen.getByRole('combobox', { name: 'Sort by' })).toHaveValue('newest')
})

test('a thread that cannot be loaded says so in its row, with "Try again"', async () => {
  const failingThreads = new Set([1201])
  backendForReading({ threads: { 1201: FOUR_ARTICLES }, failingThreads })
  openAt('/groups/5')
  const treeGrid = await tree()

  await userEvent.click(
    within(row(treeGrid, 'Lighthouse')).getByRole('button', { name: 'Open the thread' }),
  )

  expect(await within(treeGrid).findByRole('alert')).toHaveTextContent(
    'The discussion could not be loaded: The database is busy.',
  )
  failingThreads.clear()
  await userEvent.click(within(treeGrid).getByRole('button', { name: 'Try again' }))

  await waitFor(() => {
    expect(subjects(treeGrid)).toHaveLength(5)
  })
  expect(within(treeGrid).queryByRole('alert')).not.toBeInTheDocument()
})

// The keys of spec 014

test('N selects the next unread article, opening its thread, and goes on to the next thread', async () => {
  const state = backendForReading({
    threads: { 1201: FOUR_ARTICLES },
    nextUnread: (parameters) => (parameters.get('after') === null ? 1201 : 1301),
  })
  openAt('/groups/5')
  const treeGrid = await tree()

  await userEvent.keyboard('n')

  expect(await within(articlePane()).findByText('Text of 1202')).toBeVisible()
  expect(row(treeGrid, 'Lighthouse')).toHaveAttribute('aria-expanded', 'true')
  expect(row(treeGrid, 'Re: Lighthouse')).toHaveAttribute('aria-selected', 'true')
  expect(row(treeGrid, 'Re: Lighthouse')).toHaveFocus()
  expect(window.location.pathname).toBe('/groups/5')

  // Within the thread the backend is not asked.
  await userEvent.keyboard('n')
  expect(await within(articlePane()).findByText('Text of 1204')).toBeVisible()
  expect(state.nextUnreadRequests).toHaveLength(1)

  await userEvent.keyboard('n')
  expect(await within(articlePane()).findByText('Text of 1301')).toBeVisible()
  expect(row(treeGrid, 'Harbour')).toHaveAttribute('aria-selected', 'true')
  expect(state.nextUnreadRequests.at(-1)?.get('after')).toBe('1201')
  await waitFor(() => {
    expect(state.readIds).toEqual([1202, 1204, 1301])
  })
})

test('at the end of the group, N opens the next group with unread articles', async () => {
  backendForReading({
    subscriptions: [
      testSubscription(5, 'example.talk', { unreadCount: 0 }),
      testSubscription(6, 'example.other', { unreadCount: 2 }),
    ],
    cards: [testThreadCard(1301, 'Harbour')],
  })
  openAt('/groups/5')
  await tree()

  await userEvent.keyboard('n')

  expect(await screen.findByRole('heading', { level: 1, name: 'example.other' })).toBeVisible()
  expect(window.location.pathname).toBe('/groups/6')
})

test('J and K select the next and the previous row and show its article', async () => {
  backendForReading({ threads: { 1201: FOUR_ARTICLES } })
  openAt('/groups/5')
  const treeGrid = await tree()

  await userEvent.keyboard('j')
  expect(await within(articlePane()).findByText('Text of 1201')).toBeVisible()
  expect(row(treeGrid, 'Lighthouse')).toHaveAttribute('aria-selected', 'true')

  await userEvent.keyboard('j')
  expect(await within(articlePane()).findByText('Text of 1301')).toBeVisible()
  expect(row(treeGrid, 'Harbour')).toHaveFocus()

  await userEvent.keyboard('k')
  expect(await within(articlePane()).findByText('Text of 1201')).toBeVisible()
  expect(row(treeGrid, 'Harbour')).toHaveAttribute('aria-selected', 'false')
})

test('R replies to the selected article and C marks its thread as read and goes on', async () => {
  const state = backendForReading({
    threads: { 1201: FOUR_ARTICLES },
    nextUnread: () => 1301,
  })
  openAt('/groups/5')
  const treeGrid = await tree()
  await userEvent.click(row(treeGrid, 'Lighthouse'))
  await within(articlePane()).findByText('Text of 1201')
  await within(articlePane()).findByRole('button', { name: 'Reply' })

  await userEvent.keyboard('r')
  expect(await within(articlePane()).findByRole('textbox', { name: 'Text' })).toBeVisible()
  await userEvent.click(within(articlePane()).getByRole('button', { name: 'Cancel' }))

  row(treeGrid, 'Lighthouse').focus()
  await userEvent.keyboard('c')

  await waitFor(() => {
    expect(state.threadsMarkedRead).toEqual([1201])
  })
  expect(await within(articlePane()).findByText('Text of 1301')).toBeVisible()
  expect(isBold(row(treeGrid, 'Lighthouse'))).toBe(false)
})

test('selecting another article while a reply is written asks before the draft is discarded', async () => {
  backendForReading()
  openAt('/groups/5')
  const treeGrid = await tree()
  await userEvent.click(row(treeGrid, 'Lighthouse'))
  await userEvent.click(await within(articlePane()).findByRole('button', { name: 'Reply' }))
  await userEvent.type(
    await within(articlePane()).findByRole('textbox', { name: 'Text' }),
    'My answer',
  )

  await userEvent.click(row(treeGrid, 'Harbour'))
  let dialog = within(await screen.findByRole('alertdialog'))
  expect(dialog.getByText('Discard draft?')).toBeVisible()
  await userEvent.click(dialog.getByRole('button', { name: 'Keep writing' }))
  expect(row(treeGrid, 'Lighthouse')).toHaveAttribute('aria-selected', 'true')
  expect(
    within(articlePane()).getByRole<HTMLTextAreaElement>('textbox', { name: 'Text' }).value,
  ).toContain('My answer')

  await userEvent.click(row(treeGrid, 'Harbour'))
  dialog = within(await screen.findByRole('alertdialog'))
  await userEvent.click(dialog.getByRole('button', { name: 'Discard' }))
  expect(await within(articlePane()).findByText('Text of 1301')).toBeVisible()
  expect(row(treeGrid, 'Harbour')).toHaveAttribute('aria-selected', 'true')
  expect(within(articlePane()).queryByRole('form', { name: 'Reply' })).not.toBeInTheDocument()
})

test('"Mark as unread" in the article pane makes the row unread again', async () => {
  const state = backendForReading({ threads: { 1201: FOUR_ARTICLES } })
  openAt('/groups/5')
  const treeGrid = await tree()
  await userEvent.click(
    within(row(treeGrid, 'Lighthouse')).getByRole('button', { name: 'Open the thread' }),
  )
  await userEvent.click(await waitFor(() => row(treeGrid, 'Re: Lighthouse (lamp)')))
  await within(articlePane()).findByText('Text of 1203')
  expect(isBold(row(treeGrid, 'Re: Lighthouse (lamp)'))).toBe(false)

  await userEvent.click(within(articlePane()).getByRole('button', { name: 'More actions' }))
  await userEvent.click(await screen.findByRole('menuitem', { name: 'Mark as unread' }))

  await waitFor(() => {
    expect(state.unreadIds).toEqual([1203])
  })
  await waitFor(() => {
    expect(isBold(row(treeGrid, 'Re: Lighthouse (lamp)'))).toBe(true)
  })
  // The text stays; showing it does not mark the article as read again.
  expect(within(articlePane()).getByText('Text of 1203')).toBeVisible()
  expect(state.readIds).toEqual([1203])
})

test('"Mark thread as read" in the article pane shows every row of the thread as read', async () => {
  const state = backendForReading({ threads: { 1201: FOUR_ARTICLES } })
  openAt('/groups/5')
  const treeGrid = await tree()
  await userEvent.click(row(treeGrid, 'Lighthouse'))
  await within(articlePane()).findByText('Text of 1201')
  expect(isBold(row(treeGrid, 'Lighthouse'))).toBe(true)

  await userEvent.click(within(articlePane()).getByRole('button', { name: 'Mark thread as read' }))

  await waitFor(() => {
    expect(state.threadsMarkedRead).toEqual([1201])
  })
  await waitFor(() => {
    expect(isBold(row(treeGrid, 'Lighthouse'))).toBe(false)
  })
})

// Addresses

test('the address of a thread page opens the group with the thread open and the article selected', async () => {
  backendForReading({ threads: { 1201: FOUR_ARTICLES } })
  openAt('/groups/5/threads/1201?article=1203')
  const treeGrid = await tree()

  expect(await within(articlePane()).findByText('Text of 1203')).toBeVisible()
  expect(screen.getByRole('heading', { level: 1, name: 'example.talk' })).toBeVisible()
  expect(row(treeGrid, 'Lighthouse')).toHaveAttribute('aria-expanded', 'true')
  expect(row(treeGrid, 'Re: Lighthouse (lamp)')).toHaveAttribute('aria-selected', 'true')
  expect(subjects(treeGrid)).toHaveLength(5)
})

test('a thread of an address that the list has not loaded is shown at the top of the tree', async () => {
  backendForReading({
    cards: [testThreadCard(1301, 'Harbour')],
    threads: { 1201: FOUR_ARTICLES },
  })
  openAt('/groups/5/threads/1202')
  const treeGrid = await tree()

  expect(await within(articlePane()).findByText('Text of 1202')).toBeVisible()
  expect(subjects(treeGrid)).toEqual([
    'Lighthouse',
    'Re: Lighthouse',
    'Re: Lighthouse (lamp)',
    'Re: Lighthouse (fog)',
    'Harbour',
  ])
})

test('a thread of an address that is gone says so in the article pane', async () => {
  backendForReading()
  server.use(
    http.get('/api/groups/:groupId/threads/:articleId', () => problem(404, 'No such thread.')),
  )
  openAt('/groups/5/threads/999')
  await tree()

  expect(await within(articlePane()).findByRole('alert')).toHaveTextContent(
    'This discussion is no longer available.',
  )
})

// A reply that is being written

async function writeReply() {
  await userEvent.click(row(await tree(), 'Lighthouse'))
  await userEvent.click(await within(articlePane()).findByRole('button', { name: 'Reply' }))
  await userEvent.type(
    await within(articlePane()).findByRole('textbox', { name: 'Text' }),
    'My answer',
  )
}

function writtenText() {
  return screen.getByRole<HTMLTextAreaElement>('textbox', { name: 'Text' }).value
}

test('showing new discussions while a reply is written asks before the draft is discarded', async () => {
  const reading: Reading = {
    cards: TWO_THREADS,
    subscriptions: [
      testSubscription(5, 'example.talk', { sync: { running: false, lastSyncedAt: 1_000 } }),
    ],
  }
  backendForReading(reading)
  server.use(http.post('/api/groups/:groupId/sync', () => new HttpResponse(null, { status: 202 })))
  openAt('/groups/5')
  await writeReply()

  reading.cards = [testThreadCard(1401, 'Brand new', { unreadCount: 1 }), ...TWO_THREADS]
  reading.subscriptions = [
    testSubscription(5, 'example.talk', { sync: { running: false, lastSyncedAt: 2_000 } }),
  ]
  await userEvent.click(screen.getByRole('button', { name: 'Refresh' }))
  const show = await screen.findByRole('button', { name: '1 new discussion · show' })
  await userEvent.click(show)
  let dialog = within(await screen.findByRole('alertdialog'))
  await userEvent.click(dialog.getByRole('button', { name: 'Keep writing' }))
  expect(writtenText()).toContain('My answer')

  await userEvent.click(show)
  dialog = within(await screen.findByRole('alertdialog'))
  await userEvent.click(dialog.getByRole('button', { name: 'Discard' }))
  await waitFor(() => {
    expect(subjects(screen.getByRole('treegrid', { name: 'Threads' }))).toContain('Brand new')
  })
})

test('a reply stays when the window becomes narrower, and the cards follow when it is done', async () => {
  const changed = new Set<() => void>()
  vi.spyOn(window, 'matchMedia').mockImplementation(
    (query) =>
      ({
        matches: false,
        media: query,
        addEventListener: (_type: string, listener: () => void) => changed.add(listener),
        removeEventListener: (_type: string, listener: () => void) => changed.delete(listener),
      }) as unknown as MediaQueryList,
  )
  function resizeTo(width: number) {
    act(() => {
      window.innerWidth = width
      for (const listener of changed) {
        listener()
      }
    })
  }
  window.innerWidth = THREE_COLUMNS
  backendForReading()
  openAt('/groups/5')
  await writeReply()
  expect(split()).toHaveAttribute('aria-orientation', 'vertical')

  resizeTo(WIDE)
  expect(split()).toHaveAttribute('aria-orientation', 'horizontal')
  expect(split()).toHaveAttribute('aria-valuenow', '50')
  expect(writtenText()).toContain('My answer')

  resizeTo(500)
  expect(writtenText()).toContain('My answer')

  await userEvent.click(screen.getByRole('button', { name: 'Cancel' }))
  const dialog = within(await screen.findByRole('alertdialog'))
  await userEvent.click(dialog.getByRole('button', { name: 'Discard' }))
  expect(await screen.findByRole('list', { name: 'Discussions' })).toBeVisible()
  vi.restoreAllMocks()
})

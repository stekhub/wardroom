import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { afterEach, expect, test } from 'vitest'
import { App } from '@/App'
import type { SearchResult } from '@/search/searchState'
import {
  backendLoggedIn,
  problem,
  testSubscription,
  testThreadArticle,
  testThreadPage,
} from '@/test/backend'
import { server } from '@/test/server'

/** The width of a window in the tests, which is wide. */
const WIDE = window.innerWidth

afterEach(() => {
  window.innerWidth = WIDE
})

function openAt(path: string) {
  window.history.replaceState(null, '', path)
  return render(<App />)
}

function testResult(articleId: number, overrides: Partial<SearchResult> = {}): SearchResult {
  return {
    articleId,
    groupId: 5,
    groupName: 'example.talk',
    threadArticleId: 1201,
    subject: 'Generics and erasure',
    author: 'Ada Lovelace <ada@example.org>',
    authorKey: 'ada@example.org',
    date: 1_763_450_000_000,
    unread: false,
    excerpt: null,
    ...overrides,
  }
}

/** The `groupId` of every search the backend was asked for; `null` for all groups. */
const searchedGroups: (string | null)[] = []

const NO_RESULTS = { results: [], nextCursor: null }

/** A backend with the subscribed groups 5 and 6; the search answers with what the handler returns. */
function backendWithSearch(
  answer: (query: string, cursor: string | null) => Response | Promise<Response>,
) {
  backendLoggedIn()
  const queries: string[] = []
  searchedGroups.length = 0
  server.use(
    http.get('/api/subscriptions', () =>
      HttpResponse.json([
        testSubscription(5, 'example.talk'),
        testSubscription(6, 'example.other'),
      ]),
    ),
    http.get('/api/groups/:groupId/threads', () => HttpResponse.json(testThreadPage())),
    http.get('/api/search', ({ request }) => {
      const parameters = new URL(request.url).searchParams
      queries.push(parameters.get('q') ?? '')
      searchedGroups.push(parameters.get('groupId'))
      return answer(parameters.get('q') ?? '', parameters.get('cursor'))
    }),
  )
  return queries
}

// Top bar

test('in a group the field searches that group and shows its name as a label', async () => {
  const queries = backendWithSearch(() => HttpResponse.json(NO_RESULTS))
  openAt('/groups/5')
  await screen.findByRole('heading', { level: 1, name: 'example.talk' })

  const field = within(screen.getByRole('search')).getByRole('searchbox')
  expect(field).toHaveAccessibleName('Search in example.talk')
  expect(field).toHaveAttribute('placeholder', 'Search in this group')
  expect(within(screen.getByRole('search')).getByText('example.talk')).toBeVisible()

  await userEvent.type(field, '  generics "type erasure" {Enter}')

  expect(await screen.findByRole('heading', { level: 1, name: 'Search results' })).toBeVisible()
  expect(window.location.pathname).toBe('/search')
  const address = new URLSearchParams(window.location.search)
  expect(address.get('q')).toBe('generics "type erasure"')
  expect(address.get('group')).toBe('5')
  await waitFor(() => {
    expect(queries).toEqual(['generics "type erasure"'])
  })
  expect(searchedGroups).toEqual(['5'])
  // The field keeps what was searched for, and where.
  expect(screen.getByRole('searchbox', { name: 'Search in example.talk' })).toHaveValue(
    'generics "type erasure"',
  )
})

test('removing the label searches all groups', async () => {
  const queries = backendWithSearch(() => HttpResponse.json(NO_RESULTS))
  openAt('/groups/5')
  await screen.findByRole('heading', { level: 1, name: 'example.talk' })

  await userEvent.click(screen.getByRole('button', { name: 'Search all groups instead' }))

  const field = screen.getByRole('searchbox', { name: 'Search all groups' })
  expect(field).toHaveFocus()
  expect(field).toHaveAttribute('placeholder', 'Search all groups')
  expect(within(screen.getByRole('search')).queryByText('example.talk')).not.toBeInTheDocument()

  await userEvent.type(field, 'lighthouse{Enter}')

  await screen.findByRole('heading', { level: 1, name: 'Search results' })
  expect(new URLSearchParams(window.location.search).has('group')).toBe(false)
  await waitFor(() => {
    expect(queries).toEqual(['lighthouse'])
  })
  expect(searchedGroups).toEqual([null])
  expect(screen.getByText(/Results in all subscribed groups\./)).toBeVisible()
})

test('Backspace in the empty field removes the label, and not while there is text', async () => {
  backendWithSearch(() => HttpResponse.json(NO_RESULTS))
  openAt('/groups/5')
  await screen.findByRole('heading', { level: 1, name: 'example.talk' })
  const field = screen.getByRole('searchbox', { name: 'Search in example.talk' })

  await userEvent.type(field, 'ab{Backspace}')
  expect(screen.getByRole('searchbox', { name: 'Search in example.talk' })).toHaveValue('a')

  await userEvent.type(field, '{Backspace}{Backspace}')

  expect(screen.getByRole('searchbox', { name: 'Search all groups' })).toHaveValue('')
})

test('the label comes back with every group that is entered', async () => {
  backendWithSearch(() => HttpResponse.json(NO_RESULTS))
  openAt('/groups/5')
  await screen.findByRole('heading', { level: 1, name: 'example.talk' })
  await userEvent.click(screen.getByRole('button', { name: 'Search all groups instead' }))
  expect(screen.getByRole('searchbox', { name: 'Search all groups' })).toBeInTheDocument()

  await userEvent.click(screen.getByRole('link', { name: /example\.other/ }))
  await screen.findByRole('heading', { level: 1, name: 'example.other' })

  expect(screen.getByRole('searchbox', { name: 'Search in example.other' })).toBeInTheDocument()
})

test('the pages that are not of a group have no search field', async () => {
  backendWithSearch(() => HttpResponse.json(NO_RESULTS))
  openAt('/discover')
  await screen.findByRole('heading', { level: 1, name: 'Discover groups' })
  expect(screen.queryByRole('search')).not.toBeInTheDocument()

  await userEvent.click(screen.getByRole('link', { name: 'Settings' }))
  await screen.findByRole('heading', { level: 1, name: 'Settings' })
  expect(screen.queryByRole('search')).not.toBeInTheDocument()

  await userEvent.click(await screen.findByRole('link', { name: /example\.talk/ }))
  await screen.findByRole('heading', { level: 1, name: 'example.talk' })
  expect(screen.getByRole('search')).toBeInTheDocument()
})

test('on a narrow screen the top bar holds the menu button, with or without the search field', async () => {
  window.innerWidth = 375
  backendWithSearch(() => HttpResponse.json(NO_RESULTS))
  openAt('/groups/5')
  await screen.findByRole('heading', { level: 1, name: 'example.talk' })

  const menuButton = screen.getByRole('button', { name: 'Open the menu' })
  expect(menuButton.parentElement).toBe(screen.getByRole('search').parentElement?.parentElement)

  await userEvent.click(menuButton)
  await userEvent.click(
    within(await screen.findByRole('dialog')).getByRole('link', { name: 'Discover groups' }),
  )
  await screen.findByRole('heading', { level: 1, name: 'Discover groups' })

  expect(screen.getByRole('button', { name: 'Open the menu' })).toBeInTheDocument()
  expect(screen.queryByRole('search')).not.toBeInTheDocument()
})

test('Enter in an empty field does nothing', async () => {
  const queries = backendWithSearch(() => HttpResponse.json(NO_RESULTS))
  openAt('/groups/5')
  await screen.findByRole('heading', { level: 1, name: 'example.talk' })

  await userEvent.type(
    screen.getByRole('searchbox', { name: 'Search in example.talk' }),
    '   {Enter}',
  )

  expect(window.location.pathname).toBe('/groups/5')
  expect(queries).toEqual([])
})

test('the field of the results page shows the query and the group of the address', async () => {
  backendWithSearch(() => HttpResponse.json(NO_RESULTS))
  openAt('/search?q=lighthouse&group=6')
  await screen.findByRole('heading', { level: 1, name: 'Search results' })

  expect(await screen.findByRole('searchbox', { name: 'Search in example.other' })).toHaveValue(
    'lighthouse',
  )
  await waitFor(() => {
    expect(searchedGroups).toEqual(['6'])
  })

  await userEvent.click(screen.getByRole('link', { name: /example\.talk/ }))
  await screen.findByRole('heading', { level: 1, name: 'example.talk' })

  expect(screen.getByRole('searchbox', { name: 'Search in example.talk' })).toHaveValue('')
})

test('the results of one group say so, offer all groups and leave the group out of the cards', async () => {
  backendWithSearch(() => HttpResponse.json({ results: [testResult(1201)], nextCursor: null }))
  openAt('/search?q=erasure&group=5')

  const list = await screen.findByRole('list', { name: 'Results' })
  expect(within(list).queryByText('example.talk')).not.toBeInTheDocument()
  const main = screen.getByRole('main')
  await waitFor(() => {
    expect(within(main).getByText(/^Results in/)).toHaveTextContent('Results in example.talk.')
  })

  await userEvent.click(within(main).getByRole('link', { name: 'Search all groups' }))

  await screen.findByText(/Results in all subscribed groups\./)
  expect(window.location.search).toBe('?q=erasure')
  await waitFor(() => {
    expect(searchedGroups).toEqual(['5', null])
  })
  expect(
    within(screen.getByRole('list', { name: 'Results' })).getByText('example.talk'),
  ).toBeVisible()
  expect(screen.getByRole('searchbox', { name: 'Search all groups' })).toHaveValue('erasure')
})

// Results page

test('a result shows subject, author, group, date and the excerpt as text with the matches in bold', async () => {
  backendWithSearch(() =>
    HttpResponse.json({
      results: [
        testResult(1202, {
          subject: '<b>Generics</b> and erasure',
          unread: true,
          excerpt: [
            { text: '...the type is ', match: false },
            { text: 'erased', match: true },
            { text: ' at <i>compile</i> time...', match: false },
          ],
        }),
        testResult(1203, { subject: 'Read already', excerpt: null }),
      ],
      nextCursor: null,
    }),
  )
  openAt('/search?q=erased')

  const list = await screen.findByRole('list', { name: 'Results' })
  const [unreadResult, readResult] = within(list).getAllByRole('listitem')
  if (unreadResult === undefined || readResult === undefined) {
    throw new Error('The list has fewer than two results')
  }
  // Text from an article is never read as HTML.
  const subject = within(unreadResult).getByRole('link', { name: '<b>Generics</b> and erasure' })
  expect(subject.closest('h2')).toHaveClass('font-bold')
  expect(within(unreadResult).getByText('(unread)')).toBeInTheDocument()
  expect(within(unreadResult).getByText('Ada Lovelace')).toBeVisible()
  expect(within(unreadResult).getByText('example.talk')).toBeVisible()
  expect(unreadResult.querySelector('time')).not.toBeNull()
  const match = within(unreadResult).getByText('erased')
  expect(match.tagName).toBe('STRONG')
  expect(within(unreadResult).getByText('at <i>compile</i> time...')).toBeVisible()
  expect(unreadResult.querySelectorAll('strong')).toHaveLength(1)
  expect(unreadResult.querySelector('i')).toBeNull()

  expect(within(readResult).getByRole('link', { name: 'Read already' }).closest('h2')).toHaveClass(
    'font-medium',
  )
  expect(readResult.querySelector('strong')).toBeNull()
})

test('without results the page says so and that only opened articles are searched by their text', async () => {
  backendWithSearch(() => HttpResponse.json(NO_RESULTS))
  openAt('/search?q=nothing')

  expect(
    await screen.findByText(
      'No articles found. The text of an article is only searched once you have opened the article.',
    ),
  ).toBeVisible()
  expect(screen.getByText('Results in all subscribed groups.')).toBeVisible()
  expect(screen.queryByRole('list', { name: 'Results' })).not.toBeInTheDocument()
})

test('a click on a result opens its thread at the article', async () => {
  backendWithSearch(() =>
    HttpResponse.json({ results: [testResult(1202, { subject: 'Re: Hello' })], nextCursor: null }),
  )
  server.use(
    http.get('/api/groups/:groupId/threads/:articleId', () =>
      HttpResponse.json({
        rootId: 1201,
        ignored: false,
        ignoreRuleIds: [],
        ignoredWord: null,
        articles: [
          testThreadArticle(1201, null, 0, { subject: 'Hello' }),
          testThreadArticle(1202, 1201, 1, { subject: 'Re: Hello' }),
        ],
      }),
    ),
    http.get('/api/articles/:articleId/content', ({ params }) =>
      HttpResponse.json({
        articleId: Number(params.articleId),
        body: 'Text',
        flowed: false,
        delSp: false,
        truncated: false,
        omittedParts: [],
        rawHeaders: 'Subject: Hello',
      }),
    ),
  )
  openAt('/search?q=hello')

  await userEvent.click(await screen.findByRole('link', { name: 'Re: Hello' }))

  expect(await screen.findByRole('list', { name: 'Articles' })).toBeVisible()
  expect(window.location.pathname).toBe('/groups/5/threads/1201')
  expect(new URLSearchParams(window.location.search).get('article')).toBe('1202')
})

test('more results are loaded with the cursor of the page before', async () => {
  const cursors: (string | null)[] = []
  backendWithSearch((_query, cursor) => {
    cursors.push(cursor)
    return cursor === null
      ? HttpResponse.json({
          results: [testResult(1, { subject: 'First' })],
          nextCursor: '50',
        })
      : HttpResponse.json({ results: [testResult(2, { subject: 'Second' })], nextCursor: null })
  })
  openAt('/search?q=word')
  await screen.findByRole('link', { name: 'First' })

  await userEvent.click(screen.getByRole('button', { name: 'Show more results' }))

  expect(await screen.findByRole('link', { name: 'Second' })).toBeVisible()
  expect(screen.getByRole('link', { name: 'First' })).toBeVisible()
  expect(cursors).toEqual([null, '50'])
  expect(screen.queryByRole('button', { name: 'Show more results' })).not.toBeInTheDocument()
})

test('a query the backend refuses shows why', async () => {
  backendWithSearch(() =>
    HttpResponse.json(
      {
        type: 'about:blank',
        title: 'Bad Request',
        status: 400,
        detail: 'The request is invalid.',
        errors: [{ field: 'q', message: 'The search can have at most 10 words or phrases.' }],
      },
      { status: 400, headers: { 'Content-Type': 'application/problem+json' } },
    ),
  )
  openAt('/search?q=a+b+c+d+e+f+g+h+i+j+k')

  expect(await screen.findByRole('alert')).toHaveTextContent(
    'The search can have at most 10 words or phrases.',
  )
})

test('a search that fails says so', async () => {
  backendWithSearch(() => problem(500, 'The database is busy.'))
  openAt('/search?q=word')

  expect(await screen.findByRole('alert')).toHaveTextContent(
    'The search failed: The database is busy.',
  )
})

test('the results page without a query asks for one and does not search', async () => {
  const queries = backendWithSearch(() => HttpResponse.json({ results: [], nextCursor: null }))
  openAt('/search')

  expect(
    await screen.findByText('Type what you are looking for into the search field and press Enter.'),
  ).toBeVisible()
  expect(queries).toEqual([])
})

// The menu of a narrow screen

test('the menu of a narrow screen opens without a tooltip and has a button that closes it', async () => {
  window.innerWidth = 375
  backendWithSearch(() => HttpResponse.json({ results: [], nextCursor: null }))
  openAt('/discover')
  await screen.findByRole('heading', { level: 1, name: 'Discover groups' })

  await userEvent.click(screen.getByRole('button', { name: 'Open the menu' }))

  const menu = await screen.findByRole('dialog')
  expect(screen.queryByRole('tooltip')).not.toBeInTheDocument()
  expect(screen.queryByText('Collapse or expand the sidebar')).not.toBeInTheDocument()

  await userEvent.click(within(menu).getByRole('button', { name: 'Close the menu' }))

  await waitFor(() => {
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  })
})

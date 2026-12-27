import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { expect, test } from 'vitest'
import { App } from '@/App'
import type { NewestArticle } from '@/newest/newestState'
import { backendLoggedIn, problem, testSubscription, testThreadArticle } from '@/test/backend'
import { server } from '@/test/server'

function openAt(path: string) {
  window.history.replaceState(null, '', path)
  return render(<App />)
}

function testArticle(articleId: number, overrides: Partial<NewestArticle> = {}): NewestArticle {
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

const NO_ARTICLES = { items: [], nextCursor: null }

/**
 * A backend with the subscribed groups 5 and 6; the list of the newest articles answers with what
 * the handler returns. The result is the cursor of every request, `null` for the first page.
 */
function backendWithNewest(answer: (cursor: string | null) => Response | Promise<Response>) {
  backendLoggedIn()
  const cursors: (string | null)[] = []
  server.use(
    http.get('/api/subscriptions', () =>
      HttpResponse.json([
        testSubscription(5, 'example.talk'),
        testSubscription(6, 'example.other'),
      ]),
    ),
    http.get('/api/newest', ({ request }) => {
      const cursor = new URL(request.url).searchParams.get('cursor')
      cursors.push(cursor)
      return answer(cursor)
    }),
  )
  return cursors
}

// The start page

test('with a subscribed group the start page is the newest articles', async () => {
  backendWithNewest(() => HttpResponse.json(NO_ARTICLES))

  openAt('/')

  expect(await screen.findByRole('heading', { level: 1, name: 'Newest articles' })).toBeVisible()
  expect(window.location.pathname).toBe('/newest')
})

test('without a subscribed group the start page stays the discover view', async () => {
  backendLoggedIn()

  openAt('/')

  expect(await screen.findByRole('heading', { level: 1, name: 'Discover groups' })).toBeVisible()
  expect(window.location.pathname).toBe('/discover')
})

test('when the subscriptions cannot be loaded, the start page is the discover view', async () => {
  backendLoggedIn()
  server.use(http.get('/api/subscriptions', () => problem(500, 'The database is busy.')))

  openAt('/')

  expect(await screen.findByRole('heading', { level: 1, name: 'Discover groups' })).toBeVisible()
})

// The sidebar

test('"Newest" is in the sidebar below "Discover groups" and marked on its page', async () => {
  backendWithNewest(() => HttpResponse.json(NO_ARTICLES))
  openAt('/newest')
  await screen.findByRole('heading', { level: 1, name: 'Newest articles' })

  const sidebar = screen.getByRole('navigation', { name: 'Sidebar' })
  const newest = within(sidebar).getByRole('link', { name: 'Newest' })
  const discover = within(sidebar).getByRole('link', { name: 'Discover groups' })

  expect(newest).toHaveAttribute('href', '/newest')
  expect(newest).toHaveAttribute('data-active', 'true')
  expect(discover).not.toHaveAttribute('data-active', 'true')
  expect(discover.compareDocumentPosition(newest) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
})

// The list

test('an entry shows subject, author, group, date and excerpt; an unread one is bold', async () => {
  backendWithNewest(() =>
    HttpResponse.json({
      items: [
        testArticle(1202, {
          subject: 'Re: Hello',
          author: 'Grace Hopper <grace@example.org>',
          groupName: 'example.other',
          groupId: 6,
          unread: true,
          excerpt: 'Welcome aboard.',
        }),
        testArticle(1201, { subject: 'Hello' }),
      ],
      nextCursor: null,
    }),
  )
  openAt('/newest')

  const entries = within(await screen.findByRole('list', { name: 'Newest articles' })).getAllByRole(
    'listitem',
  )

  expect(entries).toHaveLength(2)
  const [first, second] = entries as [HTMLElement, HTMLElement]
  expect(within(first).getByRole('link', { name: 'Re: Hello' })).toBeVisible()
  expect(within(first).getByRole('heading', { level: 2 })).toHaveClass('font-bold')
  expect(within(first).getByRole('heading', { level: 2 })).toHaveTextContent('(unread)')
  expect(within(first).getByText('Grace Hopper')).toBeVisible()
  expect(within(first).getByText('example.other')).toBeVisible()
  expect(within(first).getByText('Welcome aboard.')).toBeVisible()
  expect(within(first).getByRole('time')).toBeVisible()
  expect(within(second).getByRole('heading', { level: 2 })).not.toHaveClass('font-bold')
  expect(within(second).getByRole('heading', { level: 2 })).not.toHaveTextContent('(unread)')
  expect(within(second).getByText('example.talk')).toBeVisible()
})

test('text of an article is shown as text and never as markup', async () => {
  backendWithNewest(() =>
    HttpResponse.json({
      items: [testArticle(1, { subject: '<b>Bold</b>', excerpt: '<img src=x onerror=alert(1)>' })],
      nextCursor: null,
    }),
  )
  openAt('/newest')

  expect(await screen.findByRole('link', { name: '<b>Bold</b>' })).toBeVisible()
  expect(screen.getByText('<img src=x onerror=alert(1)>')).toBeVisible()
  expect(document.querySelector('main img')).toBeNull()
})

test('a click on an entry opens its thread at that article', async () => {
  backendWithNewest(() =>
    HttpResponse.json({
      items: [testArticle(1202, { subject: 'Re: Hello', unread: true })],
      nextCursor: null,
    }),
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
  openAt('/newest')

  await userEvent.click(await screen.findByRole('link', { name: 'Re: Hello' }))

  expect(await screen.findByRole('list', { name: 'Articles' })).toBeVisible()
  expect(window.location.pathname).toBe('/groups/5/threads/1201')
  expect(new URLSearchParams(window.location.search).get('article')).toBe('1202')
})

test('older articles are loaded with the cursor of the page before', async () => {
  const cursors = backendWithNewest((cursor) =>
    cursor === null
      ? HttpResponse.json({ items: [testArticle(2, { subject: 'Newer' })], nextCursor: 'abc' })
      : HttpResponse.json({ items: [testArticle(1, { subject: 'Older' })], nextCursor: null }),
  )
  openAt('/newest')
  await screen.findByRole('link', { name: 'Newer' })

  await userEvent.click(screen.getByRole('button', { name: 'Show older articles' }))

  expect(await screen.findByRole('link', { name: 'Older' })).toBeVisible()
  expect(screen.getByRole('link', { name: 'Newer' })).toBeVisible()
  expect(cursors).toEqual([null, 'abc'])
  expect(screen.queryByRole('button', { name: 'Show older articles' })).not.toBeInTheDocument()
})

// Nothing to show

test('while the list loads, a skeleton is shown', async () => {
  backendWithNewest(() => new Promise<never>(() => undefined))
  openAt('/newest')

  expect(await screen.findByRole('status', { name: 'Loading the newest articles' })).toBeVisible()
})

test('without articles the page says that the subscribed groups have none yet', async () => {
  backendWithNewest(() => HttpResponse.json(NO_ARTICLES))
  openAt('/newest')

  expect(await screen.findByText('Your subscribed groups have no articles yet.')).toBeVisible()
})

test('without a subscribed group the page leads to the discover view', async () => {
  backendLoggedIn()
  server.use(http.get('/api/newest', () => HttpResponse.json(NO_ARTICLES)))
  openAt('/newest')

  expect(await screen.findByText(/You have not subscribed to a group yet\./)).toBeVisible()
  expect(
    within(screen.getByRole('main')).getByRole('link', { name: 'Discover groups' }),
  ).toHaveAttribute('href', '/discover')
})

test('a list that cannot be loaded says so and can be tried again', async () => {
  let fails = true
  backendWithNewest(() =>
    fails
      ? problem(500, 'The database is busy.')
      : HttpResponse.json({ items: [testArticle(1, { subject: 'Hello' })], nextCursor: null }),
  )
  openAt('/newest')
  expect(await screen.findByRole('alert')).toHaveTextContent(
    'The newest articles could not be loaded: The database is busy.',
  )

  fails = false
  await userEvent.click(screen.getByRole('button', { name: 'Try again' }))

  expect(await screen.findByRole('link', { name: 'Hello' })).toBeVisible()
  await waitFor(() => {
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })
})

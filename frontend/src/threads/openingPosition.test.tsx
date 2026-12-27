import { act, fireEvent, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { App } from '@/App'
import type { components } from '@/api/schema'
import { backendLoggedIn, testSubscription, testThreadArticle } from '@/test/backend'
import { server } from '@/test/server'

type ThreadArticle = components['schemas']['ThreadArticle']

// The thread page opened at one article (spec 014): what loads, and where the article stays

/** Five unread articles; the page is opened at 1203, in the middle. */
const FIVE_ARTICLES: ThreadArticle[] = [
  testThreadArticle(1201, null, 0, { read: false }),
  testThreadArticle(1202, 1201, 1, { read: false }),
  testThreadArticle(1203, 1201, 1, { read: false }),
  testThreadArticle(1204, 1201, 1, { read: false }),
  testThreadArticle(1205, 1201, 1, { read: false }),
]

/**
 * A backend with one thread. It records whose text was asked for and who was marked as read. The
 * text of 1203 is answered when the test says so.
 */
function backendWithThread(articles: ThreadArticle[] = FIVE_ARTICLES, openedFails = false) {
  backendLoggedIn()
  const state = { asked: [] as number[], readIds: [] as number[], answerOpened: () => undefined }
  const openedAnswered = new Promise<void>((resolve) => {
    state.answerOpened = () => {
      resolve()
      return undefined
    }
  })
  server.use(
    http.get('/api/subscriptions', () => HttpResponse.json([testSubscription(5, 'example.talk')])),
    http.get('/api/groups/:groupId/threads/:articleId', () =>
      HttpResponse.json({ rootId: 1201, ignored: false, ignoreRuleIds: [], articles }),
    ),
    http.get('/api/articles/:articleId/content', async ({ params }) => {
      const articleId = Number(params.articleId)
      state.asked.push(articleId)
      if (articleId === 1203) {
        await openedAnswered
        if (openedFails) {
          return HttpResponse.json({ detail: 'No connection' }, { status: 502 })
        }
      }
      return HttpResponse.json({
        articleId,
        body: `Text of ${String(articleId)}`,
        flowed: false,
        delSp: false,
        truncated: false,
        omittedParts: [],
        rawHeaders: 'Subject: Hello\r\nNewsgroups: example.talk\r\n',
      })
    }),
    http.put('/api/articles/:articleId/read', ({ params }) => {
      state.readIds.push(Number(params.articleId))
      return new HttpResponse(null, { status: 204 })
    }),
  )
  return state
}

async function openAtArticle(articleId = 1203) {
  window.history.replaceState(null, '', `/groups/5/threads/1201?article=${String(articleId)}`)
  render(<App />)
  await screen.findByRole('list', { name: 'Articles' })
}

/** Whether an article is on screen when the page looks; every one is, unless a test says so. */
let isOnScreen: (articleId: string | null) => boolean = () => true

/** Time in which a text that should wait would have been asked for. */
async function aMoment() {
  await act(() => new Promise((resolve) => setTimeout(resolve, 50)))
}

/** The IDs of the articles that were scrolled to, in order. */
let scrolledTo: (string | null)[] = []
/** Tells the page that a text was loaded and the page has another height now. */
let pageChangesItsHeight: () => void = () => undefined

beforeEach(() => {
  scrolledTo = []
  vi.spyOn(Element.prototype, 'scrollIntoView').mockImplementation(function (this: Element) {
    scrolledTo.push(this.getAttribute('data-article-id'))
  })
  // Every article fits on the screen, as with placeholders instead of texts.
  vi.stubGlobal(
    'IntersectionObserver',
    class {
      private readonly callback: (entries: { isIntersecting: boolean }[]) => void
      constructor(callback: (entries: { isIntersecting: boolean }[]) => void) {
        this.callback = callback
      }
      observe(element: Element) {
        const row = element.closest('[data-article-id]')
        queueMicrotask(() => {
          act(() => {
            this.callback([
              { isIntersecting: isOnScreen(row?.getAttribute('data-article-id') ?? null) },
            ])
          })
        })
      }
      unobserve() {
        // Everything stays on screen.
      }
      disconnect() {
        // See unobserve.
      }
    },
  )
  vi.stubGlobal(
    'ResizeObserver',
    class {
      private readonly callback: () => void
      constructor(callback: () => void) {
        this.callback = callback
      }
      observe(element: Element) {
        if (element === document.body) {
          pageChangesItsHeight = this.callback
        }
      }
      unobserve() {
        // The test decides when the page changes its height.
      }
      disconnect() {
        // See unobserve.
      }
    },
  )
  isOnScreen = () => true
})

afterEach(() => {
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
})

test('the opened article loads first, then the one above it, and so on up the page', async () => {
  const backend = backendWithThread()
  await openAtArticle()
  await waitFor(() => {
    expect(backend.asked).toEqual([1203])
  })
  await aMoment()
  expect(backend.asked).toEqual([1203])

  backend.answerOpened()

  expect(await screen.findByText('Text of 1201')).toBeInTheDocument()
  expect(await screen.findByText('Text of 1205')).toBeInTheDocument()
  expect(backend.asked[0]).toBe(1203)
  expect(backend.asked.indexOf(1202)).toBeLessThan(backend.asked.indexOf(1201))
  expect([...backend.asked].sort()).toEqual([1201, 1202, 1203, 1204, 1205])
})

test('an article that the texts push off the screen is not loaded and not marked as read', async () => {
  const backend = backendWithThread()
  // The text of 1202 fills the space above the opened article.
  isOnScreen = (articleId) =>
    articleId !== '1201' || !document.body.textContent.includes('Text of 1202')
  await openAtArticle()
  backend.answerOpened()

  expect(await screen.findByText('Text of 1202')).toBeInTheDocument()
  expect(await screen.findByText('Text of 1205')).toBeInTheDocument()
  await aMoment()
  expect(backend.asked).not.toContain(1201)
  expect(backend.readIds).not.toContain(1201)
})

test('an article above without a text, by an ignored author, is passed over', async () => {
  const backend = backendWithThread(
    FIVE_ARTICLES.map((article) =>
      article.id === 1202 ? { ...article, ignoredAuthor: true } : article,
    ),
  )
  await openAtArticle()
  backend.answerOpened()

  expect(await screen.findByText('Text of 1201')).toBeInTheDocument()
  expect(backend.asked).not.toContain(1202)
})

test('when the opened article cannot be loaded, the others do not wait for it', async () => {
  const backend = backendWithThread(FIVE_ARTICLES, true)
  await openAtArticle()
  backend.answerOpened()

  expect(await screen.findByText(/The text could not be loaded/)).toBeInTheDocument()
  expect(await screen.findByText('Text of 1204')).toBeInTheDocument()
  expect(await screen.findByText('Text of 1201')).toBeInTheDocument()
})

test('an opened article that shows no text, by an ignored author, holds nothing back', async () => {
  const backend = backendWithThread(
    FIVE_ARTICLES.map((article) =>
      article.id === 1203 ? { ...article, ignoredAuthor: true } : article,
    ),
  )
  await openAtArticle()

  expect(await screen.findByText('Text of 1201')).toBeInTheDocument()
  expect(await screen.findByText('Text of 1205')).toBeInTheDocument()
  expect(backend.asked).not.toContain(1203)
})

test('a key that goes to another article does not wait for the opened one', async () => {
  const backend = backendWithThread()
  await openAtArticle()
  await waitFor(() => {
    expect(backend.asked).toEqual([1203])
  })

  await userEvent.keyboard('k')

  expect(await screen.findByText('Text of 1202')).toBeInTheDocument()
  expect(scrolledTo.at(-1)).toBe('1202')
})

test('the opened article stays in its place while texts load, until the owner does something', async () => {
  const backend = backendWithThread()
  await openAtArticle()
  backend.answerOpened()
  await screen.findByText('Text of 1201')
  const before = scrolledTo.length

  pageChangesItsHeight()
  expect(scrolledTo).toHaveLength(before + 1)
  expect(new Set(scrolledTo)).toEqual(new Set(['1203']))

  fireEvent.pointerDown(document.body)
  pageChangesItsHeight()
  expect(scrolledTo).toHaveLength(before + 1)
})

test('when the owner scrolls, with the wheel or the scrollbar, nothing waits any more', async () => {
  const backend = backendWithThread()
  await openAtArticle()
  await waitFor(() => {
    expect(backend.asked).toEqual([1203])
  })

  // The page did not move: the scroll event is the one of the page's own scrolling.
  fireEvent.scroll(window)
  await aMoment()
  expect(backend.asked).toEqual([1203])

  // The scrollbar gives no other event than the scroll.
  const opened = document.querySelector('[data-article-id="1203"]')
  vi.spyOn(opened as Element, 'getBoundingClientRect').mockReturnValue(new DOMRect(0, 200, 0, 0))
  fireEvent.scroll(window)

  expect(await screen.findByText('Text of 1201')).toBeInTheDocument()
  const before = scrolledTo.length
  pageChangesItsHeight()
  expect(scrolledTo).toHaveLength(before)
})

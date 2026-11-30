import '@testing-library/jest-dom/vitest'
import { cleanup, configure } from '@testing-library/react'
import { toast } from 'sonner'
import { afterAll, afterEach, beforeAll } from 'vitest'
import { server } from '@/test/server'

// The first test of a file draws the application for the first time, which can take more than
// the second a test waits for something to appear by default. Then tests failed by chance.
configure({ asyncUtilTimeout: 4000 })

// jsdom has no media queries; the sidebar asks for one to tell a narrow window from a wide one.
window.matchMedia = (query: string) =>
  ({
    matches: false,
    media: query,
    onchange: null,
    addEventListener: () => undefined,
    removeEventListener: () => undefined,
    dispatchEvent: () => false,
  }) as unknown as MediaQueryList

// jsdom does not observe element sizes; the checkbox component asks for an observer.
window.ResizeObserver = class {
  observe() {
    // Nothing changes its size in a test.
  }
  unobserve() {
    // See observe.
  }
  disconnect() {
    // See observe.
  }
}

// jsdom does not capture pointers; toasts and menus ask for it when they are pressed.
Element.prototype.setPointerCapture = () => undefined
Element.prototype.releasePointerCapture = () => undefined
Element.prototype.hasPointerCapture = () => false

// jsdom does not scroll; the application scrolls to the top when a view opens, and the keys of
// spec 014 scroll to an article or by a screen.
window.scrollTo = () => undefined
window.scrollBy = () => undefined
Element.prototype.scrollIntoView = () => undefined
// The article pane of the classic view (spec 019) scrolls on its own.
Element.prototype.scrollTo = () => undefined
Element.prototype.scrollBy = () => undefined

// A request no test has mocked is a mistake in the test, so it fails instead of reaching the network.
beforeAll(() => {
  server.listen({ onUnhandledFrame: 'error' })
})

afterEach(() => {
  server.resetHandlers()
  // Toasts are kept outside the page; one test must not see those of another.
  toast.dismiss()
  cleanup()
  // Every test starts at the start page and without cookies.
  window.history.replaceState(null, '', '/')
  for (const cookie of document.cookie.split('; ')) {
    const name = cookie.split('=')[0] ?? ''
    document.cookie = `${name}=; expires=Thu, 01 Jan 1970 00:00:00 GMT; path=/`
  }
})

afterAll(() => {
  server.close()
})

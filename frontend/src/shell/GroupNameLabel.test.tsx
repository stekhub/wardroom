import { render, screen } from '@testing-library/react'
import { afterEach, expect, test, vi } from 'vitest'
import { GroupNameLabel } from '@/shell/GroupNameLabel'

/** The width of one character in these tests. */
const CHARACTER = 10

/** Gives the label a place of this width, and its text the width of its characters. */
function placeOf(width: number) {
  vi.spyOn(HTMLElement.prototype, 'clientWidth', 'get').mockReturnValue(width)
  vi.spyOn(HTMLElement.prototype, 'scrollWidth', 'get').mockImplementation(function (
    this: HTMLElement,
  ) {
    const visible = this.querySelector('[aria-hidden]') ?? this
    return (visible.textContent.length || 0) * CHARACTER
  })
}

afterEach(() => {
  vi.restoreAllMocks()
})

test('a name that fits is shown in full', () => {
  placeOf(400)
  render(<GroupNameLabel name="comp.lang.javascript.frameworks" />)

  expect(screen.getByText('comp.lang.javascript.frameworks')).toBeVisible()
})

test('a name that does not fit loses as few leading parts as needed', () => {
  // Room for 26 characters: "c.l.javascript.frameworks" has 25.
  placeOf(26 * CHARACTER)
  render(<GroupNameLabel name="comp.lang.javascript.frameworks" />)

  const short = screen.getByText('c.l.javascript.frameworks')
  expect(short).toHaveAttribute('aria-hidden', 'true')
  // The full name is the tooltip and what a screen reader reads.
  const full = screen.getByText('comp.lang.javascript.frameworks')
  expect(full).toHaveClass('sr-only')
  expect(full.parentElement).toHaveAttribute('title', 'comp.lang.javascript.frameworks')
})

test('a name that never fits keeps its last part, and its end is cut by the ellipsis', () => {
  placeOf(5 * CHARACTER)
  render(<GroupNameLabel name="comp.lang.javascript.frameworks" />)

  expect(screen.getByText('c.l.j.frameworks').parentElement).toHaveClass('truncate')
})

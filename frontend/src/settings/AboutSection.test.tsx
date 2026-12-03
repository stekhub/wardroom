import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { expect, test } from 'vitest'
import { App } from '@/App'
import { REPOSITORY } from '@/settings/AboutSection'
import { backendLoggedIn, problem, TEST_SETTINGS } from '@/test/backend'
import { server } from '@/test/server'

async function openAboutSection() {
  window.history.replaceState(null, '', '/settings/about')
  render(<App />)
  await screen.findByRole('heading', { name: 'About' })
}

test('the section shows the version of the backend', async () => {
  backendLoggedIn()

  await openAboutSection()

  expect(await screen.findByText('Version 0.9.0')).toBeVisible()
  expect(screen.getByRole('img', { name: 'Wardroom' })).toBeVisible()
})

test('a build without version information is a development build', async () => {
  backendLoggedIn()
  server.use(http.get('/api/about', () => HttpResponse.json({ version: null, windowsApp: false })))

  await openAboutSection()

  expect(await screen.findByText('Development build')).toBeVisible()
})

test('a version that cannot be loaded is said so, and the links stay', async () => {
  backendLoggedIn()
  server.use(http.get('/api/about', () => problem(500, 'Something went wrong.')))

  await openAboutSection()

  expect(await screen.findByText('The version could not be loaded.')).toBeVisible()
  expect(screen.getByRole('link', { name: /Source code/ })).toBeVisible()
})

test('the license, the source code, the user guide and the issues are linked in a new tab', async () => {
  backendLoggedIn()

  await openAboutSection()

  expect(
    screen.getByText(
      /free software under the GNU Affero General Public License, version 3 or later/,
    ),
  ).toBeVisible()
  const links = {
    license: `${REPOSITORY}/blob/main/LICENSE`,
    'additional terms': `${REPOSITORY}/blob/main/LICENSE-ADDITIONAL-TERMS.md`,
    'Source code': REPOSITORY,
    'User guide': `${REPOSITORY}/blob/main/docs/user-guide.md`,
    'How to update': `${REPOSITORY}/blob/main/docs/user-guide.md#backups-and-updates`,
    'Report a problem': `${REPOSITORY}/issues`,
  }
  for (const [name, address] of Object.entries(links)) {
    const link = screen.getByRole('link', { name: `${name} (opens in a new tab)` })
    expect(link).toHaveAttribute('href', address)
    expect(link).toHaveAttribute('target', '_blank')
    expect(link).toHaveAttribute('rel', 'noopener noreferrer')
  }
  expect(REPOSITORY).toBe('https://github.com/stekhub/wardroom')
})

const RELEASE_NOTES = 'https://github.com/stekhub/wardroom/releases/tag/v1.1.0'

/** The backend knows a newer version until it is dismissed. */
function backendWithNewerVersion() {
  const dismissed: string[] = []
  server.use(
    http.get('/api/update', () =>
      HttpResponse.json(
        dismissed.length > 0
          ? { availableVersion: null, releaseNotesUrl: null }
          : { availableVersion: '1.1.0', releaseNotesUrl: RELEASE_NOTES },
      ),
    ),
    http.post('/api/update/dismiss', async ({ request }) => {
      dismissed.push(((await request.json()) as { version: string }).version)
      return new HttpResponse(null, { status: 204 })
    }),
  )
  return dismissed
}

test('without a newer version there is no hint', async () => {
  backendLoggedIn()

  await openAboutSection()

  expect(await screen.findByText('Version 0.9.0')).toBeVisible()
  expect(screen.getByRole('link', { name: 'Settings' })).toBeVisible()
  expect(screen.queryByTestId('update-dot')).not.toBeInTheDocument()
  expect(screen.queryByText(/is available/)).not.toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Dismiss' })).not.toBeInTheDocument()
})

test('a newer version is marked on the settings button and on "About", and said in the section', async () => {
  backendLoggedIn()
  backendWithNewerVersion()

  await openAboutSection()

  expect(await screen.findByText('Wardroom 1.1.0 is available.')).toBeVisible()
  const settingsButton = screen.getByRole('link', {
    name: 'Settings · Wardroom 1.1.0 is available',
  })
  expect(within(settingsButton).getByTestId('update-dot')).toBeInTheDocument()
  const aboutEntry = within(
    screen.getByRole('navigation', { name: 'Settings sections' }),
  ).getByRole('link', { name: /^About ?\(Wardroom 1\.1\.0 is available\)$/ })
  expect(within(aboutEntry).getByTestId('update-dot')).toBeInTheDocument()
  const releaseNotes = screen.getByRole('link', { name: 'Release notes (opens in a new tab)' })
  expect(releaseNotes).toHaveAttribute('href', RELEASE_NOTES)
  expect(releaseNotes).toHaveAttribute('target', '_blank')
  expect(releaseNotes).toHaveAttribute('rel', 'noopener noreferrer')
})

test('"Dismiss" hides the line and the dots and tells the backend the version', async () => {
  backendLoggedIn()
  const dismissed = backendWithNewerVersion()
  await openAboutSection()

  await userEvent.click(await screen.findByRole('button', { name: 'Dismiss' }))

  await waitFor(() => {
    expect(screen.queryByText('Wardroom 1.1.0 is available.')).not.toBeInTheDocument()
  })
  expect(dismissed).toEqual(['1.1.0'])
  expect(screen.queryByTestId('update-dot')).not.toBeInTheDocument()
  expect(screen.getByRole('link', { name: 'Settings' })).toBeVisible()
})

test('a hint that could not be dismissed stays', async () => {
  backendLoggedIn()
  backendWithNewerVersion()
  server.use(http.post('/api/update/dismiss', () => problem(500, 'Something went wrong.')))
  await openAboutSection()

  await userEvent.click(await screen.findByRole('button', { name: 'Dismiss' }))

  expect(await screen.findByText(/Something went wrong/)).toBeVisible()
  expect(screen.getByText('Wardroom 1.1.0 is available.')).toBeVisible()
})

test('the hint is asked for again when the settings are opened, and not otherwise', async () => {
  backendLoggedIn()
  let requests = 0
  server.use(
    http.get('/api/update', () => {
      requests += 1
      return HttpResponse.json({ availableVersion: null, releaseNotesUrl: null })
    }),
  )
  window.history.replaceState(null, '', '/')
  render(<App />)
  const settingsButton = await screen.findByRole('link', { name: 'Settings' })
  await waitFor(() => {
    expect(requests).toBe(1)
  })

  await userEvent.click(settingsButton)

  await screen.findByRole('heading', { level: 1, name: 'Settings' })
  await waitFor(() => {
    expect(requests).toBe(2)
  })
})

test('"Check for new versions" is on by default and is saved with its button', async () => {
  backendLoggedIn()
  const hintWasAskedFor: boolean[] = []
  let saved: unknown
  server.use(
    http.put('/api/settings', async ({ request }) => {
      saved = await request.json()
      return HttpResponse.json(saved as Record<string, unknown>)
    }),
  )
  await openAboutSection()

  const checkbox = await screen.findByRole('checkbox', { name: 'Check for new versions' })
  expect(checkbox).toBeChecked()
  expect(checkbox).toHaveAccessibleDescription(
    'Once a day, Wardroom asks GitHub for the latest release. It sends the version of Wardroom and nothing else.',
  )
  const save = screen.getByRole('button', { name: 'Save' })
  expect(save).toBeDisabled()

  server.use(
    http.get('/api/update', () => {
      hintWasAskedFor.push(true)
      return HttpResponse.json({ availableVersion: null, releaseNotesUrl: null })
    }),
  )
  await userEvent.click(checkbox)
  await userEvent.click(save)

  expect(await screen.findByText('Settings saved')).toBeVisible()
  expect(saved).toEqual({ ...TEST_SETTINGS, updateCheckEnabled: false })
  expect(checkbox).not.toBeChecked()
  expect(save).toBeDisabled()
  await waitFor(() => {
    expect(hintWasAskedFor).toHaveLength(1)
  })
})

test('the Windows app says what it is and how it is updated', async () => {
  backendLoggedIn()
  backendWithNewerVersion()
  server.use(
    http.get('/api/about', () => HttpResponse.json({ version: '1.0.0', windowsApp: true })),
  )

  await openAboutSection()

  expect(await screen.findByText('Version 1.0.0 · Windows app')).toBeVisible()
  expect(await screen.findByText('Wardroom 1.1.0 is available.')).toBeVisible()
  expect(screen.getByText('winget upgrade stekhub.Wardroom')).toBeVisible()
  expect(screen.getByText(/Update with:/)).toBeVisible()
})

test('outside the Windows app the hint names no winget command', async () => {
  backendLoggedIn()
  backendWithNewerVersion()

  await openAboutSection()

  expect(await screen.findByText('Wardroom 1.1.0 is available.')).toBeVisible()
  expect(screen.getByText('Version 0.9.0')).toBeVisible()
  expect(screen.queryByText(/winget/)).not.toBeInTheDocument()
  expect(screen.queryByText(/Windows app/)).not.toBeInTheDocument()
})

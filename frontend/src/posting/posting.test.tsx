import {
  type BoundFunctions,
  fireEvent,
  type queries,
  render,
  screen,
  waitFor,
  within,
} from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { expect, test } from 'vitest'
import { App } from '@/App'
import type { components } from '@/api/schema'
import {
  backendLoggedIn,
  backendLoggedOut,
  problem,
  testGroup,
  testSubscription,
  testThreadArticle,
  testThreadPage,
} from '@/test/backend'
import { server } from '@/test/server'

type PostingIdentity = components['schemas']['PostingIdentity']
type ThreadArticle = components['schemas']['ThreadArticle']
type Subscription = components['schemas']['Subscription']
type Group = components['schemas']['Group']
type ArticleDraft = components['schemas']['ArticleDraft']

const JANE: PostingIdentity = { name: 'Jane Doe', email: 'jane@example.org', signature: null }
const MESSAGE_ID = '<abcdefghijklmnopqrst@example.org>'

/** The Message-IDs the backend creates, in their order from 1. */
function messageIdOf(number: number) {
  return `<message-id-number-${String(number)}@example.org>`
}

function openAt(path: string) {
  window.history.replaceState(null, '', path)
  return render(<App />)
}

interface Start {
  identity?: PostingIdentity
  articles?: ThreadArticle[]
  postingStatus?: Subscription['postingStatus']
  /** The text and the headers of every article of the thread. */
  body?: string
  rawHeaders?: string
  /** Further subscribed groups, besides group 5. */
  alsoSubscribed?: Subscription[]
  /** The group list of the server, which the field "Newsgroup" searches. */
  groupList?: Group[]
}

/**
 * A backend with the subscribed group 5 on server 1, a thread whose articles all have the same
 * text, and a posting identity. A post is accepted. It is stored as the backend does it (spec 024):
 * as article 90 with group 5 when it goes there, otherwise as article 91 with the first subscribed
 * group it goes to, otherwise not at all.
 */
function backendForPosting(start: Start = {}) {
  backendLoggedIn()
  const state = {
    identity: start.identity ?? JANE,
    articles: start.articles ?? [testThreadArticle(31, null, 0)],
    storedIdentities: [] as unknown[],
    drafts: [] as ArticleDraft[],
    createdMessageIds: 0,
    threadRequests: 0,
    groupSearches: [] as string[],
  }
  const subscriptions = [
    testSubscription(5, 'example.talk', { postingStatus: start.postingStatus ?? 'ALLOWED' }),
    ...(start.alsoSubscribed ?? []),
  ]
  server.use(
    http.get('/api/subscriptions', () => HttpResponse.json(subscriptions)),
    http.get('/api/servers/:serverId/groups', ({ request }) => {
      const parameters = new URL(request.url).searchParams
      const query = parameters.get('q') ?? ''
      state.groupSearches.push(query)
      const items = (start.groupList ?? [])
        .filter((group) => group.name.includes(query))
        .slice(0, Number(parameters.get('size')))
      return HttpResponse.json({
        items,
        page: 0,
        size: Number(parameters.get('size')),
        total: items.length,
        activityKnown: false,
      })
    }),
    http.get('/api/groups/:groupId/threads', () => HttpResponse.json(testThreadPage([]))),
    http.get('/api/groups/:groupId/threads/:articleId', () => {
      state.threadRequests++
      return HttpResponse.json({
        rootId: state.articles[0]?.id ?? 0,
        ignored: false,
        ignoreRuleIds: [],
        articles: state.articles,
      })
    }),
    http.get('/api/articles/:articleId/content', ({ params }) =>
      HttpResponse.json({
        articleId: Number(params.articleId),
        body: start.body ?? 'First line\nSecond line\n-- \nAda',
        flowed: false,
        delSp: false,
        truncated: false,
        omittedParts: [],
        rawHeaders: start.rawHeaders ?? 'Subject: Hello\r\nNewsgroups: example.talk\r\n',
      }),
    ),
    http.put('/api/articles/:articleId/read', () => new HttpResponse(null, { status: 204 })),
    http.get('/api/servers/:serverId/identity', () => HttpResponse.json(state.identity)),
    http.put('/api/servers/:serverId/identity', async ({ request }) => {
      const identity = (await request.json()) as PostingIdentity
      state.storedIdentities.push(identity)
      state.identity = identity
      return HttpResponse.json(identity)
    }),
    http.post('/api/groups/:groupId/message-ids', () => {
      state.createdMessageIds++
      return HttpResponse.json({ messageId: messageIdOf(state.createdMessageIds) }, { status: 201 })
    }),
    http.post('/api/groups/:groupId/articles', async ({ request }) => {
      const draft = (await request.json()) as ArticleDraft
      state.drafts.push(draft)
      return HttpResponse.json(posted(draft, subscriptions), { status: 201 })
    }),
  )
  return state
}

/** What the backend answers to a post it accepted. */
function posted(draft: ArticleDraft, subscriptions: Subscription[]) {
  const newsgroups = draft.newsgroups ?? []
  if (newsgroups.includes('example.talk')) {
    return { articleId: 90, rootId: 31, messageId: MESSAGE_ID, storedInGroupId: 5 }
  }
  const subscribedName = newsgroups.find((name) =>
    subscriptions.some((subscription) => subscription.name === name),
  )
  const stored = subscriptions.find((subscription) => subscription.name === subscribedName)
  return stored === undefined
    ? { articleId: null, rootId: null, messageId: MESSAGE_ID, storedInGroupId: null }
    : { articleId: 91, rootId: 91, messageId: MESSAGE_ID, storedInGroupId: stored.groupId }
}

/** The groups in the field "Newsgroup" of an editor. */
function groupsOf(editor: BoundFunctions<typeof queries>) {
  return within(editor.getByRole('list', { name: 'Chosen newsgroups' }))
    .getAllByRole('listitem')
    .map((item) => item.textContent)
}

/** Adds a group in the field "Newsgroup": types, waits for the suggestion and chooses it. */
async function addGroup(editor: BoundFunctions<typeof queries>, typed: string, name: string) {
  await userEvent.type(editor.getByRole('combobox', { name: 'Newsgroup' }), typed)
  await userEvent.click(await editor.findByRole('option', { name }))
}

/** The answer of a server that did not take the article. */
function refusal(type: string, detail: string) {
  return HttpResponse.json(
    { type, title: 'Bad Gateway', status: 502, detail, messageId: MESSAGE_ID },
    { status: 502, headers: { 'Content-Type': 'application/problem+json' } },
  )
}

async function openReply() {
  await screen.findByText(/First line/)
  await userEvent.click(screen.getByRole('button', { name: 'Reply' }))
  return within(await screen.findByRole('form', { name: 'Reply' }))
}

// Posting identity

test('an editor without an identity asks for it first and continues with the editor', async () => {
  const backend = backendForPosting({ identity: { name: null, email: null, signature: null } })
  openAt('/groups/5/new')

  const prompt = within(await screen.findByRole('region', { name: 'Posting identity' }))
  expect(prompt.getByText('Who are you posting as?')).toBeVisible()
  expect(screen.queryByRole('textbox', { name: 'Subject' })).not.toBeInTheDocument()

  await userEvent.click(prompt.getByRole('button', { name: 'Save and continue' }))
  expect(prompt.getByText('Enter the name your posts are sent with.')).toBeVisible()
  expect(prompt.getByText('Enter an email address of the form name@example.org.')).toBeVisible()
  expect(backend.storedIdentities).toEqual([])

  await userEvent.type(prompt.getByRole('textbox', { name: 'Name' }), 'Jane Doe')
  await userEvent.type(prompt.getByRole('textbox', { name: 'Email address' }), 'jane@example.org')
  await userEvent.click(prompt.getByRole('button', { name: 'Save and continue' }))

  expect(await screen.findByRole('textbox', { name: 'Subject' })).toBeVisible()
  expect(backend.storedIdentities).toEqual([
    { name: 'Jane Doe', email: 'jane@example.org', signature: null },
  ])
})

test('the settings section stores the identity and warns about a long signature', async () => {
  const backend = backendForPosting({ identity: { ...JANE, signature: 'Jane' } })
  openAt('/settings/posting-identity')

  const name = await screen.findByRole('textbox', { name: 'Name' })
  expect(name).toHaveValue('Jane Doe')
  expect(screen.getByRole('textbox', { name: 'Email address' })).toHaveValue('jane@example.org')
  const signature = screen.getByRole('textbox', { name: 'Signature (optional)' })
  expect(screen.queryByText(/more than 4 lines/)).not.toBeInTheDocument()

  await userEvent.clear(signature)
  await userEvent.type(signature, '1{Enter}2{Enter}3{Enter}4{Enter}5')
  expect(screen.getByText(/more than 4 lines/)).toBeVisible()
  await userEvent.clear(name)
  await userEvent.type(name, 'J. Doe')
  await userEvent.click(screen.getByRole('button', { name: 'Save' }))

  expect(await screen.findByText('Posting identity saved')).toBeVisible()
  expect(backend.storedIdentities).toEqual([
    { name: 'J. Doe', email: 'jane@example.org', signature: '1\n2\n3\n4\n5' },
  ])
})

test('an identity the backend refuses shows the rule at its field', async () => {
  backendForPosting()
  server.use(
    http.put('/api/servers/:serverId/identity', () =>
      HttpResponse.json(
        {
          status: 400,
          detail: 'Invalid',
          errors: [{ field: 'email', message: 'Enter an email address of the form x.' }],
        },
        { status: 400, headers: { 'Content-Type': 'application/problem+json' } },
      ),
    ),
  )
  openAt('/settings/posting-identity')

  await userEvent.click(await screen.findByRole('button', { name: 'Save' }))

  expect(await screen.findByText('Enter an email address of the form x.')).toBeVisible()
})

// New discussion

test('a new discussion is sent from its own page and leads to its thread', async () => {
  const backend = backendForPosting({ identity: { ...JANE, signature: 'Jane' } })
  openAt('/groups/5')

  await userEvent.click(await screen.findByRole('link', { name: 'New discussion' }))
  expect(window.location.pathname).toBe('/groups/5/new')
  const editor = within(await screen.findByRole('form', { name: 'New discussion' }))
  expect(editor.getByText('example.talk')).toBeVisible()
  expect(editor.getByRole('checkbox', { name: 'Add my signature' })).toBeChecked()

  await userEvent.click(editor.getByRole('button', { name: 'Send' }))
  expect(editor.getByText('Enter a subject.')).toBeVisible()
  expect(editor.getByText('Enter a text.')).toBeVisible()
  expect(backend.drafts).toEqual([])

  await userEvent.type(editor.getByRole('textbox', { name: 'Subject' }), 'Hello 🙂')
  await userEvent.type(editor.getByRole('textbox', { name: 'Text' }), 'First{Enter}Second')
  await userEvent.click(editor.getByRole('checkbox', { name: 'Add my signature' }))
  await userEvent.click(editor.getByRole('button', { name: 'Send' }))

  await waitFor(() => {
    expect(window.location.pathname).toBe('/groups/5/threads/90')
  })
  expect(backend.drafts).toEqual([
    {
      parentId: null,
      newsgroups: ['example.talk'],
      followupTo: null,
      subject: 'Hello 🙂',
      body: 'First\nSecond',
      includeSignature: false,
      messageId: messageIdOf(1),
      retry: false,
    },
  ])
})

test('a group that does not allow posting has no "New discussion" and no "Reply"', async () => {
  backendForPosting({ postingStatus: 'NOT_ALLOWED' })
  const { unmount } = openAt('/groups/5')
  await screen.findByText('No posting')
  expect(screen.queryByRole('link', { name: 'New discussion' })).not.toBeInTheDocument()
  unmount()

  openAt('/groups/5/threads/31')
  await screen.findByText(/First line/)
  expect(screen.queryByRole('button', { name: 'Reply' })).not.toBeInTheDocument()
  unmount()

  openAt('/groups/5/new')
  expect(await screen.findByText('This group does not allow posting')).toBeVisible()
})

test('a moderated group says that the post goes to the moderator', async () => {
  backendForPosting({ postingStatus: 'MODERATED' })
  openAt('/groups/5/new')

  expect(
    await screen.findByText(/Your post is sent to the moderator and appears after approval/),
  ).toBeVisible()
})

// Replies

test('a reply starts with the quoted text of the article, without its signature', async () => {
  const backend = backendForPosting()
  openAt('/groups/5/threads/31')

  const editor = await openReply()

  expect(editor.getByRole('textbox', { name: 'Subject' })).toHaveValue('Re: Hello')
  expect(editor.getByRole('textbox', { name: 'Text' })).toHaveValue(
    'Ada Lovelace wrote:\n> First line\n> Second line\n\n',
  )
  expect(groupsOf(editor)).toEqual(['example.talk'])
  // No signature is set, so there is nothing to leave out.
  expect(editor.queryByRole('checkbox')).not.toBeInTheDocument()

  await userEvent.type(editor.getByRole('textbox', { name: 'Text' }), 'My answer')
  await userEvent.click(editor.getByRole('button', { name: 'Send' }))

  expect(await screen.findByText('Your post was sent')).toBeVisible()
  expect(screen.queryByRole('form', { name: 'Reply' })).not.toBeInTheDocument()
  expect(backend.drafts).toEqual([
    {
      parentId: 31,
      newsgroups: ['example.talk'],
      followupTo: null,
      subject: 'Re: Hello',
      body: 'Ada Lovelace wrote:\n> First line\n> Second line\n\nMy answer',
      includeSignature: true,
      messageId: messageIdOf(1),
      retry: false,
    },
  ])
  // The thread is asked for again, so the reply appears in it.
  expect(backend.threadRequests).toBe(2)
})

test('only what is selected in the article is quoted', async () => {
  backendForPosting()
  openAt('/groups/5/threads/31')
  const line = await screen.findByText(/Second line/)
  const range = document.createRange()
  const textNode = [...line.childNodes].find((node) => node.textContent?.includes('Second line'))
  const start = (textNode?.textContent ?? '').indexOf('Second')
  range.setStart(textNode as Node, start)
  range.setEnd(textNode as Node, start + 'Second line'.length)
  window.getSelection()?.removeAllRanges()
  window.getSelection()?.addRange(range)

  // A click that leaves the selection as it is.
  fireEvent.click(screen.getByRole('button', { name: 'Reply' }))

  const editor = within(await screen.findByRole('form', { name: 'Reply' }))
  expect(editor.getByRole('textbox', { name: 'Text' })).toHaveValue(
    'Ada Lovelace wrote:\n> Second line\n\n',
  )
  window.getSelection()?.removeAllRanges()
})

test('an article whose author asked for replies by email cannot be answered', async () => {
  backendForPosting({ rawHeaders: 'Newsgroups: example.talk\r\nFollowup-To: poster\r\n' })
  openAt('/groups/5/threads/31')

  expect(
    await screen.findByText('The author asked for replies by email. Wardroom does not send email.'),
  ).toBeVisible()
  expect(screen.queryByRole('button', { name: 'Reply' })).not.toBeInTheDocument()
})

test('a text that is mostly quoted shows a warning until enough is written', async () => {
  backendForPosting()
  openAt('/groups/5/threads/31')

  const editor = await openReply()

  expect(editor.getByText(/Most of this text is quoted/)).toBeVisible()
  await userEvent.type(
    editor.getByRole('textbox', { name: 'Text' }),
    'One{Enter}Two{Enter}Three{Enter}Four',
  )
  expect(editor.queryByText(/Most of this text is quoted/)).not.toBeInTheDocument()
  expect(editor.getByRole('button', { name: 'Send' })).toBeEnabled()
})

test('an article that waits for its place on the server is marked "Sent"', async () => {
  backendForPosting({
    articles: [testThreadArticle(31, null, 0), testThreadArticle(90, 31, 1, { sent: true })],
  })
  openAt('/groups/5/threads/31')

  await screen.findAllByText(/First line/)
  expect(screen.getAllByText('Sent')).toHaveLength(1)
  // It has no place in the group yet, so it cannot be marked as unread (ADR 0038). The other can.
  const [listedArticle, sentArticle] = screen.getAllByRole('article')
  if (listedArticle === undefined || sentArticle === undefined) {
    throw new Error('The page has fewer than two articles')
  }
  await userEvent.click(within(listedArticle).getByRole('button', { name: 'More actions' }))
  expect(await screen.findByRole('menuitem', { name: 'Mark as unread' })).toBeVisible()
  await userEvent.keyboard('{Escape}')
  await userEvent.click(within(sentArticle).getByRole('button', { name: 'More actions' }))
  expect(await screen.findByRole('menuitem', { name: 'Ignore author' })).toBeVisible()
  expect(screen.queryByRole('menuitem', { name: 'Mark as unread' })).not.toBeInTheDocument()
})

// Drafts

test('leaving an editor with a changed draft asks before it is discarded', async () => {
  backendForPosting()
  openAt('/groups/5/threads/31')

  // An untouched reply closes at once.
  let editor = await openReply()
  await userEvent.click(editor.getByRole('button', { name: 'Cancel' }))
  expect(screen.queryByRole('form', { name: 'Reply' })).not.toBeInTheDocument()

  editor = await openReply()
  await userEvent.type(editor.getByRole('textbox', { name: 'Text' }), 'My answer')
  await userEvent.click(editor.getByRole('button', { name: 'Cancel' }))
  let dialog = within(await screen.findByRole('alertdialog'))
  expect(dialog.getByText('Discard draft?')).toBeVisible()
  await userEvent.click(dialog.getByRole('button', { name: 'Keep writing' }))
  expect(screen.getByRole('textbox', { name: 'Text' })).toHaveValue(
    'Ada Lovelace wrote:\n> First line\n> Second line\n\nMy answer',
  )

  // Leaving the page asks as well.
  await userEvent.click(screen.getByRole('link', { name: 'Back to example.talk' }))
  dialog = within(await screen.findByRole('alertdialog'))
  await userEvent.click(dialog.getByRole('button', { name: 'Keep writing' }))
  expect(window.location.pathname).toBe('/groups/5/threads/31')

  await userEvent.click(screen.getByRole('button', { name: 'Cancel' }))
  dialog = within(await screen.findByRole('alertdialog'))
  await userEvent.click(dialog.getByRole('button', { name: 'Discard' }))
  await waitFor(() => {
    expect(screen.queryByRole('form', { name: 'Reply' })).not.toBeInTheDocument()
  })
  expect(window.location.pathname).toBe('/groups/5/threads/31')
})

test('collapsing the article a reply is written below asks before the draft is discarded', async () => {
  backendForPosting()
  openAt('/groups/5/threads/31')

  // An untouched reply closes with its article, and "Reply" can be used again afterwards.
  await openReply()
  await userEvent.click(screen.getByRole('button', { name: 'Collapse' }))
  expect(screen.queryByRole('form', { name: 'Reply' })).not.toBeInTheDocument()
  await userEvent.click(screen.getByRole('button', { name: 'Expand' }))

  const editor = await openReply()
  await userEvent.type(editor.getByRole('textbox', { name: 'Text' }), 'My answer')
  await userEvent.click(screen.getByRole('button', { name: 'Collapse' }))
  let dialog = within(await screen.findByRole('alertdialog'))
  expect(dialog.getByText('Discard draft?')).toBeVisible()
  await userEvent.click(dialog.getByRole('button', { name: 'Keep writing' }))
  expect(screen.getByRole('textbox', { name: 'Text' })).toHaveValue(
    'Ada Lovelace wrote:\n> First line\n> Second line\n\nMy answer',
  )

  await userEvent.click(screen.getByRole('button', { name: 'Collapse' }))
  dialog = within(await screen.findByRole('alertdialog'))
  await userEvent.click(dialog.getByRole('button', { name: 'Discard' }))
  await waitFor(() => {
    expect(screen.queryByRole('form', { name: 'Reply' })).not.toBeInTheDocument()
  })
  expect(screen.getByRole('button', { name: 'Expand' })).toBeVisible()
})

test('collapsing an article above the one a reply is written below asks as well', async () => {
  backendForPosting({
    articles: [testThreadArticle(31, null, 0), testThreadArticle(32, 31, 1)],
  })
  openAt('/groups/5/threads/31')

  await waitFor(() => {
    expect(screen.getAllByRole('button', { name: 'Reply' })).toHaveLength(2)
  })
  await userEvent.click(screen.getAllByRole('button', { name: 'Reply' })[1] as HTMLElement)
  const editor = within(await screen.findByRole('form', { name: 'Reply' }))
  await userEvent.type(editor.getByRole('textbox', { name: 'Text' }), 'My answer')

  await userEvent.click(screen.getAllByRole('button', { name: 'Collapse' })[0] as HTMLElement)
  const dialog = within(await screen.findByRole('alertdialog'))
  await userEvent.click(dialog.getByRole('button', { name: 'Discard' }))

  await waitFor(() => {
    expect(screen.queryByRole('form', { name: 'Reply' })).not.toBeInTheDocument()
  })
  expect(screen.getAllByRole('button', { name: 'Expand' })).toHaveLength(1)
})

// Errors

test('a post the server does not take shows its message and a hint for each kind of failure', async () => {
  const backend = backendForPosting()
  const answers = [
    refusal('POSTING_NOT_ALLOWED', 'Posting not permitted'),
    refusal('AUTH_REQUIRED', 'Authentication required'),
    refusal('POSTING_FAILED', 'Too much quoted text'),
    refusal('UNREACHABLE', 'Connection refused'),
  ]
  server.use(
    http.post('/api/groups/:groupId/articles', async ({ request }) => {
      backend.drafts.push((await request.json()) as ArticleDraft)
      return (
        answers.shift() ??
        HttpResponse.json(
          { articleId: 90, rootId: 31, messageId: MESSAGE_ID, storedInGroupId: 5 },
          { status: 201 },
        )
      )
    }),
  )
  openAt('/groups/5/threads/31')
  const editor = await openReply()

  await userEvent.click(editor.getByRole('button', { name: 'Send' }))
  expect(await editor.findByText('Posting not permitted')).toBeVisible()
  expect(editor.getByText(/Your provider does not allow posting with this account/)).toBeVisible()

  await userEvent.click(editor.getByRole('button', { name: 'Try again' }))
  expect(await editor.findByText('Authentication required')).toBeVisible()
  expect(editor.getByText(/This server requires a login for posting/)).toBeVisible()
  expect(editor.getByRole('link', { name: 'Open the server settings' })).toHaveAttribute(
    'href',
    '/settings/server',
  )

  await userEvent.click(editor.getByRole('button', { name: 'Try again' }))
  expect(await editor.findByText('Too much quoted text')).toBeVisible()

  await userEvent.click(editor.getByRole('button', { name: 'Try again' }))
  expect(
    await editor.findByText('The server could not be reached. Your text is kept; try again.'),
  ).toBeVisible()
  expect(editor.getByRole('textbox', { name: 'Text' })).toHaveValue(
    'Ada Lovelace wrote:\n> First line\n> Second line\n\n',
  )

  await userEvent.click(editor.getByRole('button', { name: 'Try again' }))
  expect(await screen.findByText('Your post was sent')).toBeVisible()

  // A clear refusal is followed by a new Message-ID. Nobody knows what became of the fourth
  // attempt, so the fifth one sends the same article again.
  expect(backend.drafts.map((draft) => [draft.messageId, draft.retry])).toEqual([
    [messageIdOf(1), false],
    [messageIdOf(2), false],
    [messageIdOf(3), false],
    [messageIdOf(4), false],
    [messageIdOf(4), true],
  ])
})

test('a post the backend does not accept says why and offers no second attempt', async () => {
  backendForPosting()
  server.use(
    http.post('/api/groups/:groupId/articles', () =>
      problem(409, 'Set your posting identity before you post.'),
    ),
  )
  openAt('/groups/5/threads/31')
  const editor = await openReply()

  await userEvent.click(editor.getByRole('button', { name: 'Send' }))

  expect(await editor.findByText('Set your posting identity before you post.')).toBeVisible()
  expect(editor.queryByRole('button', { name: 'Try again' })).not.toBeInTheDocument()
})

// The groups of a post (spec 024)

const GROUP_LIST = [
  testGroup(5, 'example.talk', { subscribed: true }),
  testGroup(6, 'example.other'),
  testGroup(7, 'example.moderated', { postingStatus: 'MODERATED' }),
  testGroup(8, 'example.readonly', { postingStatus: 'NOT_ALLOWED' }),
  testGroup(9, 'example.third'),
]

test('a new discussion starts with its group, and a reply with the groups of the article it answers', async () => {
  backendForPosting({ rawHeaders: 'Newsgroups: example.other, example.talk,not a group\r\n' })
  const { unmount } = openAt('/groups/5/new')
  const discussion = within(await screen.findByRole('form', { name: 'New discussion' }))

  expect(groupsOf(discussion)).toEqual(['example.talk'])
  // One group has nothing to choose for the replies, and cannot be removed.
  expect(discussion.queryByRole('combobox', { name: 'Follow-ups to' })).not.toBeInTheDocument()
  expect(discussion.getByRole('button', { name: 'Remove example.talk' })).toBeDisabled()
  unmount()

  openAt('/groups/5/threads/31')
  const reply = await openReply()

  expect(groupsOf(reply)).toEqual(['example.other', 'example.talk'])
  // The replies to a reply to a crosspost stay where the owner reads the discussion.
  expect(reply.getByRole('combobox', { name: 'Follow-ups to' })).toHaveValue('example.talk')
  expect(reply.getByText('Replies to your post go to this group only.')).toBeVisible()
})

test('a reply goes where the author of the article asked for it, and the editor says what that means', async () => {
  const backend = backendForPosting({
    rawHeaders: 'Newsgroups: example.talk,example.other\r\nFollowup-To: example.followup\r\n',
  })
  openAt('/groups/5/threads/31')

  const editor = await openReply()

  expect(groupsOf(editor)).toEqual(['example.followup'])
  expect(editor.queryByRole('combobox', { name: 'Follow-ups to' })).not.toBeInTheDocument()
  expect(
    editor.getByText(
      /Your post will not appear in this thread, because it is not sent to example\.talk\./,
    ),
  ).toBeVisible()
  expect(
    editor.getByText(
      /You do not read any of these groups, so you will not see your post in Wardroom\./,
    ),
  ).toBeVisible()

  await userEvent.type(editor.getByRole('textbox', { name: 'Text' }), 'My answer')
  await userEvent.click(editor.getByRole('button', { name: 'Send' }))

  // The post was not stored: the toast says where it went, and the editor is closed.
  expect(await screen.findByText('Sent to example.followup')).toBeVisible()
  expect(screen.queryByRole('button', { name: 'Open the thread' })).not.toBeInTheDocument()
  expect(screen.queryByRole('form', { name: 'Reply' })).not.toBeInTheDocument()
  expect(backend.drafts[0]).toMatchObject({ newsgroups: ['example.followup'], followupTo: null })
  // Nothing new is in this thread.
  expect(backend.threadRequests).toBe(1)
})

test('a post that is stored with another group leads there with a link in the toast', async () => {
  backendForPosting({
    rawHeaders: 'Newsgroups: example.talk\r\nFollowup-To: example.followup\r\n',
    alsoSubscribed: [testSubscription(6, 'example.followup')],
  })
  openAt('/groups/5/threads/31')
  const editor = await openReply()

  expect(editor.getByText(/Your post will not appear in this thread/)).toBeVisible()
  expect(editor.queryByText(/You do not read any of these groups/)).not.toBeInTheDocument()
  await userEvent.click(editor.getByRole('button', { name: 'Send' }))

  expect(await screen.findByText('Sent to example.followup')).toBeVisible()
  await userEvent.click(screen.getByRole('button', { name: 'Open the thread' }))
  await waitFor(() => {
    expect(window.location.pathname).toBe('/groups/6/threads/91')
  })
})

test('a group is added from the suggestions, with the keyboard or the pointer', async () => {
  const backend = backendForPosting({ groupList: GROUP_LIST })
  openAt('/groups/5/new')
  const editor = within(await screen.findByRole('form', { name: 'New discussion' }))
  const addField = editor.getByRole('combobox', { name: 'Newsgroup' })

  await userEvent.type(addField, 'example')

  // Not the group that is in the list, and not the one that takes no posts.
  const options = await editor.findAllByRole('option')
  expect(options.map((option) => option.textContent)).toEqual([
    'example.other',
    'example.moderatedModerated',
    'example.third',
  ])
  expect(backend.groupSearches.at(-1)).toBe('example')
  expect(addField).toHaveAttribute('aria-expanded', 'true')
  expect(options[0]).toHaveAttribute('aria-selected', 'true')

  await userEvent.keyboard('{ArrowDown}')
  expect(options[1]).toHaveAttribute('aria-selected', 'true')
  expect(addField).toHaveAttribute('aria-activedescendant', options[1]?.id)
  await userEvent.keyboard('{Enter}')

  expect(groupsOf(editor)).toEqual(['example.talk', 'example.moderated'])
  expect(addField).toHaveValue('')
  // Enter chose the group and did not send the post.
  expect(backend.drafts).toEqual([])
  expect(
    editor.getByText('Your post is sent to the moderator and appears after approval'),
  ).toBeVisible()

  await addGroup(editor, 'oth', 'example.other')
  expect(groupsOf(editor)).toEqual(['example.talk', 'example.moderated', 'example.other'])

  // A name that is not suggested cannot be added.
  await userEvent.type(addField, 'example.unknown')
  // The line is in the page all the time; it shows when the search has answered.
  await waitFor(() => {
    expect(editor.getByText('No group found that you can add')).toBeVisible()
  })
  await userEvent.keyboard('{Enter}')
  expect(groupsOf(editor)).toHaveLength(3)
  expect(backend.drafts).toEqual([])

  // In the empty field, Backspace takes the last group away, but never the only one.
  await userEvent.clear(addField)
  await userEvent.keyboard('{Backspace}{Backspace}{Backspace}{Backspace}')
  expect(groupsOf(editor)).toEqual(['example.talk'])
})

test('with one group left, no group for the replies is sent', async () => {
  const backend = backendForPosting({ groupList: GROUP_LIST })
  openAt('/groups/5/new')
  const editor = within(await screen.findByRole('form', { name: 'New discussion' }))
  await addGroup(editor, 'oth', 'example.other')
  // The group that stays is chosen for the replies.
  await userEvent.selectOptions(
    editor.getByRole('combobox', { name: 'Follow-ups to' }),
    'example.talk',
  )

  await userEvent.click(editor.getByRole('button', { name: 'Remove example.other' }))

  expect(editor.queryByRole('combobox', { name: 'Follow-ups to' })).not.toBeInTheDocument()
  await userEvent.type(editor.getByRole('textbox', { name: 'Subject' }), 'Hello')
  await userEvent.type(editor.getByRole('textbox', { name: 'Text' }), 'Text')
  await userEvent.click(editor.getByRole('button', { name: 'Send' }))
  await waitFor(() => {
    expect(backend.drafts).toHaveLength(1)
  })
  expect(backend.drafts[0]).toMatchObject({ newsgroups: ['example.talk'], followupTo: null })
})

test('groups that take posts are suggested also when many others match first', async () => {
  // Fifteen groups without posting come first in the list of the server, then twelve that take posts.
  const groupList = [
    ...Array.from({ length: 15 }, (_, index) =>
      testGroup(100 + index, `example.a.readonly${String(index).padStart(2, '0')}`, {
        postingStatus: 'NOT_ALLOWED',
      }),
    ),
    ...Array.from({ length: 12 }, (_, index) =>
      testGroup(200 + index, `example.b.open${String(index).padStart(2, '0')}`),
    ),
  ]
  backendForPosting({ groupList })
  openAt('/groups/5/new')
  const editor = within(await screen.findByRole('form', { name: 'New discussion' }))

  await userEvent.type(editor.getByRole('combobox', { name: 'Newsgroup' }), 'example.')

  const options = await editor.findAllByRole('option')
  // Ten at most are shown.
  expect(options.map((option) => option.textContent)).toEqual(
    Array.from({ length: 10 }, (_, index) => `example.b.open${String(index).padStart(2, '0')}`),
  )
})

test('"Follow-ups to" is offered from two groups on and goes back to "None" when its group is removed', async () => {
  const backend = backendForPosting({ groupList: GROUP_LIST })
  openAt('/groups/5/new')
  const editor = within(await screen.findByRole('form', { name: 'New discussion' }))

  await addGroup(editor, 'oth', 'example.other')

  // A new discussion starts without a group for the replies.
  const followups = editor.getByRole('combobox', { name: 'Follow-ups to' })
  expect(followups).toHaveValue('')
  expect(
    within(followups)
      .getAllByRole('option')
      .map((option) => option.textContent),
  ).toEqual(['None', 'example.talk', 'example.other'])
  await userEvent.selectOptions(followups, 'example.other')
  await addGroup(editor, 'thi', 'example.third')
  expect(editor.getByRole('combobox', { name: 'Follow-ups to' })).toHaveValue('example.other')

  await userEvent.click(editor.getByRole('button', { name: 'Remove example.other' }))

  expect(groupsOf(editor)).toEqual(['example.talk', 'example.third'])
  expect(editor.getByRole('combobox', { name: 'Follow-ups to' })).toHaveValue('')

  await userEvent.selectOptions(
    editor.getByRole('combobox', { name: 'Follow-ups to' }),
    'example.third',
  )
  await userEvent.type(editor.getByRole('textbox', { name: 'Subject' }), 'Hello')
  await userEvent.type(editor.getByRole('textbox', { name: 'Text' }), 'Text')
  await userEvent.click(editor.getByRole('button', { name: 'Send' }))

  await waitFor(() => {
    expect(backend.drafts).toHaveLength(1)
  })
  expect(backend.drafts[0]).toMatchObject({
    newsgroups: ['example.talk', 'example.third'],
    followupTo: 'example.third',
  })
})

test('the group the editor was opened in can be removed, and the last group cannot', async () => {
  backendForPosting({ groupList: GROUP_LIST })
  openAt('/groups/5/new')
  const editor = within(await screen.findByRole('form', { name: 'New discussion' }))
  await addGroup(editor, 'oth', 'example.other')

  await userEvent.click(editor.getByRole('button', { name: 'Remove example.talk' }))

  expect(groupsOf(editor)).toEqual(['example.other'])
  expect(editor.getByRole('button', { name: 'Remove example.other' })).toBeDisabled()
  expect(editor.queryByRole('combobox', { name: 'Follow-ups to' })).not.toBeInTheDocument()
  expect(
    editor.getByText(
      /Your post will not appear in this group, because it is not sent to example\.talk\./,
    ),
  ).toBeVisible()
  expect(editor.getByText(/You do not read any of these groups/)).toBeVisible()
})

test('four groups show a warning, and ten are the most a post can go to', async () => {
  const names = Array.from({ length: 12 }, (_, index) => `example.group${String(index + 1)}`)
  backendForPosting({ rawHeaders: `Newsgroups: ${names.slice(0, 3).join(',')}\r\n` })
  const { unmount } = openAt('/groups/5/threads/31')
  const three = await openReply()
  expect(
    three.queryByText(/Posts to many groups are often treated as spam/),
  ).not.toBeInTheDocument()
  unmount()

  backendForPosting({ rawHeaders: `Newsgroups: ${names.slice(0, 4).join(',')}\r\n` })
  const fourGroups = openAt('/groups/5/threads/31')
  const four = await openReply()
  expect(
    four.getByText(
      'Posts to many groups are often treated as spam. Remove the groups your post does not concern.',
    ),
  ).toBeVisible()
  // Sending is still possible.
  expect(four.getByRole('button', { name: 'Send' })).toBeEnabled()
  expect(four.getByRole('combobox', { name: 'Newsgroup' })).toBeEnabled()
  fourGroups.unmount()

  // An article that went to more groups than a post can go to.
  backendForPosting({ rawHeaders: `Newsgroups: ${names.join(',')}\r\n` })
  openAt('/groups/5/threads/31')
  const many = await openReply()
  expect(groupsOf(many)).toEqual(names.slice(0, 10))
  expect(many.getByRole('combobox', { name: 'Newsgroup' })).toBeDisabled()
  expect(many.getByText('A post can go to at most 10 groups.')).toBeVisible()

  await userEvent.click(many.getByRole('button', { name: 'Remove example.group1' }))
  expect(many.getByRole('combobox', { name: 'Newsgroup' })).toBeEnabled()
})

test('a group the backend refuses is named at the list of groups', async () => {
  backendForPosting()
  server.use(
    http.post('/api/groups/:groupId/articles', () =>
      HttpResponse.json(
        {
          status: 400,
          detail: 'Invalid',
          errors: [{ field: 'newsgroups', message: 'The server has no group example.gone.' }],
        },
        { status: 400, headers: { 'Content-Type': 'application/problem+json' } },
      ),
    ),
  )
  openAt('/groups/5/threads/31')
  const editor = await openReply()

  await userEvent.click(editor.getByRole('button', { name: 'Send' }))

  expect(await editor.findByText('The server has no group example.gone.')).toBeVisible()
  expect(editor.queryByRole('button', { name: 'Try again' })).not.toBeInTheDocument()
})

test('a post without an answer can be sent again without appearing twice, until it is changed', async () => {
  const backend = backendForPosting()
  server.use(
    http.post('/api/groups/:groupId/articles', async ({ request }) => {
      backend.drafts.push((await request.json()) as ArticleDraft)
      return HttpResponse.error()
    }),
  )
  openAt('/groups/5/threads/31')
  const editor = await openReply()
  const text = editor.getByRole('textbox', { name: 'Text' })
  await userEvent.type(text, 'My answer')
  await userEvent.click(editor.getByRole('button', { name: 'Send' }))

  expect(await editor.findByRole('alert')).toHaveTextContent(/not known whether your post was sent/)
  expect(editor.getByRole('button', { name: 'Cancel' })).toBeEnabled()
  await userEvent.click(editor.getByRole('button', { name: 'Try again' }))
  await waitFor(() => {
    expect(editor.getByRole('button', { name: 'Send' })).toBeEnabled()
  })

  // A changed text is another article. The owner is told about the earlier one first.
  await userEvent.type(text, '!')
  expect(editor.getByRole('alert')).toHaveTextContent(/The earlier version may have been sent/)
  expect(editor.queryByRole('button', { name: 'Try again' })).not.toBeInTheDocument()
  await userEvent.click(editor.getByRole('button', { name: 'Send' }))
  await waitFor(() => {
    expect(backend.drafts).toHaveLength(3)
  })
  expect(backend.drafts.map((draft) => [draft.messageId, draft.retry])).toEqual([
    [messageIdOf(1), false],
    [messageIdOf(1), true],
    [messageIdOf(2), false],
  ])
  expect(backend.drafts[2]?.body).toContain('My answer!')
})

test('a session that ends after an unknown outcome does not lead to a second article', async () => {
  const backend = backendForPosting()
  const answers = [
    HttpResponse.error(),
    problem(401, 'Log in to use this endpoint.'),
    HttpResponse.json(
      { articleId: 90, rootId: 31, messageId: MESSAGE_ID, storedInGroupId: 5 },
      { status: 201 },
    ),
  ]
  server.use(
    http.post('/api/groups/:groupId/articles', async ({ request }) => {
      backend.drafts.push((await request.json()) as ArticleDraft)
      return answers.shift() ?? HttpResponse.error()
    }),
  )
  openAt('/groups/5/threads/31')
  const editor = await openReply()
  await userEvent.click(editor.getByRole('button', { name: 'Send' }))
  const tryAgain = await editor.findByRole('button', { name: 'Try again' })
  await userEvent.click(tryAgain)
  await waitFor(() => {
    expect(backend.drafts).toHaveLength(2)
    expect(tryAgain).toBeEnabled()
  })
  await userEvent.click(editor.getByRole('button', { name: 'Try again' }))

  expect(await screen.findByText('Your post was sent')).toBeVisible()
  expect(backend.drafts.map((draft) => [draft.messageId, draft.retry])).toEqual([
    [messageIdOf(1), false],
    [messageIdOf(1), true],
    [messageIdOf(1), true],
  ])
})

test('without a Message-ID nothing is sent, and "Send" works again', async () => {
  const backend = backendForPosting()
  server.use(http.post('/api/groups/:groupId/message-ids', () => HttpResponse.error()))
  openAt('/groups/5/threads/31')
  const editor = await openReply()
  await userEvent.click(editor.getByRole('button', { name: 'Send' }))

  expect(await editor.findByText('Wardroom could not be reached. Try again.')).toBeVisible()
  expect(editor.getByRole('button', { name: 'Send' })).toBeEnabled()
  expect(backend.drafts).toEqual([])
})

test('an email address changed after an unknown outcome is explained', async () => {
  backendForPosting()
  const answers = [
    refusal('UNREACHABLE', 'Connection refused'),
    HttpResponse.json(
      {
        type: 'about:blank',
        title: 'Bad Request',
        status: 400,
        detail: 'Invalid.',
        errors: [{ field: 'messageId', message: 'This is not a Message-ID of this identity.' }],
      },
      { status: 400, headers: { 'Content-Type': 'application/problem+json' } },
    ),
  ]
  server.use(
    http.post('/api/groups/:groupId/articles', () => answers.shift() ?? HttpResponse.error()),
  )
  openAt('/groups/5/threads/31')
  const editor = await openReply()
  await userEvent.click(editor.getByRole('button', { name: 'Send' }))
  await userEvent.click(await editor.findByRole('button', { name: 'Try again' }))

  expect(await editor.findByText(/Your email address was changed/)).toBeVisible()
})

test('ignoring the author a reply is written to asks before the draft is discarded', async () => {
  backendForPosting({
    articles: [testThreadArticle(31, null, 0), testThreadArticle(32, 31, 1)],
  })
  const rules: unknown[] = []
  server.use(
    http.post('/api/ignore-rules', async ({ request }) => {
      rules.push(await request.json())
      return HttpResponse.json(
        { id: 1, kind: 'AUTHOR', label: 'Ada', createdAt: '2026-01-01T00:00:00Z' },
        { status: 201 },
      )
    }),
  )
  openAt('/groups/5/threads/31')
  const [reply] = await screen.findAllByRole('button', { name: 'Reply' })
  if (reply === undefined) {
    throw new Error('No article can be answered')
  }
  await userEvent.click(reply)
  const editor = within(await screen.findByRole('form', { name: 'Reply' }))
  await editor.findByRole('textbox', { name: 'Text' })
  await userEvent.type(editor.getByRole('textbox', { name: 'Text' }), 'My answer')

  async function ignoreTheAuthor() {
    const [, second] = screen.getAllByRole('button', { name: 'More actions' })
    if (second === undefined) {
      throw new Error('The page has fewer than two articles')
    }
    await userEvent.click(second)
    await userEvent.click(await screen.findByRole('menuitem', { name: 'Ignore author' }))
    return within(await screen.findByRole('alertdialog'))
  }
  await userEvent.click((await ignoreTheAuthor()).getByRole('button', { name: 'Keep writing' }))
  expect(rules).toEqual([])
  expect(editor.getByRole<HTMLTextAreaElement>('textbox', { name: 'Text' }).value).toContain(
    'My answer',
  )

  await userEvent.click((await ignoreTheAuthor()).getByRole('button', { name: 'Discard' }))
  await waitFor(() => {
    expect(screen.queryByRole('form', { name: 'Reply' })).not.toBeInTheDocument()
  })
  expect(rules).toHaveLength(1)
})

test('a draft is there again when the session ended while it was written', async () => {
  backendForPosting()
  openAt('/groups/5/threads/31')
  const editor = await openReply()
  await userEvent.type(editor.getByRole('textbox', { name: 'Text' }), 'My answer')

  backendLoggedOut()
  server.use(http.post('/api/groups/:groupId/articles', () => problem(401, 'Log in.')))
  await userEvent.click(editor.getByRole('button', { name: 'Send' }))
  expect(await screen.findByRole('heading', { name: 'Log in' })).toBeVisible()
  expect(screen.queryByRole('textbox', { name: 'Text' })).not.toBeInTheDocument()

  server.use(
    http.post('/api/auth/login', () => {
      server.use(http.get('/api/auth/me', () => HttpResponse.json({ username: 'owner' })))
      return new HttpResponse(null, { status: 204 })
    }),
  )
  await userEvent.type(screen.getByLabelText('Username'), 'owner')
  await userEvent.type(screen.getByLabelText('Password'), 'correct horse battery')
  await userEvent.click(screen.getByRole('button', { name: 'Log in' }))

  expect(
    (await screen.findByRole<HTMLTextAreaElement>('textbox', { name: 'Text' })).value,
  ).toContain('My answer')
  expect(screen.queryByRole('heading', { name: 'Log in' })).not.toBeInTheDocument()
})

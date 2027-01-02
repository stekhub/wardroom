import { TriangleAlert } from 'lucide-react'
import { useEffect, useId, useRef, useState, type SyntheticEvent } from 'react'
import { Link, useBlocker, useNavigate } from 'react-router'
import { toast } from 'sonner'
import { FormField } from '@/components/FormField'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import {
  AlertDialog,
  AlertDialogAction,
  AlertDialogCancel,
  AlertDialogContent,
  AlertDialogDescription,
  AlertDialogFooter,
  AlertDialogHeader,
  AlertDialogTitle,
} from '@/components/ui/alert-dialog'
import { Button } from '@/components/ui/button'
import { Checkbox } from '@/components/ui/checkbox'
import { Label } from '@/components/ui/label'
import { Skeleton } from '@/components/ui/skeleton'
import { Textarea } from '@/components/ui/textarea'
import { useSubscriptions } from '@/groups/subscriptionState'
import { guardDraft } from '@/posting/draftGuard'
import { GroupsField } from '@/posting/GroupsField'
import { IdentityForm } from '@/posting/IdentityForm'
import {
  type ArticleDraft,
  identityIsSet,
  postArticle,
  type PostingFailure,
  type ServerFailure,
  usePostingIdentity,
} from '@/posting/postingState'
import { mostlyQuoted } from '@/posting/quoting'
import { useServers } from '@/server/serverState'

/** What the owner can do about a post the server did not take (spec 009, "Sending and errors"). */
const HINTS: Record<ServerFailure, string | null> = {
  POSTING_NOT_ALLOWED:
    "Your provider does not allow posting with this account. Some providers require posting to be activated in the account settings, or do not include it in trial or block accounts. Check your provider's account page or support. Some providers take posts only on a separate server; you can set one in the server settings.",
  AUTH_REQUIRED:
    'This server requires a login for posting. Add username and password in the server settings.',
  // The message of the server says what it did not accept.
  POSTING_FAILED: null,
  UNREACHABLE: 'The server could not be reached. Your text is kept; try again.',
}

const FAILURE_TITLES: Record<ServerFailure, string> = {
  POSTING_NOT_ALLOWED: 'Posting is not allowed',
  AUTH_REQUIRED: 'The server requires a login',
  POSTING_FAILED: 'The server did not accept the post',
  UNREACHABLE: 'The server could not be reached',
}

const OUTCOME_UNKNOWN = 'It is not known whether your post was sent'

const SAME_ARTICLE = '"Try again" sends the same article, which cannot appear twice.'

const EARLIER_VERSION =
  'The earlier version may have been sent. "Send" sends this one as a new post, so both can appear. Look for the earlier one in the group first.'

/** A post that is stored with the group it was written in. */
export interface PostedHere {
  articleId: number
  rootId: number
  messageId: string
}

/** How long the toast about a post that went elsewhere stays, so that its link can be reached. */
const SENT_ELSEWHERE_MILLIS = 10000

interface ArticleEditorProps {
  groupId: number
  /** The name of the group the editor was opened in; it comes from the server. */
  groupName: string
  /** The article that is answered; `null` for a new discussion. */
  parentId: number | null
  /** The subject and the text the editor starts with. */
  initialSubject: string
  initialBody: string
  /** The groups the editor starts with (spec 024); they come from an article or the server. */
  initialGroups: string[]
  /** The one of them replies go to at first, or `null`. */
  initialFollowupTo: string | null
  /** Whether the group the editor was opened in is moderated. */
  moderated: boolean
  /** Called when the post is stored with this group, so it is shown here. */
  onPosted: (posted: PostedHere) => void
  /** Called when the owner gives the draft up. */
  onClose: () => void
}

/**
 * The editor for a new discussion or a reply (spec 009): the groups of the post (spec 024), a
 * subject, a plain text area, and what is needed around them. Without a posting identity it asks for one first. The draft is plain text
 * and is never saved; leaving the editor with a changed draft asks before it is discarded.
 */
export function ArticleEditor(props: ArticleEditorProps) {
  const serverId = useServers().data?.[0]?.id
  const identity = usePostingIdentity(serverId)

  if (identity.data === undefined || serverId === undefined) {
    return identity.isError ? (
      <p role="alert" className="text-sm text-destructive">
        The editor could not be opened. Try again.
      </p>
    ) : (
      <div role="status" aria-label="Loading the editor" className="grid gap-2">
        <Skeleton className="h-8 w-full" />
        <Skeleton className="h-24 w-full" />
      </div>
    )
  }
  if (!identityIsSet(identity.data)) {
    return (
      <section aria-label="Posting identity" className="grid gap-4 rounded-lg border p-4">
        <div>
          <h2 className="text-base font-medium">Who are you posting as?</h2>
          <p className="mt-1 text-sm text-muted-foreground">
            Your posts are sent with a name and an email address. You set them once and can change
            them in the settings under Posting identity.
          </p>
        </div>
        <IdentityForm serverId={serverId} identity={identity.data} saveLabel="Save and continue" />
        <div>
          <Button type="button" variant="ghost" size="sm" onClick={props.onClose}>
            Cancel
          </Button>
        </div>
      </section>
    )
  }
  return <Editor {...props} serverId={serverId} signature={identity.data.signature ?? null} />
}

function Editor({
  groupId,
  groupName,
  parentId,
  initialSubject,
  initialBody,
  initialGroups,
  initialFollowupTo,
  moderated,
  onPosted,
  onClose,
  serverId,
  signature,
}: ArticleEditorProps & { serverId: number; signature: string | null }) {
  const textId = useId()
  const signatureId = useId()
  const navigate = useNavigate()
  const subscriptions = useSubscriptions()
  const [groups, setGroups] = useState(initialGroups)
  const [followupTo, setFollowupTo] = useState(initialFollowupTo)
  // The groups known to be moderated: the one the editor was opened in, and those that were added.
  const [moderatedGroups, setModeratedGroups] = useState<readonly string[]>(
    moderated ? [groupName] : [],
  )
  const [subject, setSubject] = useState(initialSubject)
  const [text, setText] = useState(initialBody)
  const [includeSignature, setIncludeSignature] = useState(true)
  const [sending, setSending] = useState(false)
  const [failure, setFailure] = useState<PostingFailure | null>(null)
  /** The draft of the attempt that failed; trying again is offered while it is unchanged. */
  const [failedDraft, setFailedDraft] = useState<ArticleDraft | null>(null)
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({})
  const [confirmingDiscard, setConfirmingDiscard] = useState(false)
  const textArea = useRef<HTMLTextAreaElement | null>(null)

  const changed =
    subject !== initialSubject ||
    text !== initialBody ||
    groups.join(',') !== initialGroups.join(',') ||
    followupTo !== initialFollowupTo
  // Read when a navigation begins, which can be right after the post was sent.
  const guarded = useRef(changed)
  useEffect(() => {
    guarded.current = changed
  }, [changed])
  const blocker = useBlocker(() => guarded.current)
  /** A step that takes the editor away without a change of page, waiting for the answer. */
  const [stepAfterDiscard, setStepAfterDiscard] = useState<(() => void) | null>(null)
  useEffect(() => {
    if (!changed) {
      return
    }
    return guardDraft((step) => {
      setStepAfterDiscard(() => step)
    })
  }, [changed])

  useEffect(() => {
    if (!changed) {
      return
    }
    // Closing or reloading the tab; the browser asks with its own words.
    const ask = (event: BeforeUnloadEvent) => {
      event.preventDefault()
    }
    window.addEventListener('beforeunload', ask)
    return () => {
      window.removeEventListener('beforeunload', ask)
    }
  }, [changed])

  useEffect(() => {
    // The owner writes below the quoted text.
    const area = textArea.current
    if (area !== null) {
      area.focus()
      area.setSelectionRange(area.value.length, area.value.length)
    }
  }, [])

  const draft: ArticleDraft = {
    parentId,
    newsgroups: groups,
    followupTo,
    subject,
    body: text,
    includeSignature,
  }
  const draftUnchanged =
    failedDraft !== null && JSON.stringify(draft) === JSON.stringify(failedDraft)

  async function send() {
    // Only exactly the same article keeps its Message-ID: with a changed one, the server could
    // refuse the text that is shown here because it has the earlier one.
    const earlierMessageId = draftUnchanged ? (failure?.unknownMessageId ?? null) : null
    setSending(true)
    const result = await postArticle(groupId, draft, earlierMessageId)
    setSending(false)
    if ('posted' in result) {
      guarded.current = false
      const { articleId, rootId, messageId, storedInGroupId } = result.posted
      if (storedInGroupId === groupId && articleId != null && rootId != null) {
        onPosted({ articleId, rootId, messageId })
        return
      }
      // The post is not shown here (spec 024, "After sending").
      const sentTo = `Sent to ${(draft.newsgroups ?? []).join(', ')}`
      if (storedInGroupId != null && articleId != null) {
        const thread = `/groups/${String(storedInGroupId)}/threads/${String(articleId)}`
        toast.success(sentTo, {
          duration: SENT_ELSEWHERE_MILLIS,
          action: {
            label: 'Open the thread',
            onClick: () => {
              void navigate(thread)
            },
          },
        })
      } else {
        toast.success(sentTo)
      }
      onClose()
      return
    }
    setFailure(result.failure)
    setFailedDraft(draft)
    setFieldErrors(
      Object.fromEntries(result.failure.fields.map(({ field, message }) => [field, message])),
    )
  }

  function submit(event: SyntheticEvent) {
    event.preventDefault()
    const found: Record<string, string> = {}
    if (subject.trim() === '') {
      found.subject = 'Enter a subject.'
    }
    if (text.trim() === '') {
      found.body = 'Enter a text.'
    }
    setFieldErrors(found)
    if (Object.keys(found).length > 0) {
      return
    }
    void send()
  }

  function cancel() {
    if (changed) {
      setConfirmingDiscard(true)
    } else {
      onClose()
    }
  }

  const leaving = blocker.state === 'blocked'
  const serverFailure = failure?.serverFailure ?? null
  const outcomeUnknown = (failure?.unknownMessageId ?? null) !== null
  const toCurrentGroup = groups.includes(groupName)
  const subscribedNames = subscriptions.data?.map((subscription) => subscription.name)
  // Unknown while the subscriptions load; then nothing is said.
  const noneSubscribed =
    subscribedNames !== undefined && !groups.some((name) => subscribedNames.includes(name))
  const toModerator = groups.some((name) => moderatedGroups.includes(name))

  return (
    <form
      noValidate
      aria-label={parentId === null ? 'New discussion' : 'Reply'}
      onSubmit={submit}
      className="grid gap-4"
    >
      <GroupsField
        serverId={serverId}
        groups={groups}
        followupTo={followupTo}
        error={fieldErrors.newsgroups ?? fieldErrors.followupTo}
        onAdd={(name, addedIsModerated) => {
          setGroups((list) => (list.includes(name) ? list : [...list, name]))
          if (addedIsModerated) {
            setModeratedGroups((names) => (names.includes(name) ? names : [...names, name]))
          }
        }}
        onRemove={(name) => {
          if (groups.length <= 1) {
            return
          }
          setGroups(groups.filter((group) => group !== name))
          // Replies cannot go to a group the post does not go to. With one group left, the choice
          // is no longer shown, so nothing is chosen.
          if (followupTo === name || groups.length <= 2) {
            setFollowupTo(null)
          }
        }}
        onFollowupTo={setFollowupTo}
      />
      {!toCurrentGroup && (
        <p role="status" className="text-sm break-words text-warning">
          {/* The group name comes from the server and is shown as text only. */}
          {`Your post will not appear in this ${parentId === null ? 'group' : 'thread'}, because it is not sent to ${groupName}.`}
          {noneSubscribed &&
            ' You do not read any of these groups, so you will not see your post in Wardroom.'}
        </p>
      )}
      <FormField
        label="Subject"
        value={subject}
        error={fieldErrors.subject}
        onChange={(event) => {
          setSubject(event.target.value)
        }}
      />
      <div className="grid gap-2">
        <Label htmlFor={textId}>Text</Label>
        <Textarea
          ref={textArea}
          id={textId}
          rows={10}
          className="font-mono"
          value={text}
          aria-invalid={fieldErrors.body !== undefined}
          onChange={(event) => {
            setText(event.target.value)
          }}
        />
        {fieldErrors.body !== undefined && (
          <p className="text-sm text-destructive">{fieldErrors.body}</p>
        )}
        {mostlyQuoted(text) && (
          <p role="status" className="text-sm text-warning">
            Most of this text is quoted. Some servers reject such posts; you can shorten the quote.
          </p>
        )}
      </div>
      {signature !== null && (
        <div className="flex items-center gap-2">
          <Checkbox
            id={signatureId}
            checked={includeSignature}
            onCheckedChange={(checked) => {
              setIncludeSignature(checked === true)
            }}
          />
          <Label htmlFor={signatureId}>Add my signature</Label>
        </div>
      )}
      {toModerator && (
        <p className="text-sm text-muted-foreground">
          Your post is sent to the moderator and appears after approval
        </p>
      )}
      {failure !== null &&
        serverFailure === null &&
        !outcomeUnknown &&
        failure.fields.length === 0 && (
          <p role="alert" className="text-sm text-destructive">
            {failure.message}
          </p>
        )}
      {failure !== null && (serverFailure !== null || outcomeUnknown) && (
        <Alert variant="destructive">
          <TriangleAlert />
          <AlertTitle>
            {serverFailure === null ? OUTCOME_UNKNOWN : FAILURE_TITLES[serverFailure]}
          </AlertTitle>
          <AlertDescription>
            {/* The message comes from the server and is shown as text only. */}
            {serverFailure !== null && serverFailure !== 'UNREACHABLE' && (
              <p className="break-words">{failure.message}</p>
            )}
            {serverFailure !== null && HINTS[serverFailure] !== null && (
              <p>{HINTS[serverFailure]}</p>
            )}
            {outcomeUnknown && <p>{draftUnchanged ? SAME_ARTICLE : EARLIER_VERSION}</p>}
            {(serverFailure === 'AUTH_REQUIRED' || serverFailure === 'POSTING_NOT_ALLOWED') && (
              <p>
                <Link to="/settings/server" className="font-medium underline underline-offset-4">
                  Open the server settings
                </Link>
              </p>
            )}
            {draftUnchanged && (
              <div className="mt-2">
                <Button
                  type="button"
                  variant="outline"
                  size="sm"
                  disabled={sending}
                  onClick={() => void send()}
                >
                  Try again
                </Button>
              </div>
            )}
          </AlertDescription>
        </Alert>
      )}
      <div className="flex flex-wrap gap-2">
        <Button type="submit" disabled={sending}>
          {sending ? 'Sending…' : 'Send'}
        </Button>
        <Button type="button" variant="ghost" disabled={sending} onClick={cancel}>
          Cancel
        </Button>
      </div>
      <AlertDialog
        open={confirmingDiscard || leaving || stepAfterDiscard !== null}
        onOpenChange={(open) => {
          if (!open) {
            setConfirmingDiscard(false)
            setStepAfterDiscard(null)
            if (blocker.state === 'blocked') {
              blocker.reset()
            }
          }
        }}
      >
        <AlertDialogContent>
          <AlertDialogHeader>
            <AlertDialogTitle>Discard draft?</AlertDialogTitle>
            <AlertDialogDescription>
              Drafts are not saved. What you wrote is lost when you leave the editor.
            </AlertDialogDescription>
          </AlertDialogHeader>
          <AlertDialogFooter>
            <AlertDialogCancel>Keep writing</AlertDialogCancel>
            <AlertDialogAction
              variant="destructive"
              onClick={() => {
                guarded.current = false
                if (blocker.state === 'blocked') {
                  blocker.proceed()
                } else if (stepAfterDiscard !== null) {
                  // The step takes the editor away itself.
                  stepAfterDiscard()
                } else {
                  onClose()
                }
              }}
            >
              Discard
            </AlertDialogAction>
          </AlertDialogFooter>
        </AlertDialogContent>
      </AlertDialog>
    </form>
  )
}

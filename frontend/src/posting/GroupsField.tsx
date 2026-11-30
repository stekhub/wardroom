import { useQuery } from '@tanstack/react-query'
import { X } from 'lucide-react'
import { type KeyboardEvent, useEffect, useId, useState } from 'react'
import { api } from '@/api/client'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Label } from '@/components/ui/label'
import { NativeSelect, NativeSelectOption } from '@/components/ui/native-select'
import { Tooltip, TooltipContent, TooltipTrigger } from '@/components/ui/tooltip'
import type { Group } from '@/groups/groupListState'
import { cn } from '@/lib/utils'
import { MANY_GROUPS, MAX_GROUPS, MAX_SUGGESTIONS, SUGGESTIONS_ASKED_FOR } from '@/posting/quoting'

/** How long the owner has stopped typing before the group list is searched. */
const SEARCH_DELAY_MILLIS = 250

/** The value of "Follow-ups to" that stands for no group. */
const NO_FOLLOWUP = ''

interface GroupsFieldProps {
  serverId: number
  /** The groups the post goes to, in their order. Names come from an article or the server. */
  groups: string[]
  /** The one of them replies are to go to, or `null`. */
  followupTo: string | null
  /** What the backend says about the groups, or `undefined`. */
  error: string | undefined
  /** `moderated` says whether a group that was added is moderated. */
  onAdd: (name: string, moderated: boolean) => void
  onRemove: (name: string) => void
  onFollowupTo: (name: string | null) => void
}

/**
 * The groups of a post (spec 024): one field "Newsgroup" that holds the chosen groups, each with a
 * remove button, and takes what the owner types. Typing searches the group list of the server and
 * suggests groups to choose; a name that is not suggested cannot be added. With several groups,
 * "Follow-ups to" is shown below.
 */
export function GroupsField({
  serverId,
  groups,
  followupTo,
  error,
  onAdd,
  onRemove,
  onFollowupTo,
}: GroupsFieldProps) {
  const addId = useId()
  const listId = useId()
  const followupId = useId()
  const [typed, setTyped] = useState('')
  const [searched, setSearched] = useState('')
  const [activeIndex, setActiveIndex] = useState(0)
  const [open, setOpen] = useState(false)
  const full = groups.length >= MAX_GROUPS

  useEffect(() => {
    const timer = window.setTimeout(() => {
      setSearched(typed.trim())
    }, SEARCH_DELAY_MILLIS)
    return () => {
      window.clearTimeout(timer)
    }
  }, [typed])

  const found = useQuery({
    queryKey: ['group-suggestions', serverId, searched],
    queryFn: async (): Promise<Group[]> => {
      // The search of the discover page: without binary and ignored groups (spec 022).
      const { data, response } = await api.GET('/api/servers/{serverId}/groups', {
        params: { path: { serverId }, query: { q: searched, size: SUGGESTIONS_ASKED_FOR } },
      })
      if (data === undefined) {
        throw new Error(`Unexpected answer ${String(response.status)} to the group search`)
      }
      return data.items
    },
    enabled: searched !== '',
    retry: false,
  })
  const suggestions =
    typed.trim() === '' || searched === ''
      ? []
      : (found.data ?? [])
          .filter((group) => group.postingStatus !== 'NOT_ALLOWED' && !groups.includes(group.name))
          .slice(0, MAX_SUGGESTIONS)
  const shown = open && typed.trim() !== '' && typed.trim() === searched && found.data !== undefined
  const active = suggestions[Math.min(activeIndex, suggestions.length - 1)]

  function add(group: Group) {
    onAdd(group.name, group.postingStatus === 'MODERATED')
    setTyped('')
    setSearched('')
    setActiveIndex(0)
  }

  function addKey(event: KeyboardEvent<HTMLInputElement>) {
    switch (event.key) {
      case 'ArrowDown':
        setOpen(true)
        setActiveIndex((index) => Math.min(index + 1, Math.max(0, suggestions.length - 1)))
        break
      case 'ArrowUp':
        setActiveIndex((index) => Math.max(index - 1, 0))
        break
      case 'Enter':
        // Enter in this field never sends the post.
        if (shown && active !== undefined) {
          add(active)
        }
        break
      case 'Escape':
        if (!shown) {
          return
        }
        setOpen(false)
        break
      case 'Backspace': {
        // In an empty field it takes away the group before the cursor, as in a field of addresses.
        const last = groups.at(-1)
        if (typed !== '' || last === undefined || groups.length === 1) {
          return
        }
        onRemove(last)
        break
      }
      default:
        return
    }
    event.preventDefault()
  }

  return (
    <div className="grid gap-2">
      <Label htmlFor={addId}>Newsgroup</Label>
      <div className="relative">
        {/* Drawn as one field: the chosen groups, and after them the place to type. */}
        <div
          className={cn(
            'flex min-h-8 w-full flex-wrap items-center gap-1 rounded-lg border border-field-border bg-transparent px-1 py-0.5 transition-colors focus-within:border-ring focus-within:ring-3 focus-within:ring-ring/50 dark:bg-input/30',
            error !== undefined && 'border-destructive',
          )}
        >
          <ul aria-label="Chosen newsgroups" className="contents">
            {groups.map((name) => (
              <li
                key={name}
                className="flex max-w-full items-center gap-0.5 rounded-md border bg-muted/50 pl-2 text-sm"
              >
                {/* Group names come from an article or the server and are shown as text only. */}
                <span className="break-all">{name}</span>
                <Tooltip>
                  <TooltipTrigger asChild>
                    <Button
                      type="button"
                      variant="ghost"
                      size="icon-xs"
                      aria-label={`Remove ${name}`}
                      // A post goes to one group at least.
                      disabled={groups.length === 1}
                      onClick={() => {
                        onRemove(name)
                      }}
                    >
                      <X />
                    </Button>
                  </TooltipTrigger>
                  <TooltipContent>Remove {name}</TooltipContent>
                </Tooltip>
              </li>
            ))}
          </ul>
          <input
            id={addId}
            role="combobox"
            aria-expanded={shown}
            aria-controls={listId}
            aria-autocomplete="list"
            aria-activedescendant={
              shown && active !== undefined ? `${listId}-${String(active.id)}` : undefined
            }
            aria-invalid={error !== undefined}
            autoComplete="off"
            placeholder={full ? undefined : 'Type to add a newsgroup'}
            disabled={full}
            value={typed}
            onChange={(event) => {
              setTyped(event.target.value)
              setActiveIndex(0)
              setOpen(true)
            }}
            onKeyDown={addKey}
            onBlur={() => {
              setOpen(false)
            }}
            onFocus={() => {
              setOpen(true)
            }}
            className="h-6 min-w-40 flex-1 bg-transparent px-1.5 text-base outline-none placeholder:text-muted-foreground disabled:cursor-not-allowed md:text-sm"
          />
        </div>
        <ul
          id={listId}
          role="listbox"
          aria-label="Groups found"
          hidden={!shown}
          className="absolute top-full right-0 left-0 z-20 mt-1 max-h-64 overflow-auto rounded-md border bg-popover p-1 text-sm text-popover-foreground shadow-md"
        >
          {suggestions.map((group) => (
            <li
              key={group.id}
              id={`${listId}-${String(group.id)}`}
              role="option"
              aria-selected={group === active}
              // The field keeps the focus while a suggestion is chosen with the pointer.
              onPointerDown={(event) => {
                event.preventDefault()
              }}
              onClick={() => {
                add(group)
              }}
              className={cn(
                'flex cursor-pointer items-center justify-between gap-2 rounded-sm px-2 py-1.5',
                group === active && 'bg-accent text-accent-foreground',
              )}
            >
              <span className="break-all">{group.name}</span>
              {group.postingStatus === 'MODERATED' && <Badge variant="outline">Moderated</Badge>}
            </li>
          ))}
          {suggestions.length === 0 && (
            <li role="presentation" className="px-2 py-1.5 text-muted-foreground">
              No group found that you can add
            </li>
          )}
        </ul>
      </div>
      {error !== undefined && (
        <p role="alert" className="text-sm text-destructive">
          {error}
        </p>
      )}
      {full && (
        <p className="text-sm text-muted-foreground">
          A post can go to at most {String(MAX_GROUPS)} groups.
        </p>
      )}
      {groups.length >= MANY_GROUPS && (
        <p role="status" className="text-sm text-warning">
          Posts to many groups are often treated as spam. Remove the groups your post does not
          concern.
        </p>
      )}
      {groups.length > 1 && (
        <div className="grid max-w-md gap-2">
          <Label htmlFor={followupId}>Follow-ups to</Label>
          <NativeSelect
            id={followupId}
            value={followupTo ?? NO_FOLLOWUP}
            onChange={(event) => {
              onFollowupTo(event.target.value === NO_FOLLOWUP ? null : event.target.value)
            }}
          >
            <NativeSelectOption value={NO_FOLLOWUP}>None</NativeSelectOption>
            {groups.map((name) => (
              <NativeSelectOption key={name} value={name}>
                {name}
              </NativeSelectOption>
            ))}
          </NativeSelect>
          <p className="text-sm text-muted-foreground">
            Replies to your post go to this group only.
          </p>
        </div>
      )}
    </div>
  )
}

import { Search, X } from 'lucide-react'
import { type KeyboardEvent, type SyntheticEvent, useRef, useState } from 'react'
import { useNavigate, useSearchParams } from 'react-router'
import { Tooltip, TooltipContent, TooltipTrigger } from '@/components/ui/tooltip'
import { useSubscriptions } from '@/groups/subscriptionState'
import { MAX_QUERY_LENGTH, searchAddress, type SearchPlace } from '@/search/searchState'

/**
 * The search field of the top bar (spec 016). In a group it searches that group, shown as a label
 * with the group name; removing the label searches all groups. Enter opens the results page; the
 * query and the group are part of its address, so going back and bookmarks work.
 */
export function SearchField({ place }: { place: SearchPlace }) {
  const [searchParams] = useSearchParams()
  const subscriptions = useSubscriptions()
  // On the results page the field shows what was searched for.
  const shownQuery = place.results ? (searchParams.get('q') ?? '') : ''
  const group = subscriptions.data?.find((candidate) => candidate.groupId === place.groupId)
  // Another query or another group starts the field anew, with the label of the group.
  return (
    <Field
      key={`${shownQuery}|${String(place.groupId)}`}
      initialText={shownQuery}
      groupId={group?.groupId ?? null}
      groupName={group?.name ?? null}
    />
  )
}

function Field({
  initialText,
  groupId,
  groupName,
}: {
  initialText: string
  groupId: number | null
  groupName: string | null
}) {
  const navigate = useNavigate()
  const [text, setText] = useState(initialText)
  const [allGroups, setAllGroups] = useState(false)
  const input = useRef<HTMLInputElement | null>(null)
  const inGroup = groupId !== null && groupName !== null && !allGroups

  function search(event: SyntheticEvent) {
    event.preventDefault()
    const query = text.trim()
    // An empty field searches for nothing.
    if (query !== '') {
      void navigate(searchAddress(query, inGroup ? groupId : null))
    }
  }

  function searchAllGroups() {
    setAllGroups(true)
    input.current?.focus()
  }

  function removeLabelWithBackspace(event: KeyboardEvent<HTMLInputElement>) {
    if (event.key === 'Backspace' && text === '' && inGroup) {
      event.preventDefault()
      setAllGroups(true)
    }
  }

  return (
    <form
      role="search"
      onSubmit={search}
      className="flex h-8 w-full items-center gap-1.5 rounded-lg border border-field-border bg-transparent pr-1 pl-2.5 transition-colors focus-within:border-ring focus-within:ring-3 focus-within:ring-ring/50 dark:bg-input/30"
    >
      <Search aria-hidden="true" className="size-4 shrink-0 text-muted-foreground" />
      {inGroup && (
        <span className="flex h-6 max-w-[40%] shrink-0 items-center rounded-md bg-muted pl-2 text-sm">
          <span className="truncate" title={groupName}>
            {groupName}
          </span>
          <Tooltip>
            <TooltipTrigger asChild>
              <button
                type="button"
                aria-label="Search all groups instead"
                onClick={searchAllGroups}
                className="flex size-6 shrink-0 items-center justify-center rounded-md text-muted-foreground outline-none hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring"
              >
                <X aria-hidden="true" className="size-3.5" />
              </button>
            </TooltipTrigger>
            <TooltipContent>Search all groups instead</TooltipContent>
          </Tooltip>
        </span>
      )}
      <input
        ref={input}
        type="search"
        aria-label={inGroup ? `Search in ${groupName}` : 'Search all groups'}
        placeholder={inGroup ? 'Search in this group' : 'Search all groups'}
        enterKeyHint="search"
        maxLength={MAX_QUERY_LENGTH}
        value={text}
        onChange={(event) => {
          setText(event.target.value)
        }}
        onKeyDown={removeLabelWithBackspace}
        className="h-full min-w-0 flex-1 bg-transparent text-base outline-none placeholder:text-muted-foreground md:text-sm"
      />
    </form>
  )
}

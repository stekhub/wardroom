import { useId } from 'react'
import { useNavigate } from 'react-router'
import { NativeSelect, NativeSelectOption } from '@/components/ui/native-select'
import { DEFAULT_SORT, type Sort } from '@/threads/threadState'

/** The orders of the menu: those of the tabs of the card view, and the two the column headers reach. */
const SORT_MENU: { sort: Sort; label: string }[] = [
  { sort: 'newest', label: 'Newest' },
  { sort: 'activity', label: 'Latest activity' },
  { sort: 'discussed', label: 'Most discussed' },
  { sort: 'oldest', label: 'Oldest' },
  { sort: 'least-discussed', label: 'Least discussed' },
]

/**
 * "Sort by" of the classic view (spec 019): the sort order of the thread list of a group as a
 * menu, in the header of the group next to its name. Choosing an order shows the group in it.
 */
export function SortMenu({ groupId, sort }: { groupId: number; sort: Sort }) {
  const navigate = useNavigate()
  const fieldId = useId()
  return (
    <div className="flex shrink-0 items-center gap-1.5 text-sm">
      {/* The header has no room for the words; the menu shows the order that is chosen. */}
      <label htmlFor={fieldId} className="sr-only">
        Sort by
      </label>
      <NativeSelect
        id={fieldId}
        size="sm"
        value={sort}
        onChange={(event) => {
          const chosen = event.target.value
          void navigate(
            `/groups/${String(groupId)}${chosen === DEFAULT_SORT ? '' : `?sort=${chosen}`}`,
          )
        }}
      >
        {SORT_MENU.map((entry) => (
          <NativeSelectOption key={entry.sort} value={entry.sort}>
            {entry.label}
          </NativeSelectOption>
        ))}
      </NativeSelect>
    </div>
  )
}

import { useLayoutEffect, useMemo, useRef, useState } from 'react'
import { shortenedGroupNames } from '@/groups/groupNameShortening'

/**
 * The name of a group in the sidebar (UI concept, "Sidebar"). A name that does not fit is shown
 * with its leading parts cut to their first letter, as few of them as needed; when even that does
 * not fit, the end is cut with an ellipsis. The full name is the tooltip and what a screen reader
 * reads.
 */
export function GroupNameLabel({ name }: { name: string }) {
  const forms = useMemo(() => shortenedGroupNames(name), [name])
  const label = useRef<HTMLSpanElement | null>(null)
  // The form that is tried; the full name first, again after every change of the width.
  const [tried, setTried] = useState({ name, index: 0 })
  const index = tried.name === name ? Math.min(tried.index, forms.length - 1) : 0

  // Before the browser draws: the next shorter form while the text is wider than its place.
  useLayoutEffect(() => {
    const element = label.current
    if (element === null || element.clientWidth === 0) {
      return
    }
    if (element.scrollWidth > element.clientWidth && index < forms.length - 1) {
      setTried({ name, index: index + 1 })
    }
  }, [name, index, forms])

  useLayoutEffect(() => {
    const element = label.current
    if (element === null) {
      return
    }
    let width = element.clientWidth
    const observer = new ResizeObserver(() => {
      if (element.clientWidth !== width) {
        width = element.clientWidth
        setTried({ name, index: 0 })
      }
    })
    observer.observe(element)
    return () => {
      observer.disconnect()
    }
  }, [name])

  const shown = forms[index] ?? name
  return (
    <span ref={label} className="min-w-0 flex-1 truncate" title={name}>
      {shown === name ? (
        name
      ) : (
        <>
          <span aria-hidden="true">{shown}</span>
          <span className="sr-only">{name}</span>
        </>
      )}
    </span>
  )
}

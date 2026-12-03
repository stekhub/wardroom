/**
 * The forms of a group name for a place that is too narrow for it (UI concept, "Sidebar"), from
 * the full name to the shortest: the parts before the last one are cut to their first letter, one
 * at a time from the left. `comp.lang.javascript` becomes `c.lang.javascript`, then
 * `c.l.javascript`. The last part says the most about a group and is never shortened.
 */
export function shortenedGroupNames(name: string): string[] {
  const parts = name.split('.')
  const forms = [name]
  for (let index = 0; index < parts.length - 1; index++) {
    const part = parts[index] ?? ''
    const firstLetter = Array.from(part)[0]
    if (firstLetter === undefined || firstLetter === part) {
      continue
    }
    parts[index] = firstLetter
    forms.push(parts.join('.'))
  }
  return forms
}

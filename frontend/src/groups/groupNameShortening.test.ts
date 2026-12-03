import { expect, test } from 'vitest'
import { shortenedGroupNames } from '@/groups/groupNameShortening'

test('the parts before the last one are cut to their first letter, one at a time from the left', () => {
  expect(shortenedGroupNames('comp.lang.javascript.frameworks')).toEqual([
    'comp.lang.javascript.frameworks',
    'c.lang.javascript.frameworks',
    'c.l.javascript.frameworks',
    'c.l.j.frameworks',
  ])
})

test('the last part is never shortened, so a name of one part has only its full form', () => {
  expect(shortenedGroupNames('announcements')).toEqual(['announcements'])
})

test('a part that is one letter already, or empty, adds no form', () => {
  expect(shortenedGroupNames('a.bc..talk')).toEqual(['a.bc..talk', 'a.b..talk'])
})

test('a first letter outside the basic plane is kept whole', () => {
  expect(shortenedGroupNames('😀😀.talk')).toEqual(['😀😀.talk', '😀.talk'])
})

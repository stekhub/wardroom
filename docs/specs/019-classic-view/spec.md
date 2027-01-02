# 019. Classic view

- Status: Accepted
- Date: 2026-11-23
- Related: [spec 008](../008-discussion-view/spec.md), [spec 013](../013-dark-theme/spec.md), [spec 014](../014-next-unread-and-mark-as-unread/spec.md), [spec 015](../015-accessibility-and-mobile-fixes/spec.md)
- Changes when accepted: "Views" in the UI concept

## Scope

A second way to show the groups: a compact list of the threads as a tree, and the selected article beside or below it. Step 23 of the [implementation plan](../../implementation-plan.md), before 1.0.

## Decisions

Decided by the owner on 2026-11-23. Moved before 1.0 by the owner on 2026-11-24.

1. The subscribed groups on the left as today, a compact tree of the threads at the top, and the selected article below it.
2. The choice applies to all groups: the whole interface switches.
3. The tree has a toggle to open or close a thread, the subject indented by reply depth, the author and the date. Unread articles are bold, with a dot. It is in thread order, newest thread first; no sorting or resizing of columns.
4. Only on wide screens. Below 768 pixels the card view is shown, whatever the choice; the setting says so.
5. The keyboard shortcuts and mark as unread ([spec 014](../014-next-unread-and-mark-as-unread/spec.md)) work in it, and it is checked for accessibility as in spec 015.

## Details added by the AI assistant

Open to a veto by the owner:

1. The choice "View: Cards or Classic" is in the settings section "Preferences" and is stored in the browser, like the theme, because it depends on the screen.
2. The sort tabs, the date view, "load older" and the header of the group stay as in the card view. "Newest thread first" means the order of the chosen tab.
3. The tree and the article each scroll on their own. The tree takes 40 percent of the height; the split cannot be moved.
4. Threads are closed at first and open with their toggle; the row of a closed thread shows the card article and the number of replies.
5. The tree follows the keyboard pattern of a tree: up and down move the selection, right opens a thread, left closes it, Enter shows the article. This is not a shortcut but the expected behavior of the control (WAI-ARIA tree grid).
6. The article pane shows the same header, menu and text as on the thread page, with reply, ignore and mark as unread. Bookmarks ([spec 020](../020-bookmarks/spec.md)) are added there when they are built, after 1.0.
7. A thread page address (`/groups/{id}/threads/{articleId}?article=`) opens the group in the classic view, with the thread open and the article selected, so links from the search work in both views.

## User stories

- As a long-time Usenet reader, I read a group in the three-pane layout I know.
- As the owner, I move through a thread with the arrow keys and read article after article.

## Functional requirements

- Selecting a row shows its article below. The article is marked read when its text is displayed, as on the thread page (spec 007).
- Opening a thread loads it with the existing thread endpoint; its replies appear nested below its row.
- `N` selects the next unread article, opening its thread, and goes on to the next thread and group as in spec 014.
- `J` and `K` select the next and the previous row, as the up and down arrows do, and show its article. Changed by the owner on 2026-11-24.
- `Space` scrolls the article pane by one screen; at the end of the article, it does what `N` does. `R` and `C` work on the selected article and its thread. Changed by the owner on 2026-11-24.
- Unread rows are bold and have a dot; the dot has a text for screen readers.
- Ignored threads and authors are left out as in the card view.
- A narrow screen always shows the card view; the setting says "Only on wide screens". While a reply is written, the change waits until the draft is done ([spec 009](../009-article-posting/spec.md)).

## API contracts

None. The tree uses the thread list and the thread endpoint of spec 008.

## Technical design

- The view is a new component next to `ThreadList` and `ThreadArticles`, using the same queries (`threadState.ts`), so read state and ignoring behave the same.
- The tree is a WAI-ARIA tree grid; rows are drawn only when visible, so long threads stay fast.
- The setting is stored in `localStorage` under `wardroom.view`, the place of the article under `wardroom.classic.article`, and the split of each layout under `wardroom.classic.split.beside` and `wardroom.classic.split.below`.

## Data model changes

None.

## Error handling

| Situation | Behavior |
|---|---|
| A thread cannot be loaded | The row shows the error with "Try again", as the thread page does |
| The selected article was deleted meanwhile | The selection moves to its thread |

## Security considerations

None beyond spec 007: article text and subjects are drawn as text.

## Testing requirements

- Switching the view changes all groups; a narrow screen shows the cards.
- Opening and closing threads; selecting shows the article and marks it read when displayed.
- Keyboard: up and down show the article of the row; right, left, Home and End.
- The row with author icon, author, date and replies; the article outside the list of the group; the sort order as a menu.
- The setting "Reading pane of the classic view"; the table with its columns when the article is below the list; rows of two lines in a window without room for three columns.
- The line between list and article: the arrow keys, the limits, the double click, and the stored split.
- The unread count of a closed thread; the column headers "Date" and "Replies" sort, turn the order and remove it.
- `N` and mark as unread in the classic view.
- A thread page address opens the classic view with the article selected.
- The accessibility checklist of spec 015 for the new view.

## Implementation tasks

1. Setting "View" in "Preferences".
2. Tree grid with rows, toggles and keyboard.
3. Article pane.
4. `N`, mark as unread and thread page addresses in the classic view.
5. Accessibility check; update the UI concept and the user guide.

## Changes

**2026-11-29, decided by the owner** after trying the first version, in which the tree was above the article. These points replace decision 1, detail 3 and detail 5 where they differ:

1. **Three columns:** the subscribed groups, the list of articles, and the selected article. The list and the article each scroll on their own and use the full height of the window.
2. **A fixed split:** the list takes two fifths of the area beside the sidebar, the article three fifths. It cannot be moved.
3. **A row of the list has two lines:** the subject, and below it the author, the date and, for a closed thread, the number of replies. The author icon stands in front, as on the cards. Replies are indented, up to 4 levels.
4. **A compact header of the group above the list only:** a small icon, the name, and the buttons as icons with tooltips. The sort order is a menu, "Sort by", in place of the tabs.
5. **The article is left-aligned** with a small subject line, not in the centered column of the card view.
6. **Arrow up and down show the article** of the row they reach, as `J` and `K` do. Home, End, and the moves of right and left to another row do the same.
7. **In a window narrower than 1100 pixels** the list is above the article, each with half of the height. Below 768 pixels the cards are shown, as before.

**2026-11-29, decided by the owner** after trying the three columns. These points replace point 2 above, and point 13 of the list below for the table:

1. **A setting "Article"** under "View" in the section "Preferences", shown when "Classic" is chosen: "Beside the list" (the default) or "Below the list". It is stored in the browser.
2. **"Below the list"** has the groups on the left, and to the right the list with the article under it, both at full width.
3. **"Below the list" shows the list as a table:** one line per row, with the columns Subject, Author, Date and Replies under column headers. The arrow, the indent and the unread dot are in the subject column, the author icon in the author column.
4. **"Beside the list" keeps the rows of two lines.**
5. **The split between list and article can be moved** in both layouts, by dragging the line between them. Each layout keeps its own position in the browser. Neither side can be made smaller than a fifth.
6. **The line works with the keyboard:** it can be focused, and the arrow keys move it.
7. **A double click on the line** puts it back to where it was at first: two fifths for the list beside the article, half above it.
8. **In a window narrower than 1100 pixels** the article is below the list and the rows keep two lines, whatever is chosen.
9. **The column headers are labels only.** The order is chosen with "Sort by".
10. **The columns have fixed widths;** the subject takes what is left.
11. **The split comes from the package `react-resizable-panels`,** the one behind the shadcn/ui component "Resizable".

**2026-11-29, decided by the owner** after a comparison with classic newsreaders. These points replace points 9 and 11 above:

1. **The split is Wardroom's own code,** without a package. It does what points 5 to 7 say.
2. **A closed thread with replies shows how many of its articles are unread:** as "2 unread" in the second line of a row, and in a column "Unread" of the table, between "Date" and "Replies".
3. **The column headers "Date" and "Replies" are buttons that sort the list.** The first click sorts with the largest value first ("Newest", "Most discussed"), the second with the smallest first ("Oldest", "Least discussed"), and the third removes the order, which gives "Latest activity" again. The header shows an arrow for the direction. The other headers are labels, and so are all of them in the date view, which has one order.
5. **The author column of the table is wider,** 20 rem in place of 14.
6. **The setting "Article" is named "Reading pane of the classic view",** with the choices "On the right" and "At the bottom" in place of "Beside the list" and "Below the list". It stands under "Classic", set in from the left. "View" is named "View of a group". Every choice has a line that says what it does.
7. **"Sort by" is in the header of the group, next to its name,** not on a line of its own. Only the menu is shown; the words "Sort by" are its name for a screen reader. Decided by the owner on 2026-11-30.
4. **"Fixed width" is remembered,** in both views: see [spec 007](../007-article-reading/spec.md).

**2026-11-29, during implementation, by the AI assistant and open to a veto:**

1. **Selecting a row does not change the address.** After a reload the group opens without a selection. The address of a thread page still opens its thread and article (detail 7).
2. **A thread that the list has not loaded** is shown at the top of the list: the thread of an address, and a thread that `N` leads to when it is not on the next three pages of the list either.
3. **Rows are in the page but not drawn while they are out of view** (CSS `content-visibility`), in place of removing them from the page. So the list keeps its rows for a screen reader and for the search of the browser.
4. **A row is no longer bold as soon as its article was read.** The thread page keeps its "new" markers while it is open; in a list of subjects the bold rows are what is left to read.
5. **The row of a closed thread stands for the card article.** When the thread is open, its first row is the first article of the thread, which can be one that is not available locally.
6. **An article by an ignored author is a row with an icon**, in muted text. Selecting it shows the line with "Show", as on the thread page.
7. **Opening a thread with its arrow shows no article** and marks nothing as read.
8. **Closing a thread keeps the article that is shown.** The row of the thread is then the selected one.
9. **Left on a reply moves to the article it answers.**
10. **An article marked as unread** stays unread while it is shown, and is marked as read when it is selected again.
11. **In a window lower than about 620 pixels** the view keeps a height of 576 pixels and the page scrolls.
12. **The date view has the list too.** The page for a new discussion is unchanged.
13. **The list has no column headers,** as its rows have two lines and no columns.
14. **Choosing a sort order on the address of a thread page** opens the group in that order, without the thread.
15. **In the table, replies are indented up to 8 levels,** as the subject column has the room.
16. **The column "Replies" shows the number alone,** and nothing for a thread without replies or an open one.
17. **A thread without replies shows no unread count.** It is bold and has the dot, which says the same.
18. **The line is also moved with Home and End,** to the smallest and the largest list. An arrow key moves it by 2 percent.
19. **"Sort by" of the classic view also lists "Oldest" and "Least discussed",** so the menu always shows the order of the list. The tabs of the card view stay as they are; the two orders are in [spec 008](../008-discussion-view/spec.md).

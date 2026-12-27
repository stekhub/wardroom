/**
 * The address of the thread page that opens at one article (spec 014).
 *
 * @param threadArticleId the ID the thread page is opened with
 */
export function articleAddress(groupId: number, threadArticleId: number, articleId: number) {
  return `/groups/${String(groupId)}/threads/${String(threadArticleId)}?article=${String(articleId)}`
}

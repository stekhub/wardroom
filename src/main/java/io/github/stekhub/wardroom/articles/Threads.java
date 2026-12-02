package io.github.stekhub.wardroom.articles;

import java.util.Collection;

/**
 * What the synchronization needs of the threading (spec 006, "Recomputation").
 */
public interface Threads {

    /**
     * Gives every article of the group that was stored or filled in since the last call its place in a thread, and
     * then evaluates the subject fallback of the group again. When no article got a place, the fallback is not
     * evaluated: nothing it looks at has changed. To be called after the articles are stored, outside a
     * transaction.
     *
     * <p>A failure is logged and not passed on: the articles keep the place they had, and the next call tries
     * again.
     */
    void recomputeGroup(long groupId);

    /**
     * Gives one article its place, from its own headers. For an article that is stored outside a synchronization
     * and may have no location, such as one the owner posted (spec 009). To be called after the article is stored,
     * outside a transaction. A failure is logged and not passed on.
     */
    void threadArticle(long articleId);

    /**
     * Tells the threading that articles got a location in the group, lost it or got another number there, or that
     * a stub among them was filled in. The stored threads of the group that these articles are in are computed
     * again (ADR 0042). To be called in the transaction that made the change, after it.
     */
    void articlesChangedInGroup(long groupId, Collection<Long> articleIds);
}

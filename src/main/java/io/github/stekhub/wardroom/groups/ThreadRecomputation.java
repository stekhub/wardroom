package io.github.stekhub.wardroom.groups;

import java.util.Collection;
import java.util.List;

/**
 * What the groups module needs of the threading (spec 006; data model, lifecycle rules). The module that builds
 * threads implements this interface as a Spring bean.
 */
public interface ThreadRecomputation {

    /**
     * The first step of removing some articles, a batch at a time (ADR 0043): finds what belongs to them.
     *
     * @return the articles of the threads that the given articles are in, the given ones among them, without
     *         stubs
     */
    List<Long> threadMembersOf(Collection<Long> articleIds);

    /**
     * Takes apart the threads of the given articles, after their locations in the group were removed and before
     * the articles themselves are. The stubs of the threads are deleted, and the articles that stay, because they
     * have a location elsewhere, lose their place. The stored threads of the group lose these threads. To be
     * called in the transaction of the removal, and followed by {@link #threadArticlesWithoutPlace()}.
     *
     * @param groupId   the group the articles are removed from, or {@code null} when they are removed because they
     *                  have no location at all
     * @param memberIds what {@link #threadMembersOf} returned
     */
    void forgetThreads(Long groupId, Collection<Long> memberIds);

    /**
     * Prepares the removal of all articles of a group in one transaction, when a server has renumbered
     * the group. Every thread that has an article located in the group loses its stubs, and its articles lose
     * their place. All other threads stay as they are. To be called before the articles are removed, in the same
     * transaction, and followed by {@link #threadArticlesWithoutPlace()}.
     */
    void forgetThreadsOfGroup(long groupId);

    /**
     * Gives every article that has no place its place in a thread. Stubs that these articles reference are created
     * again. To be called after the articles of a group were removed, in the same transaction.
     */
    void threadArticlesWithoutPlace();

    /**
     * Computes all threads again, after a server was removed with all its articles. All stubs are deleted, and
     * those that remaining articles still reference are created again. To be called in the transaction that
     * removed the articles.
     */
    void recomputeAllThreads();
}

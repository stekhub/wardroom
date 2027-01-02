package io.github.stekhub.wardroom.groups.internal;

import io.github.stekhub.wardroom.groups.ThreadRecomputation;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionOperations;

/**
 * Removes the articles of unsubscribed groups in the background (ADR 0043; data model, lifecycle rules).
 *
 * <ul>
 * <li>Unsubscribing deletes the subscription only. The locations that are left are the list of the work: a group
 * that is not subscribed and has locations is being removed.</li>
 * <li>The work is done a batch at a time, each in a short transaction, so other writes get their turn in
 * between. A batch is whole threads.</li>
 * <li>It runs after an unsubscribe and at the start, until nothing is left. A restart in the middle loses
 * nothing.</li>
 * <li>Afterwards it removes the articles that have no location for another reason, such as a stub that was
 * filled in when it was read.</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
class GroupRemoval {

    /** How many articles a batch starts from; the threads they are in are removed whole. */
    static final int BATCH_SIZE = 1000;

    private final SubscriptionRepository subscriptionRepository;
    private final ThreadRecomputation threadRecomputation;
    private final TransactionOperations transactionOperations;
    private final GroupRemovalProperties groupRemovalProperties;

    private final AtomicBoolean requested = new AtomicBoolean();
    private final AtomicBoolean running = new AtomicBoolean();

    @EventListener(ApplicationReadyEvent.class)
    void removeAtStart() {
        removeSoon();
    }

    /** Asks for a removal run. With one running already, that run starts over when it is done. Never throws. */
    void removeSoon() {
        requested.set(true);
        if (groupRemovalProperties.background()) {
            Thread.ofVirtual().name("group-removal").start(this::run);
        } else {
            run();
        }
    }

    private void run() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        try {
            while (requested.getAndSet(false)) {
                removeUnsubscribedGroups();
                removeArticlesWithoutLocation();
            }
        } catch (RuntimeException e) {
            log.error("Removing the articles of unsubscribed groups failed. It goes on after the next unsubscribe"
                    + " and at the next start.", e);
        } finally {
            running.set(false);
        }
        if (requested.get()) {
            // A request that came in while this run was ending.
            run();
        }
    }

    /**
     * Removes the groups until none is left. Removing one can leave work in another: a post of the owner that went
     * to two groups loses its last location with the second one, and then belongs to the group it was posted from,
     * which was already done.
     */
    private void removeUnsubscribedGroups() {
        boolean removedSomething = true;
        while (removedSomething) {
            removedSomething = false;
            for (long groupId : subscriptionRepository.findGroupsBeingRemoved()) {
                removedSomething |= removeGroup(groupId);
            }
        }
    }

    /** @return whether there was something to remove */
    private boolean removeGroup(long groupId) {
        long startedAt = System.currentTimeMillis();
        int batches = 0;
        int removedArticles = 0;
        int removedInBatch = removeBatch(groupId);
        while (removedInBatch >= 0) {
            batches++;
            removedArticles += removedInBatch;
            removedInBatch = removeBatch(groupId);
        }
        log.info("The articles of the unsubscribed group {} were removed: {} articles in {} ms", groupId,
                removedArticles, System.currentTimeMillis() - startedAt);
        return batches > 0;
    }

    /**
     * Removes some threads of the group, in one transaction.
     *
     * @return how many articles were deleted, or -1 when nothing of the group was left to remove
     */
    int removeBatch(long groupId) {
        Integer removed = transactionOperations.execute(status -> {
            // Subscribing is refused while the group is being removed, so this only guards against surprises.
            if (!subscriptionRepository.isBeingRemoved(groupId)) {
                return -1;
            }
            List<Long> articleIds = subscriptionRepository.findArticlesToRemove(groupId, BATCH_SIZE);
            if (articleIds.isEmpty()) {
                return -1;
            }
            List<Long> memberIds = threadRecomputation.threadMembersOf(articleIds);
            subscriptionRepository.deleteLocations(groupId, memberIds);
            threadRecomputation.forgetThreads(groupId, memberIds);
            int deleted = subscriptionRepository.deleteArticlesWithoutLocation(groupId, memberIds);
            threadRecomputation.threadArticlesWithoutPlace();
            return deleted;
        });
        return removed == null ? -1 : removed;
    }

    /**
     * Removes the articles that have no location and are not waiting for one. Looking for them reads every
     * article, outside a transaction, so nothing waits for it.
     */
    private void removeArticlesWithoutLocation() {
        int removedArticles = 0;
        List<Long> articleIds = subscriptionRepository.findArticlesWithoutLocation(BATCH_SIZE);
        while (!articleIds.isEmpty()) {
            List<Long> found = articleIds;
            Integer removed = transactionOperations.execute(status -> {
                List<Long> memberIds = threadRecomputation.threadMembersOf(found);
                threadRecomputation.forgetThreads(null, memberIds);
                int deleted = subscriptionRepository.deleteArticlesWithoutLocation(null, memberIds);
                threadRecomputation.threadArticlesWithoutPlace();
                return deleted;
            });
            if (removed == null || removed == 0) {
                // Nothing was deleted, so asking again would find the same articles.
                break;
            }
            removedArticles += removed;
            articleIds = subscriptionRepository.findArticlesWithoutLocation(BATCH_SIZE);
        }
        if (removedArticles > 0) {
            log.info("{} articles without a location were removed", removedArticles);
        }
    }
}

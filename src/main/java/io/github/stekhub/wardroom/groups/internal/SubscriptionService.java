package io.github.stekhub.wardroom.groups.internal;

import io.github.stekhub.wardroom.groups.GroupSynchronization;
import io.github.stekhub.wardroom.groups.internal.GroupFailures.GroupBeingRemovedException;
import io.github.stekhub.wardroom.groups.internal.GroupFailures.GroupNotFoundException;
import io.github.stekhub.wardroom.groups.internal.GroupFailures.GroupNotSubscribedException;
import io.github.stekhub.wardroom.groups.internal.GroupFailures.GroupRemovedException;
import io.github.stekhub.wardroom.groups.internal.SubscriptionRepository.GroupState;
import io.github.stekhub.wardroom.groups.internal.SubscriptionResponses.SubscriptionResponse;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;

/** Subscribing, unsubscribing, the subscription list and marking a group as read (spec 004). */
@Slf4j
@Service
@RequiredArgsConstructor
class SubscriptionService {

    private final SubscriptionRepository subscriptionRepository;
    private final TransactionOperations transactionOperations;
    private final GroupSynchronization groupSynchronization;
    private final GroupRemoval groupRemoval;

    List<SubscriptionResponse> subscriptions() {
        Set<Long> synchronizingGroupIds = groupSynchronization.synchronizingGroupIds();
        return subscriptionRepository.findAll().stream()
                .map(subscription -> SubscriptionResponse.of(subscription,
                        synchronizingGroupIds.contains(subscription.groupId())))
                .toList();
    }

    /**
     * Subscribing to a subscribed group has no effect, also when the server has removed the group since. A new
     * subscription is handed to the synchronization once it is stored; the first synchronization runs in the
     * background.
     *
     * @throws GroupNotFoundException      when no group has this ID
     * @throws GroupRemovedException       when the server no longer lists the group
     * @throws GroupBeingRemovedException  when the group was unsubscribed and its articles are not removed yet
     */
    void subscribe(long groupId) {
        boolean added;
        try {
            added = addSubscription(groupId);
        } catch (GroupBeingRemovedException e) {
            // A removal that ended with an error would otherwise wait for the next unsubscribe or start.
            groupRemoval.removeSoon();
            throw e;
        }
        if (added) {
            log.info("The group {} was subscribed", groupId);
            groupSynchronization.groupSubscribed(groupId);
        }
    }

    private boolean addSubscription(long groupId) {
        return Boolean.TRUE.equals(transactionOperations.execute(status -> {
            GroupState groupState = subscriptionRepository.findGroupState(groupId)
                    .orElseThrow(GroupNotFoundException::new);
            if (groupState.subscribed()) {
                return false;
            }
            if (groupState.removed()) {
                throw new GroupRemovedException();
            }
            if (subscriptionRepository.isBeingRemoved(groupId)) {
                // Old read states and numbers must not meet a new first synchronization (ADR 0043).
                throw new GroupBeingRemovedException();
            }
            subscriptionRepository.subscribe(groupId);
            return true;
        }));
    }

    /**
     * Unsubscribing from a group that is not subscribed has no effect. A running synchronization of the group is
     * cancelled first, so that it cannot store articles afterwards. The subscription is gone when this returns;
     * the articles of the group are removed in the background (ADR 0043).
     *
     * @throws GroupNotFoundException when no group has this ID
     */
    void unsubscribe(long groupId) {
        boolean removed = groupSynchronization.withoutSynchronization(groupId, () -> removeSubscription(groupId));
        if (removed) {
            log.info("The group {} was unsubscribed; its articles are removed in the background", groupId);
            groupRemoval.removeSoon();
        }
    }

    private boolean removeSubscription(long groupId) {
        return Boolean.TRUE.equals(transactionOperations.execute(status -> {
            GroupState groupState = subscriptionRepository.findGroupState(groupId)
                    .orElseThrow(GroupNotFoundException::new);
            if (!groupState.subscribed()) {
                return false;
            }
            subscriptionRepository.unsubscribe(groupId);
            return true;
        }));
    }

    /**
     * @throws GroupNotFoundException      when no group has this ID
     * @throws GroupNotSubscribedException when the group is not subscribed
     */
    void markAllRead(long groupId) {
        transactionOperations.executeWithoutResult(status -> {
            GroupState groupState = subscriptionRepository.findGroupState(groupId)
                    .orElseThrow(GroupNotFoundException::new);
            if (!groupState.subscribed()) {
                throw new GroupNotSubscribedException();
            }
            int marked = subscriptionRepository.markAllRead(groupId);
            log.debug("{} locations of the articles of the group {} were marked as read", marked, groupId);
        });
    }
}

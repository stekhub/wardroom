package io.github.stekhub.wardroom.articles.internal;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.info.BuildProperties;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionOperations;

/**
 * Builds the stored threads of all groups again after an update of Wardroom (ADR 0042).
 *
 * <ul>
 * <li>The rows are written with the articles, in one transaction, so only an error in the code can make them wrong.
 * A version that corrects such an error also repairs the rows this way.</li>
 * <li>The version that built the rows last is stored. With the same version nothing is done at the start.</li>
 * <li>Right after the migration that created or filled the table, the rows are complete, and only the version is
 * stored.</li>
 * <li>The work runs in the background, one group in one transaction, while the application is in use.</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
class ThreadSummaryStartup {

    /** What the migration stores as the builder of the rows. */
    static final String BUILT_BY_MIGRATION = "migration";

    /** The version of a build that has none, as when the application is started from the sources. */
    static final String UNKNOWN_VERSION = "development";

    private final ThreadSummaryRepository threadSummaryRepository;
    private final TransactionOperations transactionOperations;
    private final ObjectProvider<BuildProperties> buildProperties;

    @EventListener(ApplicationReadyEvent.class)
    void rebuildAfterAnUpdate() {
        BuildProperties build = buildProperties.getIfAvailable();
        String runningVersion = build == null || build.getVersion() == null ? UNKNOWN_VERSION : build.getVersion();
        try {
            String builtBy = threadSummaryRepository.findBuiltBy();
            if (runningVersion.equals(builtBy)) {
                return;
            }
            if (BUILT_BY_MIGRATION.equals(builtBy)) {
                threadSummaryRepository.storeBuiltBy(runningVersion);
                return;
            }
            Thread.ofVirtual().name("thread-summary-rebuild").start(() -> rebuild(runningVersion));
        } catch (RuntimeException e) {
            log.error("The stored threads could not be checked at the start. The next start tries again.", e);
        }
    }

    /** Builds the rows of every group again and stores the version that did it. Never throws. */
    void rebuild(String runningVersion) {
        try {
            long startedAt = System.currentTimeMillis();
            int groups = 0;
            for (long groupId : threadSummaryRepository.findGroupsToRebuild()) {
                transactionOperations.executeWithoutResult(status -> threadSummaryRepository.rebuildGroup(groupId));
                groups++;
            }
            threadSummaryRepository.storeBuiltBy(runningVersion);
            log.info("The stored threads were built again after the update to {}: {} groups in {} ms",
                    runningVersion, groups, System.currentTimeMillis() - startedAt);
        } catch (RuntimeException e) {
            log.error("The stored threads could not be built again after the update. The next start tries again.",
                    e);
        }
    }
}

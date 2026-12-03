package io.github.stekhub.wardroom.auth.internal;

import io.github.stekhub.wardroom.auth.AccountReset;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;

/** The reset of the account from the menu of the Windows app (ADR 0017, spec 026). */
@Slf4j
@Service
@RequiredArgsConstructor
class AccountResetService implements AccountReset {

    private final AccountRepository accountRepository;
    private final TransactionOperations transactionOperations;

    @Override
    public void resetAccount() {
        transactionOperations.executeWithoutResult(status -> {
            accountRepository.deleteAllSessions();
            accountRepository.deleteRecoveryCodes();
            accountRepository.deleteAccount();
        });
        log.info("The account was reset; the next visit shows the setup");
    }
}

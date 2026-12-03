package io.github.stekhub.wardroom.auth;

/**
 * Deletes the account, as the reset of ADR 0017 does with a database tool. The next visit then shows the setup
 * wizard, and creating the new account removes the NNTP login and the second factor ({@link AccountCreationCleanup}).
 * Groups, articles and read state are kept.
 *
 * <p>Only the Windows app offers it, in the menu of its icon, because a Windows computer usually has no SQLite tool
 * (spec 026). It is not reachable over HTTP.
 */
public interface AccountReset {

    /** Deletes the account and ends all sessions. Does nothing when there is no account. */
    void resetAccount();
}

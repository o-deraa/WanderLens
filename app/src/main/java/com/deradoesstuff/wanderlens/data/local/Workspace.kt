package com.deradoesstuff.wanderlens.data.local

/**
 * Which local workspace the app is currently using (P10.1).
 *
 * One namespace per account, plus the pre-authentication legacy workspace. Every file the
 * app owns keyed by this: Room database, DataStore, avatar directory. Nothing is keyed by
 * email — an email can change, and a raw address is not a safe directory name.
 *
 * [GUEST] deliberately reproduces the *old* file names, so the P9 collection that already
 * exists on the device is simply the guest workspace. Nothing is migrated, renamed or
 * deleted; "Continue as Guest" opens exactly the data that was there before.
 */
@JvmInline
value class Workspace(val id: String) {

    val isGuest: Boolean get() = this == GUEST

    /** Room file name. Guest keeps the legacy name so existing rows are untouched. */
    val databaseName: String
        get() = if (isGuest) "wanderlens.db" else "wanderlens_$id.db"

    /** DataStore file base name. */
    val profileStoreName: String
        get() = if (isGuest) "wanderlens_profile" else "wanderlens_profile_$id"

    /** App-private directory for this workspace's avatar. */
    val avatarDirectory: String
        get() = if (isGuest) "avatar" else "avatar_$id"

    /** Short, non-secret label used in settings text. */
    val label: String get() = if (isGuest) "Guest" else "Account"

    companion object {
        /** The pre-authentication local collection. Never migrated, never deleted. */
        val GUEST = Workspace("guest")

        fun of(accountId: String): Workspace = Workspace(accountId)
    }
}

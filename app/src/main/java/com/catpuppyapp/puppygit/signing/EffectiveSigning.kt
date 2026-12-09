package com.catpuppyapp.puppygit.signing

import com.catpuppyapp.puppygit.settings.CommitSigningSettings

/*
 * Which key signs the commits of a repository. Pure logic, no Android or libgit2 dependencies, so it can be unit tested.
 */

/** What a repository says about its signing key. */
sealed interface RepoSigningChoice {
    /** the default */
    data object FollowGlobal : RepoSigningChoice

    /** [keyId] 0 means "None": no signing for the repository, whatever the global setting is */
    data class Custom(val keyId: Long, val providerPackage: String) : RepoSigningChoice
}

enum class SigningSource { GLOBAL, REPOSITORY }

/** The key which is used, or none. */
data class EffectiveSigning(
    val keyId: Long,
    val providerPackage: String,
    val source: SigningSource,
) {
    /** commits are signed only if there is a key and an app to sign with */
    val enabled: Boolean get() = keyId != 0L && providerPackage.isNotBlank()
}

/**
 * The global setting counts as "None" unless it is enabled: older versions had a separate
 * "Sign commits" switch, a key which was selected but switched off still means no signing.
 */
fun effectiveSigning(global: CommitSigningSettings, repo: RepoSigningChoice): EffectiveSigning = when (repo) {
    RepoSigningChoice.FollowGlobal -> EffectiveSigning(
        keyId = if (global.enabled) global.keyId else 0L,
        providerPackage = global.providerPackage,
        source = SigningSource.GLOBAL,
    )

    is RepoSigningChoice.Custom -> EffectiveSigning(repo.keyId, repo.providerPackage, SigningSource.REPOSITORY)
}

/** value of the git config entry for "None" */
const val REPO_SIGNING_KEY_NONE = "none"

/** the key as written in the repository's git config, `formatKeyId()` without the "0x" */
fun repoSigningKeyText(keyId: Long): String = if (keyId == 0L) REPO_SIGNING_KEY_NONE else formatKeyId(keyId)

/**
 * Reads the two git config entries of a repository. No entry means [RepoSigningChoice.FollowGlobal],
 * and so does a value which isn't "none" or a key id: guessing a key for it would be worse.
 */
fun parseRepoSigning(keyText: String, providerPackage: String): RepoSigningChoice {
    val text = keyText.trim()
    if (text.isEmpty()) {
        return RepoSigningChoice.FollowGlobal
    }
    if (text.equals(REPO_SIGNING_KEY_NONE, ignoreCase = true)) {
        return RepoSigningChoice.Custom(0L, providerPackage)
    }

    // key to hex string
    val keyId = text.removePrefix("0x").removePrefix("0X").toULongOrNull(16)?.toLong()
        ?: return RepoSigningChoice.FollowGlobal
    return RepoSigningChoice.Custom(keyId, providerPackage)
}

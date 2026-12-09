package com.catpuppyapp.puppygit.signing

import com.catpuppyapp.puppygit.utils.Libgit2Helper
import com.catpuppyapp.puppygit.utils.MyLog
import com.github.git24j.core.Config
import com.github.git24j.core.Repository

private const val TAG = "RepoSigningConfig"

/**
 * The signing key of a repository, in its `.git/config` like the user name and email:
 *
 * ```
 * [puppygit]
 *     signingkey = 0x0123456789ABCDEF   # or "none"
 *     signingprovider = org.sufficientlysecure.keychain
 * ```
 *
 * Without `signingkey` the repository follows the global setting.
 */
object RepoSigningConfig {
    private const val KEY = "puppygit.signingkey"
    private const val PROVIDER = "puppygit.signingprovider"

    fun read(repo: Repository): RepoSigningChoice {
        val config = Libgit2Helper.getRepoConfigForRead(repo)
        return parseRepoSigning(config.getString(KEY).orElse(""), config.getString(PROVIDER).orElse(""))
    }

    /** like [read], but an unreadable config follows the global setting instead of failing the commit */
    // TODO 20261209 需要改成加个字段判断模式是跟随全局还是自定义，然后再读取字段，目前这样无法实现自定义并且禁用签名
    fun readOrFollowGlobal(repo: Repository): RepoSigningChoice = try {
        read(repo)
    } catch (e: Exception) {
        MyLog.e(TAG, "#readOrFollowGlobal err: ${e.stackTraceToString()}")
        RepoSigningChoice.FollowGlobal
    }

    fun write(repo: Repository, choice: RepoSigningChoice) {
        val config = Libgit2Helper.getRepoConfigForWrite(repo)
        when (choice) {
            RepoSigningChoice.FollowGlobal -> {
                deleteIfExists(config) { it.deleteEntry(KEY) }
                deleteIfExists(config) { it.deleteEntry(PROVIDER) }
            }

            is RepoSigningChoice.Custom -> {
                config.setString(KEY, repoSigningKeyText(choice.keyId))
                config.setString(PROVIDER, choice.providerPackage)
            }
        }
    }

    // deleting a missing entry throws, but then it is as deleted as we want
    private fun deleteIfExists(config: Config, delete: (Config) -> Unit) {
        try {
            delete(config)
        } catch (e: Exception) {
            // ignore key not exists exception and throw others
            if (e.localizedMessage?.contains("could not find key") != true) {
                throw e
            }
        }
    }
}

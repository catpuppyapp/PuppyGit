package com.catpuppyapp.puppygit.signing

import com.catpuppyapp.puppygit.play.pro.R
import com.catpuppyapp.puppygit.settings.CommitSigningSettings
import com.catpuppyapp.puppygit.settings.SettingsUtil
import com.catpuppyapp.puppygit.utils.AppModel
import com.github.git24j.core.Commit
import com.github.git24j.core.GitException
import com.github.git24j.core.Oid
import com.github.git24j.core.Reference
import com.github.git24j.core.Repository
import com.github.git24j.core.Signature
import com.github.git24j.core.Tree

private const val GPG_SIGNATURE_HEADER = "gpgsig"
private const val HEAD = "HEAD"

object CommitSigner {
    /** always read the latest settings, callers may hold an old settings snapshot */
    fun globalSettings(): CommitSigningSettings = SettingsUtil.getSettingsSnapshot().commitSigning

    /**
     * What signs the commits of [repo]: its own key if it has one, else the global key.
     * [CommitSigningSettings.enabled] is true only if there is a key to sign with.
     */
    fun settingsFor(repo: Repository): CommitSigningSettings {
        val effective = effectiveSigning(globalSettings(), RepoSigningConfig.readOrFollowGlobal(repo))
        return CommitSigningSettings(effective.enabled, effective.providerPackage, effective.keyId)
    }

    // is signed, but not means signature verified
    fun isSigned(commit: Commit): Boolean = commit.headerField(GPG_SIGNATURE_HEADER) != null

    /** call before reusing the message of an existing commit */
    fun requireUtf8Message(commit: Commit) {
        if (!isUtf8Encoding(commit.messageEncoding())) {
            throw OpenPgpSigningException(AppModel.realAppContext.getString(R.string.signature_unsupported_encoding))
        }
    }

    /** write a signed commit object, does not update any reference */
    internal fun writeSignedCommit(
        repo: Repository,
        author: Signature,
        committer: Signature,
        message: String,
        tree: Tree,
        parents: List<Commit>,
        signing: CommitSigningSettings,
    ): Oid {
        // message encoding null means utf8
        val content = Commit.createBuffer(repo, author, committer, null, message, tree, parents).toString()
        val signature = OpenPgpClient(AppModel.realAppContext, signing.providerPackage)
            .detachedSign(content.toByteArray(Charsets.UTF_8), signing.keyId)
        return Commit.createWithSignature(repo, content, signature, GPG_SIGNATURE_HEADER)
    }

    /**
     * Signed version of `git commit` and `git commit --amend`.
     * Like libgit2, only update [updateRef] if it still points to the commit which the new commit is based on,
     * checked again after signing, because signing may wait for the user.
     *
     * @param updateRef a full branch ref name or "HEAD"
     * @param amendTarget the commit to replace when amending, else null
     * @param parents parents of the new commit
     */
    fun createCommit(
        repo: Repository,
        updateRef: String,
        author: Signature,
        committer: Signature,
        message: String,
        tree: Tree,
        parents: List<Commit>,
        amendTarget: Commit?,
        signing: CommitSigningSettings,
    ): Oid {
        // "HEAD" may be symbolic (on a branch, maybe unborn) or direct (detached)
        val refName = if (updateRef == HEAD) Reference.lookup(repo, HEAD)?.symbolicTarget() ?: HEAD else updateRef

        val expectedTip = (amendTarget ?: parents.firstOrNull())?.id()
        if (Reference.lookup(repo, refName)?.target() != expectedTip) {
            throw OpenPgpSigningException(AppModel.realAppContext.getString(R.string.openpgp_ref_changed))
        }

        val oid = writeSignedCommit(repo, author, committer, message, tree, parents, signing)

        val logMessage = commitReflogMessage(message, amend = amendTarget != null, parentCount = parents.size)
        try {
            // what difference `expectedTip` is null or not?
            if (expectedTip == null) {
                Reference.create(repo, refName, oid, false, logMessage)
            } else {
                Reference.createMatching(repo, refName, oid, true, expectedTip, logMessage)
            }
        } catch (e: GitException) {
            // e.g. a background pull moved the branch while waiting for the signature
            throw OpenPgpSigningException(AppModel.realAppContext.getString(R.string.openpgp_ref_changed), e)
        }

        return oid
    }

    /**
     * libgit2 can not sign commits which it creates when rebasing, so replace the commit at detached HEAD,
     * which `git_rebase_commit()` just created, with a signed copy of it.
     * If failed, HEAD is moved back to the parent: the changes stay staged and rebase can be continued.
     */
    fun signRebasedHead(repo: Repository, unsignedOid: Oid, signing: CommitSigningSettings): Oid {
        val unsigned = Commit.lookup(repo, unsignedOid)
        val parents = (0 until unsigned.parentCount()).map { unsigned.parent(it) }

        val signedOid = try {
            requireUtf8Message(unsigned)
            writeSignedCommit(repo, unsigned.author(), unsigned.committer(), unsigned.messageRaw(), unsigned.tree(), parents, signing)
        } catch (e: Exception) {
            Reference.createMatching(repo, HEAD, parents.first().id(), true, unsignedOid, "rebase: signing failed")
            throw e
        }

        Reference.createMatching(repo, HEAD, signedOid, true, unsignedOid, "rebase: sign commit")
        return signedOid
    }
}

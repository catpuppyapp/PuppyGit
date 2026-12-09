package com.catpuppyapp.puppygit.signing

import com.catpuppyapp.puppygit.play.pro.R
import com.catpuppyapp.puppygit.settings.CommitSigningSettings
import com.catpuppyapp.puppygit.utils.AppModel
import com.github.git24j.core.GitException
import com.github.git24j.core.GitObject
import com.github.git24j.core.Oid
import com.github.git24j.core.Reference
import com.github.git24j.core.Repository
import com.github.git24j.core.Signature

private const val TAGS_PREFIX = "refs/tags/"

object TagSigner {
    private fun error(resId: Int, cause: Throwable? = null) =
        OpenPgpSigningException(AppModel.realAppContext.getString(resId), cause)

    /**
     * Signed version of `git tag -a`, blocks, never call it on the main thread.
     * Creates a signed tag or throws, there is no fallback to an unsigned tag.
     * Nothing is written until the provider returned the signature.
     *
     * @param signing what [CommitSigner.settingsFor] returned, the same key signs commits and tags
     * @param force replace an existing tag of this name, only if it didn't change while signing
     * @return id of the tag object
     */
    fun create(
        repo: Repository,
        tagName: String,
        targetCommit: Oid,
        tagger: Signature,
        message: String,
        force: Boolean,
        signing: CommitSigningSettings,
    ): Oid {
        if (!signing.isEnabled()) {
            throw error(R.string.sign_tag_no_key)
        }

        val refName = TAGS_PREFIX + tagName
        // check before asking the user for anything
        if (!Reference.isValidName(refName)) {
            throw error(R.string.sign_tag_invalid_name)
        }
        val replaced = Reference.lookup(repo, refName)?.target()
        if (replaced != null && !force) {
            throw error(R.string.sign_tag_exists)
        }

        val content = buildTagContent(
            targetCommitHex = targetCommit.toString(),
            tagName = tagName,
            taggerName = tagger.name,
            taggerEmail = tagger.email,
            epochSeconds = tagger.timeInUtcSeconds(),
            offsetMinutes = tagger.timeOffsetInMinutes(),
            message = message,
        )

        val signature = OpenPgpClient(AppModel.realAppContext, signing.providerPackage).detachedSign(
            content.toByteArray(Charsets.UTF_8),
            signing.keyId,
            cancelledMessage = AppModel.realAppContext.getString(R.string.sign_tag_cancelled),
        )

        val oid = repo.odb().write(appendTagSignature(content, signature), GitObject.Type.TAG)

        try {
            val logMessage = "tag: $tagName"
            if (replaced == null) {
                Reference.create(repo, refName, oid, false, logMessage)
            } else {
                Reference.createMatching(repo, refName, oid, true, replaced, logMessage)
            }
        } catch (e: GitException) {
            throw error(R.string.sign_tag_changed, e)
        }

        return oid
    }
}

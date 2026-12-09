package com.catpuppyapp.puppygit.signing

import android.content.Context
import com.catpuppyapp.puppygit.play.pro.R
import com.github.git24j.core.GitObject
import com.github.git24j.core.Reference
import com.github.git24j.core.Repository

object TagVerifier {
    /**
     * Check the signature of the annotated tag which [refName] points to.
     * Blocks, never call it on the main thread.
     *
     * @param refName full name, "refs/tags/..."
     * @return a text for the user: the result of the provider and what the signature covers
     */
    fun verify(context: Context, repo: Repository, refName: String): String {
        fun error(resId: Int) = OpenPgpSigningException(context.getString(resId))

        val oid = Reference.lookup(repo, refName)?.target() ?: throw error(R.string.sign_tag_changed)
        val obj = repo.odb().read(oid)
        // a lightweight tag points to a commit, it can't have a signature of its own
        if (obj == null || obj.type() != GitObject.Type.TAG) {
            throw error(R.string.not_signed)
        }

        val data = splitSignedTag(obj.data()) ?: throw error(R.string.not_signed)
        // e.g. ssh or x509 signatures
        val signature = normalizeArmoredSignature(data.signature) ?: throw error(R.string.signature_unsupported)

        val report = SignatureCheck.report(context, repo, data.content, signature.toByteArray(Charsets.UTF_8))

        val content = String(data.content, Charsets.UTF_8)
        val signedName = tagHeaderValue(content, "tag") ?: ""
        return buildString {
            append(report)
            // the signature covers the name inside of the tag object, not the name of the reference
            if (refName != "refs/tags/$signedName") {
                append("\n\n").append(context.getString(R.string.signature_tag_name_differs))
            }
            append("\n\n").append(context.getString(R.string.tag_name)).append(": ").append(signedName)
            append("\n\n").append(context.getString(R.string.target)).append(": ").append(tagHeaderValue(content, "object") ?: "")
        }
    }
}

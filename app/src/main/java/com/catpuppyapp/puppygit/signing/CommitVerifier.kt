package com.catpuppyapp.puppygit.signing

import android.content.Context
import com.catpuppyapp.puppygit.play.pro.R
import com.github.git24j.core.Commit
import com.github.git24j.core.Oid
import com.github.git24j.core.Repository

object CommitVerifier {
    /**
     * Ask the OpenPGP provider to check the signature of a commit.
     * Blocks, never call it on the main thread.
     *
     * @return a text for the user: status, key id and user id of the signing key
     */
    fun verify(context: Context, repo: Repository, commitOidStr: String): String {
        val commit = Commit.lookup(repo, Oid.of(commitOidStr, repo.oidType()))

        // other encodings can not be restored byte by byte, would report a good signature as bad
        if (!isUtf8Encoding(commit.messageEncoding())) {
            throw OpenPgpSigningException(context.getString(R.string.signature_unsupported))
        }

        val data = splitSignedCommit(commit.rawHeader(), commit.messageRaw())
            ?: throw OpenPgpSigningException(context.getString(R.string.not_signed))
        // e.g. ssh or x509 signatures
        val signature = normalizeArmoredSignature(data.signature.toByteArray(Charsets.UTF_8))
            ?: throw OpenPgpSigningException(context.getString(R.string.signature_unsupported))

        return SignatureCheck.report(context, repo, data.content.toByteArray(Charsets.UTF_8), signature.toByteArray(Charsets.UTF_8))
    }
}

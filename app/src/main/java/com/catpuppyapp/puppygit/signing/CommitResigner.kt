package com.catpuppyapp.puppygit.signing

import com.catpuppyapp.puppygit.play.pro.R
import com.catpuppyapp.puppygit.utils.AppModel
import com.github.git24j.core.Commit
import com.github.git24j.core.GitException
import com.github.git24j.core.Oid
import com.github.git24j.core.Reference
import com.github.git24j.core.Repository
import com.github.git24j.core.Revwalk
import com.github.git24j.core.SortT
import java.util.EnumSet

/**
 * @param refName what will be updated, a full branch ref name or "HEAD" if detached
 * @param commits the commits to recreate, parents before children, the first one is the chosen commit
 */
class ResignPlan(val refName: String, val headOid: Oid, val commits: List<Oid>)

/** Sign existing commits of the current branch: rewrite them without changing files, message, author or committer */
object CommitResigner {
    private const val HEAD = "HEAD"

    private fun error(resId: Int) = OpenPgpSigningException(AppModel.realAppContext.getString(resId))

    fun plan(repo: Repository, targetOidStr: String): ResignPlan {
        if (!CommitSigner.settingsFor(repo).isEnabled()) {
            throw error(R.string.sign_commit_no_key)
        }
        if (repo.state() != Repository.StateT.NONE) {
            throw error(R.string.sign_commit_repo_busy)
        }
        // parents at the shallow boundary are missing, rewriting such a commit would cut the history
        if (repo.isShallow) {
            throw error(R.string.sign_commit_shallow)
        }

        val head = Reference.lookup(repo, HEAD)
        val refName = head?.symbolicTarget() ?: HEAD
        val headOid = Reference.lookup(repo, refName)?.target() ?: throw error(R.string.sign_commit_not_in_branch)
        val target = Commit.lookup(repo, Oid.of(targetOidStr, repo.oidType()))

        val walk = Revwalk.create(repo)
        // parents first then children, replay the commit history
        walk.sorting(EnumSet.of(SortT.TOPOLOGICAL, SortT.REVERSE))
        walk.push(headOid)
        // older commits never need a rewrite
        // find target commit's parents, and ignore them
        for (i in 0 until target.parentCount()) {
            // hide means ignore
            walk.hide(target.parentId(i)!!)
        }

        val walked = generateSequence { walk.next() }.map { oid ->
            val commit = Commit.lookup(repo, oid)
            oid to (0 until commit.parentCount()).map { commit.parentId(it)!! }
        }.toList()

        val commits = commitsToRewrite(walked, target.id()!!)
        if (commits.isEmpty()) {
            throw error(R.string.sign_commit_not_in_branch)
        }

        // check all before asking the user for anything, others can not be restored byte by byte
        commits.forEach { CommitSigner.requireUtf8Message(Commit.lookup(repo, it)) }

        return ResignPlan(refName, headOid, commits)
    }

    /**
     * Blocks, never call it on the main thread.
     * The branch is only moved after every commit got signed, so if cancelled or failed, nothing changes.
     *
     * @param plan what the user confirmed
     * @return the new head
     */
    fun execute(repo: Repository, plan: ResignPlan): Oid {
        if (repo.state() != Repository.StateT.NONE) {
            throw error(R.string.sign_commit_repo_busy)
        }
        if (Reference.lookup(repo, plan.refName)?.target() != plan.headOid) {
            throw error(R.string.openpgp_ref_changed)
        }

        val signing = CommitSigner.settingsFor(repo)
        val rewritten = mutableMapOf<Oid, Oid>()

        for (oldOid in plan.commits) {
            val old = Commit.lookup(repo, oldOid)
            val parents = (0 until old.parentCount()).map {
                val parentOid = old.parentId(it)!!
                Commit.lookup(repo, rewritten[parentOid] ?: parentOid)
            }

            rewritten[oldOid] = CommitSigner.writeSignedCommit(
                repo, old.author(), old.committer(), old.messageRaw(), old.tree(), parents, signing
            )
        }

        val newHead = rewritten[plan.headOid] ?: throw error(R.string.openpgp_ref_changed)
        try {
            Reference.createMatching(repo, plan.refName, newHead, true, plan.headOid, "sign commits")
        } catch (e: GitException) {
            throw OpenPgpSigningException(AppModel.realAppContext.getString(R.string.openpgp_ref_changed), e)
        }

        return newHead
    }
}

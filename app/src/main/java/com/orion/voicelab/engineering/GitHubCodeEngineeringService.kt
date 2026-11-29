package com.orion.voicelab.engineering

import com.orion.voicelab.connectors.github.GitHubApiClient
import com.orion.voicelab.connectors.github.GitHubBranchSummary
import com.orion.voicelab.connectors.github.GitHubCommitResult
import com.orion.voicelab.connectors.github.GitHubPullRequestSummary

data class CodeEngineeringSession(
    val grant: CodeEngineeringGrant,
    val baseBranch: String,
    val branch: GitHubBranchSummary
)

data class PreparedCodeChange(
    val task: String,
    val snapshot: CodeWorkspaceSnapshot,
    val proposal: CodeChangeProposal,
    val diffDigest: String,
    val validation: CodeChangeValidation
)

/** Coordinates a user-scoped task to a reviewed GitHub commit. Model output is untrusted. */
class GitHubCodeEngineeringService(
    private val api: GitHubApiClient,
    private val workspace: GitHubCodeWorkspace,
    private val authority: CodeEngineeringSessionAuthority,
    private val generator: CodePatchGenerator
) {
    suspend fun startSession(
        repository: String,
        baseBranch: String,
        workBranch: String,
        task: String,
        userConfirmed: Boolean
    ): Result<CodeEngineeringSession> = runCatchingCancellable {
        require(userConfirmed) { "Confirma la sesión de ingeniería antes de crear la rama." }
        val grant = authority.grant(repository, task, workBranch, userConfirmed = true)
        val branch = try {
            api.createBranch(repository, workBranch, baseBranch).getOrThrow()
        } catch (error: Throwable) {
            authority.revoke(grant.id)
            throw error
        }
        CodeEngineeringSession(grant, baseBranch, branch)
    }

    suspend fun prepare(
        session: CodeEngineeringSession,
        task: String,
        selectedPaths: List<String>
    ): Result<PreparedCodeChange> = runCatchingCancellable {
        require(authority.isTaskAuthorized(session.grant.id, task)) {
            "La tarea no coincide con la autorización de esta sesión."
        }
        val snapshot = workspace.open(session.grant.repository, session.grant.workBranch, selectedPaths).getOrThrow()
        val proposal = generator.generate(task, snapshot, session.baseBranch).getOrThrow()
        val validation = CodeChangeValidator.validate(proposal)
        require(validation.valid) { validation.errors.joinToString(" ") }
        require(proposal.repository == session.grant.repository &&
            proposal.workBranch == session.grant.workBranch) {
            "El modelo ha propuesto cambios fuera de la sesión autorizada."
        }
        require(proposal.baseBranch == session.baseBranch) { "La propuesta usa una rama base distinta de la autorizada." }
        val selected = snapshot.files.associateBy { it.path }
        proposal.changes.filter { it.operation != CodeFileOperation.CREATE }.forEach { change ->
            val original = selected[change.path] ?: error("El archivo ${change.path} no forma parte del workspace inspeccionado.")
            require(original.sha.equals(change.expectedBlobSha, true)) {
                "El SHA de ${change.path} no coincide con el archivo inspeccionado."
            }
        }
        PreparedCodeChange(task, snapshot, proposal, CodeEngineeringSessionAuthority.proposalDigest(proposal), validation)
    }

    suspend fun commitApproved(
        session: CodeEngineeringSession,
        prepared: PreparedCodeChange,
        userConfirmedExactDiff: Boolean,
        reviewedDiffDigest: String
    ): Result<GitHubCommitResult> = runCatchingCancellable {
        require(authority.isTaskAuthorized(session.grant.id, prepared.task)) {
            "La tarea preparada no pertenece a esta sesión."
        }
        require(prepared.snapshot.repository == session.grant.repository &&
            prepared.snapshot.branch == session.grant.workBranch) { "El workspace no pertenece a esta sesión." }
        val approval = authority.approvePatch(
            sessionId = session.grant.id,
            proposal = prepared.proposal,
            expectedHeadSha = prepared.snapshot.headSha,
            reviewedDiffDigest = reviewedDiffDigest,
            userConfirmed = userConfirmedExactDiff
        ).getOrThrow()
        require(authority.consumeApproval(approval, prepared.proposal, prepared.snapshot.headSha)) {
            "La aprobación del diff ha caducado, se ha consumido o no coincide."
        }
        api.commitChanges(prepared.proposal, prepared.snapshot.headSha).getOrThrow()
    }

    suspend fun createDraftPullRequest(
        session: CodeEngineeringSession,
        title: String,
        body: String,
        userConfirmed: Boolean
    ): Result<GitHubPullRequestSummary> = runCatchingCancellable {
        require(userConfirmed) { "La creación del pull request necesita confirmación expresa." }
        require(authority.isActive(session.grant.id)) { "La sesión de ingeniería ha caducado o se ha revocado." }
        val head = api.getBranchHead(session.grant.repository, session.grant.workBranch).getOrThrow()
        require(!head.sha.equals(session.branch.sha, true)) { "La rama no contiene commits nuevos que revisar." }
        api.createPullRequest(
            repository = session.grant.repository,
            title = title.take(256).ifBlank { "Cambios ORION: ${session.grant.workBranch}" },
            body = body.take(20_000),
            head = session.grant.workBranch,
            base = session.baseBranch,
            draft = true
        ).getOrThrow()
    }

    fun revoke(session: CodeEngineeringSession) = authority.revoke(session.grant.id)
}

package com.ronide.ui.viewmodel

import androidx.compose.runtime.Immutable
import com.ronide.data.model.GitHubAccount
import com.ronide.data.model.GitHubGist
import com.ronide.data.model.GitHubIssue
import com.ronide.data.model.GitHubPullRequest
import com.ronide.data.model.GitHubRelease
import com.ronide.data.model.GitHubRemoteCommit
import com.ronide.data.model.GitHubRepoItem
import com.ronide.data.model.GitHubWorkflow
import com.ronide.data.model.GitHubWorkflowJob
import com.ronide.data.model.GitHubWorkflowRun

@Immutable
data class GitHubHubState(
    val accounts: List<GitHubAccount> = emptyList(),
    val activeAccountId: String? = null,
    val myRepos: List<GitHubRepoItem> = emptyList(),
    val remoteBranches: List<String> = emptyList(),
    val selectedCommitBranch: String = "",
    val remoteCommits: List<GitHubRemoteCommit> = emptyList(),
    val remoteCommitsPage: Int = 1,
    val hasMoreRemoteCommits: Boolean = false,
    val isLoadingMoreCommits: Boolean = false,
    val pullRequests: List<GitHubPullRequest> = emptyList(),
    val prFilter: String = "open",
    val workflows: List<GitHubWorkflow> = emptyList(),
    val workflowRuns: List<GitHubWorkflowRun> = emptyList(),
    val activeRunJobs: List<GitHubWorkflowJob> = emptyList(),
    val activeJobLogs: Map<Long, String> = emptyMap(),
    val loadingJobLogIds: Set<Long> = emptySet(),
    val isLoadingRunJobs: Boolean = false,
    val runLogsError: String? = null,
    val issues: List<GitHubIssue> = emptyList(),
    val issueFilter: String = "open",
    val releases: List<GitHubRelease> = emptyList(),
    val gists: List<GitHubGist> = emptyList(),
    val uploadingReleaseId: Long? = null,
    val initialTab: Int = -1,
    val isLoading: Boolean = false,
    val errorMessage: String? = null
) {
    val activeAccount: GitHubAccount?
        get() = accounts.firstOrNull { it.id == activeAccountId } ?: accounts.firstOrNull()
}

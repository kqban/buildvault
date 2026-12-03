package ru.coursework

import org.springframework.stereotype.Service
import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException
import org.springframework.transaction.annotation.Transactional

@Service
class CatalogService(private val repo: CatalogRepository, private val teams:Teams, private val audit:AuditLog) {
    fun projects(query: String? = null): List<GameProject> {
        val q = query.orEmpty().trim()
        if (q.length > 120) throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Поисковый запрос слишком длинный")
        return repo.projects().filter { q.isEmpty() || it.name.contains(q, true) || it.description.contains(q, true) }
    }
    fun project(id: Long):GameProject {teams.requireMember(teams.projectTeam(id));return repo.project(id) ?: missing()}
    fun build(id: Long):GameBuild {teams.requireBuild(id);return repo.build(id) ?: missing()}
    @Transactional fun createProject(x: ProjectTeamInput):GameProject {teams.requireOwner(x.teamId);val project=repo.createProject(x);audit.record(x.teamId,"PROJECT_CREATED",project.name);return project}
    fun builds(id: Long, platform: Platform?, status: BuildStatus?, query: String?) = run {
        project(id)
        repo.builds(id).filter { (platform == null || it.platform == platform) && (status == null || it.status == status) && (query.isNullOrBlank() || it.version.contains(query, true)) }
    }
    @Transactional fun createBuild(id: Long, x: BuildInput): GameBuild { val team=teams.projectTeam(id);teams.requireOwner(team);val build=repo.createBuild(id,x);audit.record(team,"BUILD_CREATED",build.projectName+" · "+build.version);return build }
    @Transactional fun updateStatus(id: Long, status: BuildStatus): GameBuild { val team=teams.buildTeam(id);teams.requireOwner(team);val build=repo.updateStatus(id,status);audit.record(team,"STATUS_CHANGED",build.version+" → "+status.name);return build }
    fun artifacts(id: Long): List<Artifact> { build(id); return repo.artifacts(id) }
    fun artifact(id: Long):Artifact {teams.requireArtifact(id);return repo.artifact(id) ?: missing()}
    private fun missing(): Nothing = throw ResponseStatusException(HttpStatus.NOT_FOUND, "Запись не найдена")
}

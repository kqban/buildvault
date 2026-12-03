package ru.coursework

import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.time.OffsetDateTime

@Repository
class CatalogRepository(private val db: JdbcTemplate, private val teams: Teams) {
    private fun project(r: ResultSet, n: Int) = GameProject(r.getLong("id"), r.getString("name"), r.getString("description"), r.getLong("team_id"), r.getString("team_name"))
    private fun build(r: ResultSet, n: Int) = GameBuild(r.getLong("id"), r.getLong("project_id"), r.getString("version"), Platform.valueOf(r.getString("platform")), Channel.valueOf(r.getString("channel")), BuildStatus.valueOf(r.getString("status")), r.getString("commit_hash"), r.getString("notes"), r.getObject("created_at", OffsetDateTime::class.java), r.getBoolean("is_public"), db.queryForObject("SELECT name FROM game_project WHERE id=?",String::class.java,r.getLong("project_id"))!!, teams.buildTeam(r.getLong("id")), teams.owns(teams.buildTeam(r.getLong("id"))), teams.member(teams.buildTeam(r.getLong("id"))))
    private fun artifact(r: ResultSet, n: Int) = Artifact(r.getLong("id"), r.getLong("build_id"), r.getString("name"), ArtifactType.valueOf(r.getString("type")), r.getLong("size_bytes"), r.getString("sha256"), r.getObject("created_at", OffsetDateTime::class.java))
    fun projects() = db.query("SELECT p.*,t.name AS team_name FROM game_project p JOIN team t ON t.id=p.team_id JOIN team_member m ON m.team_id=p.team_id WHERE m.user_id=? ORDER BY p.id DESC", ::project,teams.userId())
    fun project(id: Long) = db.query("SELECT p.*,t.name AS team_name FROM game_project p JOIN team t ON t.id=p.team_id WHERE p.id=?", ::project, id).firstOrNull()
    fun createProject(x: ProjectTeamInput):GameProject { val id=db.queryForObject("INSERT INTO game_project(name,description,team_id) VALUES (?,?,?) RETURNING id",Long::class.java,x.name.trim(),x.description.trim(),x.teamId)!!;return project(id)!! }
    fun builds(project: Long) = db.query("SELECT * FROM game_build WHERE project_id=? ORDER BY created_at DESC,id DESC", ::build, project)
    fun build(id: Long) = db.query("SELECT * FROM game_build WHERE id=?", ::build, id).firstOrNull()
    fun createBuild(project: Long, x: BuildInput) = db.query("INSERT INTO game_build(project_id,version,platform,channel,status,commit_hash,notes) VALUES (?,?,?,?,'DRAFT',?,?) RETURNING *", ::build, project, x.version.trim(), x.platform.name, x.channel.name, x.commitHash, x.notes.trim()).single()
    fun updateStatus(id: Long, status: BuildStatus) = db.query("UPDATE game_build SET status=? WHERE id=? RETURNING *", ::build, status.name, id).single()
    fun artifacts(build: Long) = db.query("SELECT * FROM artifact WHERE build_id=? ORDER BY id DESC", ::artifact, build)
    fun artifact(id: Long) = db.query("SELECT * FROM artifact WHERE id=?", ::artifact, id).firstOrNull()
    fun storageKey(id: Long): String? = db.queryForList("SELECT storage_key FROM artifact WHERE id=?", String::class.java, id).firstOrNull()
    fun createArtifact(build: Long, name: String, type: ArtifactType, key: String, size: Long, sha: String) = db.query("INSERT INTO artifact(build_id,name,type,storage_key,size_bytes,sha256) VALUES (?,?,?,?,?,?) RETURNING *", ::artifact, build, name, type.name, key, size, sha).single()
    fun lockArtifactKey(id: Long): String? = db.queryForList("SELECT storage_key FROM artifact WHERE id=? FOR UPDATE", String::class.java, id).firstOrNull()
    fun deleteArtifact(id: Long) = db.update("DELETE FROM artifact WHERE id=?", id)

}

package ru.coursework

import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.bind.annotation.*
import org.springframework.web.server.ResponseStatusException
import org.springframework.http.HttpStatus

data class TeamInput(@field:NotBlank @field:Size(max=120) val name:String)
data class MemberInput(@field:NotBlank @field:Size(max=32) val username:String, @field:Size(max=80) val jobTitle:String="")
data class MemberTitle(@field:Size(max=80) val jobTitle:String)
data class ProjectTeamInput(@field:NotBlank @field:Size(max=120) val name:String, @field:Size(max=1000) val description:String="", val teamId:Long)
data class VisibilityInput(@get:com.fasterxml.jackson.annotation.JsonProperty("isPublic") val isPublic:Boolean)

@Service
class Teams(private val db:JdbcTemplate, private val audit:AuditLog) {
 fun username():String = SecurityContextHolder.getContext().authentication.name
 fun userId():Long = db.queryForList("SELECT id FROM app_user WHERE username=?",Long::class.java,username()).firstOrNull() ?: missing()
 fun missing():Nothing = throw ResponseStatusException(HttpStatus.NOT_FOUND,"Запись не найдена")
 fun owns(team:Long):Boolean = db.queryForObject("SELECT EXISTS(SELECT 1 FROM team WHERE id=? AND owner_id=?)",Boolean::class.java,team,userId())==true
 fun member(team:Long):Boolean = db.queryForObject("SELECT EXISTS(SELECT 1 FROM team_member WHERE team_id=? AND user_id=?)",Boolean::class.java,team,userId())==true
 fun requireOwner(team:Long){if(!owns(team)) missing()}
 fun requireMember(team:Long){if(!member(team)) missing()}
 fun projectTeam(id:Long):Long = db.queryForList("SELECT team_id FROM game_project WHERE id=?",Long::class.java,id).firstOrNull() ?: missing()
 fun buildTeam(id:Long):Long = db.queryForList("SELECT p.team_id FROM game_build b JOIN game_project p ON p.id=b.project_id WHERE b.id=?",Long::class.java,id).firstOrNull() ?: missing()
 fun artifactBuild(id:Long):Long = db.queryForList("SELECT build_id FROM artifact WHERE id=?",Long::class.java,id).firstOrNull() ?: missing()
 fun canReadBuild(id:Long):Boolean = db.queryForObject("SELECT EXISTS(SELECT 1 FROM game_build b JOIN game_project p ON p.id=b.project_id WHERE b.id=? AND (b.is_public OR EXISTS(SELECT 1 FROM team_member m WHERE m.team_id=p.team_id AND m.user_id=?)))",Boolean::class.java,id,userId())==true
 fun requireBuild(id:Long){if(!canReadBuild(id)) missing()}
 fun requireArtifact(id:Long){requireBuild(artifactBuild(id))}
 fun requireBuildOwner(id:Long){requireOwner(buildTeam(id))}
 fun list():List<Map<String,Any?>> = db.queryForList("SELECT t.id,t.name,t.owner_id AS \"ownerId\",(t.owner_id=? ) AS \"isOwner\" FROM team t JOIN team_member m ON m.team_id=t.id WHERE m.user_id=? ORDER BY t.id DESC",userId(),userId())
 @Transactional fun create(x:TeamInput):Map<String,Any?> { val id=db.queryForObject("INSERT INTO team(name,owner_id) VALUES (?,?) RETURNING id",Long::class.java,x.name.trim(),userId())!!; db.update("INSERT INTO team_member(team_id,user_id) VALUES (?,?)",id,userId()); audit.record(id,"TEAM_CREATED",x.name.trim()); return mapOf("id" to id,"name" to x.name.trim(),"isOwner" to true) }
 fun users():List<Map<String,Any?>> = db.queryForList("SELECT id,username FROM app_user ORDER BY username")
 fun members(id:Long):List<Map<String,Any?>> {requireMember(id);return db.queryForList("SELECT u.id,u.username,m.job_title AS \"jobTitle\",(t.owner_id=u.id) AS \"isOwner\" FROM team_member m JOIN app_user u ON u.id=m.user_id JOIN team t ON t.id=m.team_id WHERE m.team_id=? ORDER BY u.username",id)}
 @Transactional fun add(id:Long,x:MemberInput){requireOwner(id);if(x.jobTitle.any{it.isISOControl()}) throw ResponseStatusException(HttpStatus.BAD_REQUEST,"Должность должна быть одной строкой"); val username=x.username.trim().lowercase(java.util.Locale.ROOT);val user=db.queryForList("SELECT id FROM app_user WHERE username=?",Long::class.java,username).firstOrNull()?:missing();db.update("INSERT INTO team_member(team_id,user_id,job_title) VALUES (?,?,?)",id,user,x.jobTitle.trim());audit.record(id,"MEMBER_ADDED",username)}
 @Transactional fun title(id:Long,user:Long,x:MemberTitle){requireOwner(id);if(x.jobTitle.any{it.isISOControl()}) throw ResponseStatusException(HttpStatus.BAD_REQUEST,"Должность должна быть одной строкой"); val username=db.queryForList("SELECT u.username FROM team_member m JOIN app_user u ON u.id=m.user_id WHERE m.team_id=? AND m.user_id=?",String::class.java,id,user).firstOrNull()?:missing();if(db.update("UPDATE team_member SET job_title=? WHERE team_id=? AND user_id=?",x.jobTitle.trim(),id,user)==0) missing();audit.record(id,"MEMBER_TITLE_CHANGED",username)}
 @Transactional fun remove(id:Long,user:Long){
  requireOwner(id)
  val owner=db.queryForObject("SELECT owner_id FROM team WHERE id=?",Long::class.java,id)?:missing()
  if(user==owner) throw ResponseStatusException(HttpStatus.BAD_REQUEST,"Создателя команды удалить нельзя")
  val username=db.queryForList("SELECT u.username FROM team_member m JOIN app_user u ON u.id=m.user_id WHERE m.team_id=? AND m.user_id=?",String::class.java,id,user).firstOrNull()?:missing()
  if(db.update("DELETE FROM team_member WHERE team_id=? AND user_id=?",id,user)==0) missing()
  audit.record(id,"MEMBER_REMOVED",username)
 }
 fun events(id:Long):List<Map<String,Any?>> {requireMember(id);return audit.recent(id)}
 @Transactional fun visibility(id:Long,isPublic:Boolean):Map<String,Boolean> {
  val team=buildTeam(id);requireOwner(team)
  val version=db.queryForObject("SELECT version FROM game_build WHERE id=?",String::class.java,id)?:missing()
  if(db.update("UPDATE game_build SET is_public=? WHERE id=? AND is_public<>?",isPublic,id,isPublic)>0)
   audit.record(team,if(isPublic)"BUILD_PUBLISHED" else "BUILD_UNPUBLISHED",version)
  return mapOf("isPublic" to isPublic)
 }
 fun publicFeed():List<Map<String,Any?>> = db.queryForList("SELECT b.id,b.version,b.platform,b.channel,b.status,b.created_at AS \"createdAt\",p.name AS \"projectName\",t.name AS \"teamName\" FROM game_build b JOIN game_project p ON p.id=b.project_id JOIN team t ON t.id=p.team_id WHERE b.is_public ORDER BY b.created_at DESC,b.id DESC")
}
@RestController @RequestMapping("/api")
class TeamsController(private val teams:Teams){
 @GetMapping("/teams") fun list()=teams.list()
 @PostMapping("/teams") @ResponseStatus(HttpStatus.CREATED) fun create(@Valid @RequestBody x:TeamInput)=teams.create(x)
 @GetMapping("/teams/{id}/members") fun members(@PathVariable id:Long)=teams.members(id)
 @GetMapping("/teams/{id}/available-users") fun users(@PathVariable id:Long):List<Map<String,Any?>> {teams.requireOwner(id);return teams.users()}
 @PostMapping("/teams/{id}/members") @ResponseStatus(HttpStatus.NO_CONTENT) fun add(@PathVariable id:Long,@Valid @RequestBody x:MemberInput)=teams.add(id,x)
 @DeleteMapping("/teams/{id}/members/{user}") @ResponseStatus(HttpStatus.NO_CONTENT) fun remove(@PathVariable id:Long,@PathVariable user:Long)=teams.remove(id,user)
 @PatchMapping("/teams/{id}/members/{user}/job-title") @ResponseStatus(HttpStatus.NO_CONTENT) fun title(@PathVariable id:Long,@PathVariable user:Long,@Valid @RequestBody x:MemberTitle)=teams.title(id,user,x)
 @GetMapping("/teams/{id}/events") fun events(@PathVariable id:Long)=teams.events(id)
 @GetMapping("/feed") fun feed()=teams.publicFeed()
 @PatchMapping("/builds/{id}/visibility") fun visibility(@PathVariable id:Long,@RequestBody x:VisibilityInput)=teams.visibility(id,x.isPublic)
}

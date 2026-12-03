package ru.coursework

import jakarta.validation.Valid
import org.springframework.web.bind.annotation.*
import org.springframework.http.*
import org.springframework.core.io.FileSystemResource
import org.springframework.security.core.Authentication
import org.springframework.security.web.csrf.CsrfToken
import org.springframework.web.multipart.MultipartFile
import java.nio.charset.StandardCharsets

@RestController @RequestMapping("/api")
class ApiController(private val catalog: CatalogService, private val storage: ArtifactStorage, private val teams:Teams) {
    @GetMapping("/csrf") fun csrf(token: CsrfToken) = mapOf("token" to token.token, "headerName" to token.headerName, "parameterName" to token.parameterName)
    @GetMapping("/me") fun me(user: Authentication) = mapOf("username" to user.name, "roles" to user.authorities.map { it.authority })
    @GetMapping("/projects") fun projects(@RequestParam(required=false) q: String?) = catalog.projects(q)
    @GetMapping("/projects/{id}/access") fun projectAccess(@PathVariable id:Long):Map<String,Boolean> { val team=teams.projectTeam(id);teams.requireMember(team);return mapOf("canManage" to teams.owns(team)) }
    @GetMapping("/projects/{id}") fun project(@PathVariable id: Long) = catalog.project(id)
    @PostMapping("/projects") @ResponseStatus(HttpStatus.CREATED) fun createProject(@Valid @RequestBody x: ProjectTeamInput) = catalog.createProject(x)
    @GetMapping("/projects/{id}/builds") fun builds(@PathVariable id: Long, @RequestParam(required=false) platform: Platform?, @RequestParam(required=false) status: BuildStatus?, @RequestParam(required=false) q: String?) = catalog.builds(id,platform,status,q)
    @GetMapping("/builds/{id}") fun build(@PathVariable id: Long) = catalog.build(id)
    @PostMapping("/projects/{id}/builds") @ResponseStatus(HttpStatus.CREATED) fun createBuild(@PathVariable id: Long, @Valid @RequestBody x: BuildInput) = catalog.createBuild(id,x)
    @PatchMapping("/builds/{id}/status") fun updateStatus(@PathVariable id: Long, @RequestBody x: StatusInput) = catalog.updateStatus(id,x.status)
    @GetMapping("/builds/{id}/artifacts") fun artifacts(@PathVariable id: Long) = catalog.artifacts(id)
    @PostMapping("/builds/{id}/artifacts", consumes=[MediaType.MULTIPART_FORM_DATA_VALUE]) @ResponseStatus(HttpStatus.CREATED)
    fun upload(@PathVariable id: Long, @RequestParam type: ArtifactType, @RequestParam file: MultipartFile) = run { teams.requireBuildOwner(id); storage.upload(id,type,file) }
    @DeleteMapping("/artifacts/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun deleteArtifact(@PathVariable id: Long) { teams.requireBuildOwner(teams.artifactBuild(id)); storage.delete(id) }
    @GetMapping("/artifacts/{id}/download") fun download(@PathVariable id: Long): ResponseEntity<FileSystemResource> {
        val a = catalog.artifact(id)
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_OCTET_STREAM)
            .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(a.name,StandardCharsets.UTF_8).build().toString())
            .header("X-Content-Type-Options","nosniff").contentLength(a.sizeBytes).body(FileSystemResource(storage.path(id)))
    }
}

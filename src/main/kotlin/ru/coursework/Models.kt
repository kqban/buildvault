package ru.coursework

import jakarta.validation.constraints.*
import java.time.OffsetDateTime

enum class Platform { WINDOWS, LINUX, MACOS, ANDROID, IOS }
enum class Channel { DEV, TEST, RELEASE }
enum class BuildStatus { DRAFT, TESTING, READY, FAILED }
enum class ArtifactType { DISTRIBUTION, SYMBOLS, REPORT, OTHER }
data class GameProject(val id: Long, val name: String, val description: String, val teamId: Long, val teamName: String)
data class GameBuild(val id: Long, val projectId: Long, val version: String, val platform: Platform,
 val channel: Channel, val status: BuildStatus, val commitHash: String, val notes: String, val createdAt: OffsetDateTime, @get:com.fasterxml.jackson.annotation.JsonProperty("isPublic") val isPublic: Boolean, val projectName: String, val teamId: Long, val canManage: Boolean, val isMember: Boolean)
data class Artifact(val id: Long, val buildId: Long, val name: String, val type: ArtifactType,
 val sizeBytes: Long, val sha256: String, val createdAt: OffsetDateTime)
data class ProjectInput(@field:NotBlank @field:Size(max=120) val name: String,
 @field:Size(max=1000) val description: String = "")
data class BuildInput(@field:NotBlank @field:Size(max=80) val version: String, val platform: Platform,
 val channel: Channel, @field:Pattern(regexp="^([a-fA-F0-9]{7,40})?$") val commitHash: String = "",
 @field:Size(max=2000) val notes: String = "")
data class StatusInput(val status: BuildStatus)

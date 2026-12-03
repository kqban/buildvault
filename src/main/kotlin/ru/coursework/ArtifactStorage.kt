package ru.coursework

import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.io.IOException
import org.springframework.web.multipart.MultipartFile
import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.UUID

@Service
class ArtifactStorage(private val repo: CatalogRepository, private val catalog: CatalogService,
 private val teams: Teams, private val audit: AuditLog,
 @Value("\${tracker.storage}") directory: String) {
    private val root = Path.of(directory).toAbsolutePath().normalize().also { Files.createDirectories(it) }
    @Transactional fun upload(buildId: Long, type: ArtifactType, file: MultipartFile): Artifact {
        catalog.build(buildId)
        val name = file.originalFilename?.trim().orEmpty()
        if (file.isEmpty || file.size > 25L*1024*1024 || name.isBlank() || name.length>200 || name.any { it<' ' || it=='/' || it=='\\' } || name=="." || name=="..")
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Нужен непустой файл до 25 МБ с корректным именем")
        val key = UUID.randomUUID().toString()
        val destination = root.resolve(key)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream.use { input -> Files.newOutputStream(destination).use { output ->
                val buffer = ByteArray(8192); var total = 0L
                while (true) { val n = input.read(buffer); if(n<0) break; total+=n
                    if(total>25L*1024*1024) throw ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "Файл больше 25 МБ")
                    digest.update(buffer,0,n); output.write(buffer,0,n)
                }
            } }
            val sha = digest.digest().joinToString("") { "%02x".format(it) }
            val artifact=repo.createArtifact(buildId,name,type,key,Files.size(destination),sha)
            audit.record(teams.buildTeam(buildId),"ARTIFACT_UPLOADED",name)
            return artifact
        } catch(e: Exception) { Files.deleteIfExists(destination); throw e }
    }
    @Transactional
    fun delete(id: Long) {
        val key = repo.lockArtifactKey(id)
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Артефакт не найден")
        val destination = root.resolve(key).normalize()
        if (destination.parent != root) {
            throw ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Некорректный путь к файлу")
        }
        val artifact = repo.artifact(id) ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Артефакт не найден")
        repo.deleteArtifact(id)
        audit.record(teams.buildTeam(artifact.buildId),"ARTIFACT_DELETED",artifact.name)
        try {
            // A missing file still permits cleaning up its catalog entry.
            Files.deleteIfExists(destination)
        } catch (_: IOException) {
            // The runtime exception rolls back the database deletion.
            throw ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Не удалось удалить файл. Запись сохранена; повторите попытку позже")
        }
    }

    fun path(id: Long): Path {
        val key = repo.storageKey(id) ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Артефакт не найден")
        val path = root.resolve(key).normalize()
        if(path.parent!=root || !Files.isRegularFile(path)) throw ResponseStatusException(HttpStatus.NOT_FOUND, "Файл отсутствует в хранилище")
        return path
    }
}

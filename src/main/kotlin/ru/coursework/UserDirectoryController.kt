package ru.coursework

import jakarta.validation.Valid
import jakarta.validation.constraints.Size
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.web.bind.annotation.*
import org.springframework.web.server.ResponseStatusException

data class JobTitleInput(@field:Size(max = 80) val jobTitle: String)

@Service
class UserDirectoryService(private val users: UserRepository) {
    fun directory(query: String?): List<DirectoryUser> {
        val q = query.orEmpty().trim()
        if (q.length > 120) throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Поисковый запрос слишком длинный")
        return users.directory().filter { q.isEmpty() || it.username.contains(q, true) || it.jobTitle.contains(q, true) }
    }

    fun updateJobTitle(id: Long, input: JobTitleInput): DirectoryUser {
        if (input.jobTitle.any { it.isISOControl() }) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Должность должна быть одной строкой")
        }
        return users.updateJobTitle(id, input.jobTitle.trim())
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Пользователь не найден")
    }
}

@RestController
@RequestMapping("/api/users")
class UserDirectoryController(private val directory: UserDirectoryService) {
    @GetMapping
    fun users(@RequestParam(required = false) q: String?) = directory.directory(q)

    @PatchMapping("/{id}/job-title")
    fun updateJobTitle(@PathVariable id: Long, @Valid @RequestBody input: JobTitleInput) = directory.updateJobTitle(id, input)
}

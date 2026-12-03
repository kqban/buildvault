package ru.coursework

import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import org.springframework.dao.DuplicateKeyException
import org.springframework.http.HttpStatus
import org.springframework.security.core.userdetails.User
import org.springframework.security.core.userdetails.UserDetails
import org.springframework.security.core.userdetails.UserDetailsService
import org.springframework.security.core.userdetails.UsernameNotFoundException
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service
import org.springframework.web.server.ResponseStatusException
import java.util.Locale

data class RegistrationInput(
    @field:NotBlank @field:Size(max = 64) val username: String,
    @field:Size(min = 8, max = 64) val password: String,
    @field:NotBlank val passwordConfirmation: String
)

data class RegisteredAccount(val username: String, val role: String = "VIEWER")

@Service
class AccountService(private val users: UserRepository, private val encoder: PasswordEncoder) : UserDetailsService {
    private fun normalize(username: String) = username.trim().lowercase(Locale.ROOT)

    fun ensureAdmin() = users.ensureAdmin(encoder.encode("admin"))

    override fun loadUserByUsername(username: String): UserDetails {
        val account = users.find(normalize(username)) ?: throw UsernameNotFoundException("Пользователь не найден")
        return User.withUsername(account.username).password(account.passwordHash).roles(account.role).build()
    }

    fun register(input: RegistrationInput): RegisteredAccount {
        val username = normalize(input.username)
        if (username == "admin") {
            throw ResponseStatusException(HttpStatus.CONFLICT, "Логин admin закреплён за администратором")
        }
        if (!Regex("^[a-z0-9_][a-z0-9_.-]{2,31}$").matches(username)) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Логин: от 3 до 32 латинских букв, цифр или знаков _ . -; первый символ — буква, цифра или _")
        }
        if (input.password.isBlank() || input.password.toByteArray(Charsets.UTF_8).size > 72) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Пароль должен содержать от 8 до 64 символов и занимать не более 72 байт UTF-8")
        }
        if (input.password != input.passwordConfirmation) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Пароли не совпадают")
        }
        try {
            users.insertViewer(username, encoder.encode(input.password))
        } catch (_: DuplicateKeyException) {
            throw ResponseStatusException(HttpStatus.CONFLICT, "Этот логин уже занят")
        }
        return RegisteredAccount(username)
    }
}

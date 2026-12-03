package ru.coursework

import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.time.OffsetDateTime

data class Account(val username: String, val passwordHash: String, val role: String)

data class DirectoryUser(val id: Long, val username: String, val role: String, val jobTitle: String, val createdAt: OffsetDateTime)

@Repository
class UserRepository(private val db: JdbcTemplate) {
    fun find(username: String): Account? = db.query(
        "SELECT username, password_hash, role FROM app_user WHERE username = ?",
        { row, _ -> Account(row.getString("username"), row.getString("password_hash"), row.getString("role")) },
        username
    ).firstOrNull()

    fun insertViewer(username: String, passwordHash: String) {
        db.update("INSERT INTO app_user(username, password_hash, role) VALUES (?, ?, 'VIEWER')", username, passwordHash)
    }

    fun ensureAdmin(passwordHash: String) {
        db.update("INSERT INTO app_user(username, password_hash, role) VALUES ('admin', ?, 'ADMIN') ON CONFLICT (username) DO NOTHING", passwordHash)
    }
    private fun directoryUser(row: ResultSet, index: Int) = DirectoryUser(
        row.getLong("id"), row.getString("username"), row.getString("role"),
        row.getString("job_title"), row.getObject("created_at", OffsetDateTime::class.java)
    )

    fun directory(): List<DirectoryUser> = db.query(
        "SELECT id, username, role, job_title, created_at FROM app_user ORDER BY username", ::directoryUser)

    fun updateJobTitle(id: Long, jobTitle: String): DirectoryUser? = db.query(
        "UPDATE app_user SET job_title=? WHERE id=? RETURNING id, username, role, job_title, created_at",
        ::directoryUser, jobTitle, id
    ).firstOrNull()

}

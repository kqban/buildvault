package ru.coursework

import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.stereotype.Service

@Service
class AuditLog(private val db: JdbcTemplate) {
    fun record(teamId: Long, action: String, subject: String) {
        val actor = SecurityContextHolder.getContext().authentication.name
        db.update(
            "INSERT INTO audit_event(team_id,actor,action,subject) VALUES (?,?,?,?)",
            teamId, actor, action, subject.take(240)
        )
    }

    fun recent(teamId: Long): List<Map<String, Any?>> = db.queryForList(
        "SELECT id,actor,action,subject,created_at AS \"createdAt\" FROM audit_event WHERE team_id=? ORDER BY created_at DESC,id DESC LIMIT 50",
        teamId
    )
}

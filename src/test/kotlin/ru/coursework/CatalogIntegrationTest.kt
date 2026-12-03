package ru.coursework

import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.*
import org.junit.jupiter.api.Assertions.*
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.mock.web.MockMultipartFile
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.*
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.Executors

@SpringBootTest @AutoConfigureMockMvc
class CatalogIntegrationTest {
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var db: JdbcTemplate
    @Autowired lateinit var json: ObjectMapper
    companion object {
        val storage = Files.createTempDirectory("buildvault-tests-")
        @JvmStatic @DynamicPropertySource fun config(r: DynamicPropertyRegistry) {
            val url = System.getenv("TEST_DB_URL") ?: "jdbc:postgresql://localhost:51849/tracker_test"
            require(url.substringBefore('?').endsWith("_test")) { "Tests require a separate database whose name ends with _test" }
            r.add("spring.datasource.url") { url }
            r.add("spring.datasource.username") { System.getenv("TEST_DB_USER") ?: "tracker" }
            r.add("spring.datasource.password") { System.getenv("TEST_DB_PASSWORD") ?: "" }
            r.add("tracker.storage") { storage.toString() }
        }
        @JvmStatic @AfterAll fun cleanup() { Files.list(storage).use { it.forEach { f -> Files.deleteIfExists(f) } }; Files.deleteIfExists(storage) }
    }
    @BeforeEach fun reset() { db.execute("TRUNCATE artifact,game_build,game_project RESTART IDENTITY CASCADE"); db.execute("DELETE FROM team_member"); db.execute("DELETE FROM team"); db.update("DELETE FROM app_user WHERE username <> 'admin'"); db.update("UPDATE app_user SET job_title='' WHERE username='admin'"); db.execute("INSERT INTO team(id,name,owner_id) SELECT 900000,'Test team',id FROM app_user WHERE username='admin'"); db.execute("INSERT INTO team_member(team_id,user_id) SELECT 900000,id FROM app_user WHERE username='admin'") }
    private fun postJson(path: String, data: String, role: String="ADMIN") = mvc.perform(post(path).with(user(if(role=="ADMIN") "admin" else "reader").roles(role)).with(csrf()).contentType("application/json").content(if(path=="/api/projects" && data.trim().endsWith("}") && !data.contains("\"teamId\"")) data.trim().dropLast(1)+",\"teamId\":900000}" else data))
    private fun project(): Long {
        val r=postJson("/api/projects", "{\"name\":\"Orbital Echo\",\"description\":\"Игра\"}").andExpect(status().isCreated).andReturn()
        val projectId=json.readTree(r.response.contentAsString).get("id").asLong()
        for (name in listOf("reader","viewer")) {
            db.update("INSERT INTO app_user(username,password_hash,role) VALUES (?, 'test', 'VIEWER') ON CONFLICT(username) DO NOTHING",name)
            db.update("INSERT INTO team_member(team_id,user_id) SELECT 900000,id FROM app_user WHERE username=? ON CONFLICT DO NOTHING",name)
        }
        return projectId
    }
    private fun build(): Long {
        val id=project()
        val r=postJson("/api/projects/$id/builds", "{\"version\":\"1.0.0\",\"platform\":\"WINDOWS\",\"channel\":\"DEV\"}").andExpect(status().isCreated).andReturn()
        return json.readTree(r.response.contentAsString).get("id").asLong()
    }
    private fun file(name: String="game.zip", bytes: ByteArray="demo archive".toByteArray()) = MockMultipartFile("file",name,"application/octet-stream",bytes)
    @Test fun `anonymous API is denied`() { mvc.perform(get("/api/projects")).andExpect(status().isUnauthorized) }
    @Test fun `anonymous pages redirect to login`() { mvc.perform(get("/index.html")).andExpect(status().is3xxRedirection) }
    @Test fun `csrf token is public`() { mvc.perform(get("/api/csrf")).andExpect(status().isOk).andExpect(jsonPath("$.token").isNotEmpty) }
    @Test fun `admin login succeeds`() { mvc.perform(post("/login").with(csrf()).param("username","admin").param("password","admin")).andExpect(redirectedUrl("/index.html")) }
    @Test fun `wrong password rejected`() { mvc.perform(post("/login").with(csrf()).param("username","admin").param("password","wrong")).andExpect(redirectedUrl("/login.html?error")) }
    @Test fun `csrf is required for writes`() { mvc.perform(post("/api/projects").with(user("admin").roles("ADMIN")).contentType("application/json").content("{\"name\":\"x\"}")).andExpect(status().isForbidden) }
    @Test fun `viewer cannot create`() { postJson("/api/projects","{\"name\":\"x\"}","VIEWER").andExpect(status().isNotFound) }
    @Test fun `viewer can read catalog`() { project();mvc.perform(get("/api/projects").with(user("viewer").roles("VIEWER"))).andExpect(status().isOk).andExpect(jsonPath("$[0].name").value("Orbital Echo")) }
    @Test fun `blank project rejected`() { postJson("/api/projects","{\"name\":\"  \"}").andExpect(status().isBadRequest) }
    @Test fun `long project name rejected`() { postJson("/api/projects",json.writeValueAsString(mapOf("name" to "x".repeat(121)))).andExpect(status().isBadRequest) }
    @Test fun `duplicate project rejected`() { project();postJson("/api/projects","{\"name\":\"Orbital Echo\"}").andExpect(status().isConflict) }
    @Test fun `unknown project returns 404`() { mvc.perform(get("/api/projects/999/builds").with(user("reader"))).andExpect(status().isNotFound) }
    @Test fun `new build is draft and persisted`() { val b=build();mvc.perform(get("/api/builds/$b").with(user("reader"))).andExpect(status().isOk).andExpect(jsonPath("$.status").value("DRAFT"));assertEquals(1,db.queryForObject("SELECT count(*) FROM game_build",Int::class.java)!!) }
    @Test fun `duplicate version platform channel rejected`() { val b=build();val p=db.queryForObject("SELECT project_id FROM game_build WHERE id=?",Long::class.java,b);postJson("/api/projects/$p/builds","{\"version\":\"1.0.0\",\"platform\":\"WINDOWS\",\"channel\":\"DEV\"}").andExpect(status().isConflict) }
    @Test fun `invalid platform rejected`() { val p=project();postJson("/api/projects/$p/builds","{\"version\":\"1\",\"platform\":\"INVALID\",\"channel\":\"DEV\"}").andExpect(status().isBadRequest) }
    @Test fun `invalid commit rejected`() { val p=project();postJson("/api/projects/$p/builds","{\"version\":\"1\",\"platform\":\"WINDOWS\",\"channel\":\"DEV\",\"commitHash\":\"oops\"}").andExpect(status().isBadRequest) }
    @Test fun `status changes and filters work`() { val b=build();mvc.perform(patch("/api/builds/$b/status").with(user("admin").roles("ADMIN")).with(csrf()).contentType("application/json").content("{\"status\":\"READY\"}")).andExpect(status().isOk).andExpect(jsonPath("$.status").value("READY"));val p=db.queryForObject("SELECT project_id FROM game_build WHERE id=?",Long::class.java,b);mvc.perform(get("/api/projects/$p/builds?platform=LINUX").with(user("reader"))).andExpect(jsonPath("$.length()").value(0));mvc.perform(get("/api/projects/$p/builds?status=READY&q=1.0").with(user("reader"))).andExpect(jsonPath("$.length()").value(1)) }
    @Test fun `viewer cannot change status`() { val b=build();mvc.perform(patch("/api/builds/$b/status").with(user("reader").roles("VIEWER")).with(csrf()).contentType("application/json").content("{\"status\":\"READY\"}")).andExpect(status().isNotFound) }
    @Test fun `upload and download preserve bytes and checksum`() { val b=build();val bytes="example artifact".toByteArray();val r=mvc.perform(multipart("/api/builds/$b/artifacts").file(file(bytes=bytes)).param("type","DISTRIBUTION").with(user("admin").roles("ADMIN")).with(csrf())).andExpect(status().isCreated).andReturn();val a=json.readTree(r.response.contentAsString);assertEquals(MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(""){"%02x".format(it)},a.get("sha256").asText());assertEquals(bytes.size.toLong(),a.get("sizeBytes").asLong());mvc.perform(get("/api/artifacts/${a.get("id").asLong()}/download").with(user("reader").roles("VIEWER"))).andExpect(status().isOk).andExpect(content().bytes(bytes)).andExpect(header().string("X-Content-Type-Options","nosniff")) }
    @Test fun `empty artifact rejected`() { val b=build();mvc.perform(multipart("/api/builds/$b/artifacts").file(file(bytes=byteArrayOf())).param("type","OTHER").with(user("admin").roles("ADMIN")).with(csrf())).andExpect(status().isBadRequest) }
    @Test fun `oversize artifact rejected`() { val b=build();mvc.perform(multipart("/api/builds/$b/artifacts").file(file(bytes=ByteArray(25*1024*1024+1))).param("type","OTHER").with(user("admin").roles("ADMIN")).with(csrf())).andExpect(status().isBadRequest) }
    @Test fun `path traversal filename rejected`() { val b=build();mvc.perform(multipart("/api/builds/$b/artifacts").file(file("../secret.txt")).param("type","OTHER").with(user("admin").roles("ADMIN")).with(csrf())).andExpect(status().isBadRequest) }
    @Test fun `viewer cannot upload`() { val b=build();mvc.perform(multipart("/api/builds/$b/artifacts").file(file()).param("type","OTHER").with(user("reader").roles("VIEWER")).with(csrf())).andExpect(status().isNotFound) }
    @Test fun `duplicate artifact cleans up temporary copy`() { val b=build();val before=Files.list(storage).use { it.count() };repeat(2){i->mvc.perform(multipart("/api/builds/$b/artifacts").file(file()).param("type","OTHER").with(user("admin").roles("ADMIN")).with(csrf())).andExpect(status().`is`(if(i==0)201 else 409))};assertEquals(before+1,Files.list(storage).use { it.count() }) }
    @Test fun `unknown artifact returns 404`() { mvc.perform(get("/api/artifacts/999/download").with(user("reader"))).andExpect(status().isNotFound) }
    @Test fun `concurrent duplicate creation has one winner`() { val pool=Executors.newFixedThreadPool(2);try{val results=pool.invokeAll((1..2).map{java.util.concurrent.Callable { postJson("/api/projects","{\"name\":\"Concurrent\"}").andReturn().response.status }}).map{it.get()}.sorted();assertEquals(listOf(201,409),results);assertEquals(1,db.queryForObject("SELECT count(*) FROM game_project",Int::class.java)!!)}finally{pool.shutdownNow()} }
    private fun registration(username: String = "alice", password: String = "Password-2026!", confirmation: String = password, extra: Map<String, String> = emptyMap()) =
        mvc.perform(post("/api/auth/register").with(csrf()).contentType("application/json").content(json.writeValueAsString(
            mapOf("username" to username, "password" to password, "passwordConfirmation" to confirmation) + extra)))

    @Test fun `registration page is public`() {
        mvc.perform(get("/register.html")).andExpect(status().isOk)
    }
    @Test fun `registration persists a bcrypt hash and returns no password`() {
        val response = registration().andExpect(status().isCreated).andExpect(jsonPath("$.username").value("alice"))
            .andExpect(jsonPath("$.role").value("VIEWER")).andReturn().response.contentAsString
        assertFalse(response.contains("Password-2026!"))
        assertFalse(response.contains("passwordHash"))
        val hash = db.queryForObject("SELECT password_hash FROM app_user WHERE username='alice'", String::class.java)!!
        assertNotEquals("Password-2026!", hash)
        assertTrue(org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder().matches("Password-2026!", hash))
    }
    @Test fun `registered account can log in and is a viewer`() {
        registration("Alice").andExpect(status().isCreated)
        val session = mvc.perform(post("/login").with(csrf()).param("username", "ALICE").param("password", "Password-2026!"))
            .andExpect(redirectedUrl("/index.html")).andReturn().request.getSession(false) as org.springframework.mock.web.MockHttpSession
        mvc.perform(get("/api/me").session(session)).andExpect(status().isOk)
            .andExpect(jsonPath("$.username").value("alice")).andExpect(jsonPath("$.roles[0]").value("ROLE_VIEWER"))
        mvc.perform(post("/api/projects").session(session).with(csrf()).contentType("application/json").content("{\"name\":\"Forbidden\",\"teamId\":900000}"))
            .andExpect(status().isNotFound)
    }
    @Test fun `registration needs csrf`() {
        mvc.perform(post("/api/auth/register").contentType("application/json")
            .content("{\"username\":\"alice\",\"password\":\"Password-2026!\",\"passwordConfirmation\":\"Password-2026!\"}"))
            .andExpect(status().isForbidden)
    }
    @Test fun `admin name cannot be registered in any letter case`() {
        for (name in listOf("admin", "ADMIN", " Admin ")) registration(name).andExpect(status().isConflict)
        assertEquals(1, db.queryForObject("SELECT count(*) FROM app_user WHERE role='ADMIN'", Int::class.java)!!)
    }
    @Test fun `duplicate username ignores letter case`() {
        registration("Alice").andExpect(status().isCreated)
        registration("ALICE").andExpect(status().isConflict)
        assertEquals(1, db.queryForObject("SELECT count(*) FROM app_user WHERE username='alice'", Int::class.java)!!)
    }
    @Test fun `short password rejected`() { registration(password="short").andExpect(status().isBadRequest) }
    @Test fun `password over maximum rejected`() { registration(password="x".repeat(65)).andExpect(status().isBadRequest) }
    @Test fun `blank password rejected`() { registration(password=" ".repeat(10)).andExpect(status().isBadRequest) }
    @Test fun `password confirmation must match`() { registration(confirmation="Something-else!").andExpect(status().isBadRequest) }
    @Test fun `password beyond bcrypt byte limit rejected`() { registration(password="я".repeat(40)).andExpect(status().isBadRequest) }
    @Test fun `invalid and short login names rejected`() {
        for (name in listOf("ab", "alice smith", "алиса", "-alice", "x".repeat(33), "'; DROP TABLE app_user;--")) registration(name).andExpect(status().isBadRequest)
    }
    @Test fun `registration cannot assign administrator role`() {
        registration(extra=mapOf("role" to "ADMIN")).andExpect(status().isCreated).andExpect(jsonPath("$.role").value("VIEWER"))
        assertEquals("VIEWER", db.queryForObject("SELECT role FROM app_user WHERE username='alice'", String::class.java))
    }
    @Test fun `database prevents promoting another account to admin`() {
        registration().andExpect(status().isCreated)
        assertThrows(org.springframework.dao.DataIntegrityViolationException::class.java) {
            db.update("UPDATE app_user SET role='ADMIN' WHERE username='alice'")
        }
        assertEquals("VIEWER", db.queryForObject("SELECT role FROM app_user WHERE username='alice'", String::class.java))
    }
    @Test fun `default viewer is no longer seeded`() {
        assertEquals(0, db.queryForObject("SELECT count(*) FROM app_user WHERE username='viewer'", Int::class.java)!!)
        mvc.perform(post("/login").with(csrf()).param("username","viewer").param("password","Viewer-demo-2026!"))
            .andExpect(redirectedUrl("/login.html?error"))
    }
    @Test fun `former administrator password is no longer valid`() {
        mvc.perform(post("/login").with(csrf()).param("username","admin").param("password","Admin-demo-2026!"))
            .andExpect(redirectedUrl("/login.html?error"))
    }
    @Test fun `concurrent registrations cannot duplicate a username`() {
        val pool=Executors.newFixedThreadPool(2)
        try {
            val results=pool.invokeAll((1..2).map { java.util.concurrent.Callable {
                registration("concurrent_user").andReturn().response.status
            } }).map { it.get() }.sorted()
            assertEquals(listOf(201,409), results)
            assertEquals(1, db.queryForObject("SELECT count(*) FROM app_user WHERE username='concurrent_user'", Int::class.java)!!)
        } finally { pool.shutdownNow() }
    }

    private fun uploadedArtifact(): Triple<Long,Long,java.nio.file.Path> {
        val buildId=build()
        val response=mvc.perform(multipart("/api/builds/$buildId/artifacts").file(file()).param("type","OTHER")
            .with(user("admin").roles("ADMIN")).with(csrf())).andExpect(status().isCreated).andReturn()
        val artifactId=json.readTree(response.response.contentAsString).get("id").asLong()
        val key=db.queryForObject("SELECT storage_key FROM artifact WHERE id=?",String::class.java,artifactId)!!
        return Triple(artifactId,buildId,storage.resolve(key))
    }
    @Test fun `admin deletes artifact bytes and metadata but keeps build`() {
        val (artifactId,buildId,path)=uploadedArtifact()
        assertTrue(Files.exists(path))
        mvc.perform(delete("/api/artifacts/$artifactId").with(user("admin").roles("ADMIN")).with(csrf())).andExpect(status().isNoContent)
        assertFalse(Files.exists(path))
        assertEquals(0,db.queryForObject("SELECT count(*) FROM artifact WHERE id=?",Int::class.java,artifactId)!!)
        mvc.perform(get("/api/builds/$buildId/artifacts").with(user("reader"))).andExpect(status().isOk).andExpect(jsonPath("$.length()").value(0))
        mvc.perform(get("/api/builds/$buildId").with(user("reader"))).andExpect(status().isOk)
        mvc.perform(get("/api/artifacts/$artifactId/download").with(user("reader"))).andExpect(status().isNotFound)
    }
    @Test fun `viewer cannot delete artifact`() {
        val (artifactId,_,path)=uploadedArtifact()
        mvc.perform(delete("/api/artifacts/$artifactId").with(user("viewer").roles("VIEWER")).with(csrf())).andExpect(status().isNotFound)
        assertTrue(Files.exists(path))
        assertEquals(1,db.queryForObject("SELECT count(*) FROM artifact WHERE id=?",Int::class.java,artifactId)!!)
    }
    @Test fun `anonymous cannot delete artifact`() {
        val (artifactId,_,path)=uploadedArtifact()
        mvc.perform(delete("/api/artifacts/$artifactId").with(csrf())).andExpect(status().isUnauthorized)
        assertTrue(Files.exists(path))
    }
    @Test fun `artifact deletion requires csrf`() {
        val (artifactId,_,path)=uploadedArtifact()
        mvc.perform(delete("/api/artifacts/$artifactId").with(user("admin").roles("ADMIN"))).andExpect(status().isForbidden)
        assertTrue(Files.exists(path))
    }
    @Test fun `unknown artifact deletion returns 404`() {
        mvc.perform(delete("/api/artifacts/999999").with(user("admin").roles("ADMIN")).with(csrf())).andExpect(status().isNotFound)
    }
    @Test fun `repeated deletion returns 404`() {
        val (artifactId,_,_)=uploadedArtifact()
        mvc.perform(delete("/api/artifacts/$artifactId").with(user("admin").roles("ADMIN")).with(csrf())).andExpect(status().isNoContent)
        mvc.perform(delete("/api/artifacts/$artifactId").with(user("admin").roles("ADMIN")).with(csrf())).andExpect(status().isNotFound)
    }
    @Test fun `missing file does not prevent deleting its metadata`() {
        val (artifactId,_,path)=uploadedArtifact()
        Files.delete(path)
        mvc.perform(delete("/api/artifacts/$artifactId").with(user("admin").roles("ADMIN")).with(csrf())).andExpect(status().isNoContent)
        assertEquals(0,db.queryForObject("SELECT count(*) FROM artifact WHERE id=?",Int::class.java,artifactId)!!)
    }
    @Test fun `filesystem failure rolls back database deletion`() {
        val (artifactId,_,path)=uploadedArtifact()
        val bytes=Files.readAllBytes(path)
        Files.delete(path);Files.createDirectory(path);Files.writeString(path.resolve("blocker"),"test fixture")
        try {
            mvc.perform(delete("/api/artifacts/$artifactId").with(user("admin").roles("ADMIN")).with(csrf())).andExpect(status().isInternalServerError)
            assertEquals(1,db.queryForObject("SELECT count(*) FROM artifact WHERE id=?",Int::class.java,artifactId)!!)
        } finally {
            Files.deleteIfExists(path.resolve("blocker"));Files.deleteIfExists(path);Files.write(path,bytes)
        }
    }
    @Test fun `concurrent deletion has one success and one not found`() {
        val (artifactId,_,path)=uploadedArtifact()
        val pool=Executors.newFixedThreadPool(2)
        try {
            val results=pool.invokeAll((1..2).map{java.util.concurrent.Callable {
                mvc.perform(delete("/api/artifacts/$artifactId").with(user("admin").roles("ADMIN")).with(csrf())).andReturn().response.status
            }}).map{it.get()}.sorted()
            assertEquals(listOf(204,404),results)
            assertFalse(Files.exists(path))
        } finally {pool.shutdownNow()}
    }

    private fun registeredUserId(name: String="alice"): Long {
        registration(name).andExpect(status().isCreated)
        return db.queryForObject("SELECT id FROM app_user WHERE username=?",Long::class.java,name)!!
    }
    private fun job(id: Long, title: String, role: String="ADMIN") = mvc.perform(
        patch("/api/users/$id/job-title").with(user("actor").roles(role)).with(csrf()).contentType("application/json")
            .content(json.writeValueAsString(mapOf("jobTitle" to title))))

    @Test fun `admin directory lists users without passwords or hashes`() {
        registeredUserId()
        val result=mvc.perform(get("/api/users").with(user("admin").roles("ADMIN"))).andExpect(status().isOk).andReturn()
        val data=json.readTree(result.response.contentAsString)
        assertEquals(2,data.size())
        for (row in data) assertEquals(setOf("id","username","role","jobTitle","createdAt"),row.fieldNames().asSequence().toSet())
        assertEquals(setOf("admin","alice"),data.map{it.get("username").asText()}.toSet())
    }
    @Test fun `guest cannot view user directory`() {
        mvc.perform(get("/api/users")).andExpect(status().isUnauthorized)
    }
    @Test fun `viewer cannot view user directory API`() {
        mvc.perform(get("/api/users").with(user("viewer").roles("VIEWER"))).andExpect(status().isForbidden)
    }
    @Test fun `viewer cannot open users page`() {
        mvc.perform(get("/users.html").with(user("viewer").roles("VIEWER"))).andExpect(status().isForbidden)
    }
    @Test fun `admin assigns job titles to own account and other users`() {
        val alice=registeredUserId()
        val admin=db.queryForObject("SELECT id FROM app_user WHERE username='admin'",Long::class.java)!!
        job(alice,"Тестировщик").andExpect(status().isOk).andExpect(jsonPath("$.jobTitle").value("Тестировщик"))
        job(admin,"Руководитель проекта").andExpect(status().isOk).andExpect(jsonPath("$.jobTitle").value("Руководитель проекта"))
        assertEquals("Тестировщик",db.queryForObject("SELECT job_title FROM app_user WHERE id=?",String::class.java,alice))
    }
    @Test fun `job title trims outer whitespace and can be cleared`() {
        val alice=registeredUserId()
        job(alice,"  Разработчик  ").andExpect(status().isOk).andExpect(jsonPath("$.jobTitle").value("Разработчик"))
        job(alice,"   ").andExpect(status().isOk).andExpect(jsonPath("$.jobTitle").value(""))
    }
    @Test fun `job title beyond maximum rejected`() {
        val alice=registeredUserId();job(alice,"x".repeat(81)).andExpect(status().isBadRequest)
        assertEquals("",db.queryForObject("SELECT job_title FROM app_user WHERE id=?",String::class.java,alice))
    }
    @Test fun `control characters in job title rejected`() {
        val alice=registeredUserId();job(alice,"Тестировщик\nРазработчик").andExpect(status().isBadRequest)
    }
    @Test fun `unknown user job title returns 404`() { job(999999,"Разработчик").andExpect(status().isNotFound) }
    @Test fun `viewer cannot assign a job title`() {
        val alice=registeredUserId();job(alice,"Разработчик","VIEWER").andExpect(status().isForbidden)
        assertEquals("",db.queryForObject("SELECT job_title FROM app_user WHERE id=?",String::class.java,alice))
    }
    @Test fun `job title changes need csrf`() {
        val alice=registeredUserId()
        mvc.perform(patch("/api/users/$alice/job-title").with(user("admin").roles("ADMIN")).contentType("application/json")
            .content("{\"jobTitle\":\"Tester\"}")).andExpect(status().isForbidden)
    }
    @Test fun `job title change cannot change role username or password`() {
        val alice=registeredUserId()
        val originalHash=db.queryForObject("SELECT password_hash FROM app_user WHERE id=?",String::class.java,alice)
        mvc.perform(patch("/api/users/$alice/job-title").with(user("admin").roles("ADMIN")).with(csrf()).contentType("application/json")
            .content("{\"jobTitle\":\"Администратор проекта\",\"role\":\"ADMIN\",\"username\":\"admin\",\"password\":\"new-password\"}"))
            .andExpect(status().isOk).andExpect(jsonPath("$.role").value("VIEWER")).andExpect(jsonPath("$.username").value("alice"))
        assertEquals(originalHash,db.queryForObject("SELECT password_hash FROM app_user WHERE id=?",String::class.java,alice))
        assertEquals(1,db.queryForObject("SELECT count(*) FROM app_user WHERE role='ADMIN'",Int::class.java)!!)
    }
    @Test fun `user directory searches login and job title without letter case`() {
        val alice=registeredUserId();job(alice,"Ведущий тестировщик").andExpect(status().isOk)
        for (q in listOf("ALIC","ТЕСТИРОВЩИК")) mvc.perform(get("/api/users").param("q",q).with(user("admin").roles("ADMIN")))
            .andExpect(status().isOk).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].username").value("alice"))
        mvc.perform(get("/api/users").param("q","unknown person").with(user("admin").roles("ADMIN")))
            .andExpect(status().isOk).andExpect(jsonPath("$.length()").value(0))
    }
    @Test fun `viewer searches project names without letter case`() {
        project();postJson("/api/projects","{\"name\":\"Northstar\"}").andExpect(status().isCreated)
        mvc.perform(get("/api/projects").param("q","ECHO").with(user("viewer").roles("VIEWER")))
            .andExpect(status().isOk).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].name").value("Orbital Echo"))
    }
    @Test fun `project search includes Cyrillic description`() {
        project();postJson("/api/projects",json.writeValueAsString(mapOf("name" to "Northstar","description" to "Снежное путешествие"))).andExpect(status().isCreated)
        mvc.perform(get("/api/projects").param("q","ПУТЕШЕСТВИЕ").with(user("reader")))
            .andExpect(status().isOk).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].name").value("Northstar"))
    }
    @Test fun `blank project search returns all projects`() {
        project();postJson("/api/projects","{\"name\":\"Northstar\"}").andExpect(status().isCreated)
        mvc.perform(get("/api/projects").param("q","   ").with(user("reader"))).andExpect(status().isOk).andExpect(jsonPath("$.length()").value(2))
    }
    @Test fun `unmatched project search returns empty array`() {
        project();mvc.perform(get("/api/projects").param("q","not-a-project").with(user("reader"))).andExpect(status().isOk).andExpect(jsonPath("$.length()").value(0))
    }
    @Test fun `project search treats percent underscore and SQL as literal text`() {
        project();postJson("/api/projects","{\"name\":\"Build_100%\"}").andExpect(status().isCreated)
        for(q in listOf("%","_")) mvc.perform(get("/api/projects").param("q",q).with(user("reader")))
            .andExpect(status().isOk).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].name").value("Build_100%"))
        mvc.perform(get("/api/projects").param("q","'; DROP TABLE game_project;--").with(user("reader")))
            .andExpect(status().isOk).andExpect(jsonPath("$.length()").value(0))
        assertEquals(2,db.queryForObject("SELECT count(*) FROM game_project",Int::class.java)!!)
    }
    @Test fun `overlong search queries are rejected`() {
        mvc.perform(get("/api/projects").param("q","x".repeat(121)).with(user("reader"))).andExpect(status().isBadRequest)
        mvc.perform(get("/api/users").param("q","x".repeat(121)).with(user("admin").roles("ADMIN"))).andExpect(status().isBadRequest)
    }
    @Test fun `registration cannot assign its own job title`() {
        registration(extra=mapOf("jobTitle" to "Руководитель")).andExpect(status().isCreated)
        assertEquals("",db.queryForObject("SELECT job_title FROM app_user WHERE username='alice'",String::class.java))
    }
    @Test fun `missing job title field is rejected`() {
        val alice=registeredUserId()
        mvc.perform(patch("/api/users/$alice/job-title").with(user("admin").roles("ADMIN")).with(csrf())
            .contentType("application/json").content("{}" )).andExpect(status().isBadRequest)
    }

    @Test fun `team privacy publication and revocation`() {
        val alice=registeredUserId("alice")
        val bob=registeredUserId("bob")
        val team=db.queryForObject("INSERT INTO team(name,owner_id) VALUES ('Alpha',?) RETURNING id",Long::class.java,alice)!!
        db.update("INSERT INTO team_member(team_id,user_id) VALUES (?,?)",team,alice)
        val project=db.queryForObject("INSERT INTO game_project(name,description,team_id) VALUES ('Private','',?) RETURNING id",Long::class.java,team)!!
        val build=db.queryForObject("INSERT INTO game_build(project_id,version,platform,channel,status) VALUES (?,'1','WINDOWS','DEV','DRAFT') RETURNING id",Long::class.java,project)!!
        for (u in listOf("bob","admin")) mvc.perform(get("/api/builds/$build").with(user(u))).andExpect(status().isNotFound)
        mvc.perform(patch("/api/builds/$build/visibility").with(user("bob")).with(csrf()).contentType("application/json").content("{\"isPublic\":true}")) .andExpect(status().isNotFound)
        mvc.perform(patch("/api/builds/$build/visibility").with(user("alice")).with(csrf()).contentType("application/json").content("{\"isPublic\":true}")) .andExpect(status().isOk)
        mvc.perform(get("/api/feed").with(user("bob"))).andExpect(status().isOk).andExpect(jsonPath("$[0].id").value(build))
        mvc.perform(get("/api/builds/$build").with(user("bob"))).andExpect(status().isOk).andExpect(jsonPath("$.isPublic").value(true))
        mvc.perform(get("/api/projects/$project").with(user("bob"))).andExpect(status().isNotFound)
        mvc.perform(patch("/api/builds/$build/visibility").with(user("alice")).with(csrf()).contentType("application/json").content("{\"isPublic\":false}")) .andExpect(status().isOk)
        mvc.perform(get("/api/builds/$build").with(user("bob"))).andExpect(status().isNotFound)
        db.update("INSERT INTO team_member(team_id,user_id) VALUES (?,?)",team,bob)
        mvc.perform(get("/api/builds/$build").with(user("bob"))).andExpect(status().isOk)
    }
    @Test fun `ordinary registered user can create team and manage its members`() {
        registeredUserId("alice");registeredUserId("bob")
        val result=mvc.perform(post("/api/teams").with(user("alice")).with(csrf()).contentType("application/json").content("{\"name\":\"Team\"}")) .andExpect(status().isCreated).andReturn()
        val id=json.readTree(result.response.contentAsString).get("id").asLong()
        mvc.perform(post("/api/teams/$id/members").with(user("alice")).with(csrf()).contentType("application/json").content("{\"username\":\"bob\",\"jobTitle\":\"Тестировщик\"}")) .andExpect(status().isNoContent)
        mvc.perform(get("/api/teams/$id/members").with(user("bob"))).andExpect(status().isOk).andExpect(jsonPath("$.length()").value(2))
        mvc.perform(get("/api/teams/$id/available-users").with(user("bob"))).andExpect(status().isNotFound)
        mvc.perform(get("/api/teams/$id/members").with(user("admin").roles("ADMIN"))).andExpect(status().isNotFound)
    }

    @Test fun `removing a member revokes private access and keeps the account`() {
        val alice=registeredUserId("alice")
        val bob=registeredUserId("bob")
        val created=mvc.perform(post("/api/teams").with(user("alice")).with(csrf()).contentType("application/json").content("{\"name\":\"Alpha\"}"))
            .andExpect(status().isCreated).andReturn()
        val team=json.readTree(created.response.contentAsString).get("id").asLong()
        val project=mvc.perform(post("/api/projects").with(user("alice")).with(csrf()).contentType("application/json").content("{\"name\":\"Private\",\"teamId\":$team}"))
            .andExpect(status().isCreated).andExpect(jsonPath("$.teamName").value("Alpha")).andReturn()
        val projectId=json.readTree(project.response.contentAsString).get("id").asLong()
        mvc.perform(post("/api/teams/$team/members").with(user("alice")).with(csrf()).contentType("application/json").content("{\"username\":\"bob\"}"))
            .andExpect(status().isNoContent)
        mvc.perform(get("/api/projects/$projectId").with(user("bob"))).andExpect(status().isOk)
        mvc.perform(delete("/api/teams/$team/members/$bob").with(user("bob")).with(csrf())).andExpect(status().isNotFound)
        mvc.perform(delete("/api/teams/$team/members/$alice").with(user("alice")).with(csrf())).andExpect(status().isBadRequest)
        mvc.perform(delete("/api/teams/$team/members/$bob").with(user("alice"))).andExpect(status().isForbidden)
        mvc.perform(delete("/api/teams/$team/members/$bob").with(user("alice")).with(csrf())).andExpect(status().isNoContent)
        mvc.perform(get("/api/projects/$projectId").with(user("bob"))).andExpect(status().isNotFound)
        mvc.perform(get("/api/teams/$team/events").with(user("bob"))).andExpect(status().isNotFound)
        mvc.perform(get("/api/teams/$team/events").with(user("alice"))).andExpect(status().isOk)
            .andExpect(jsonPath("$[0].action").value("MEMBER_REMOVED")).andExpect(jsonPath("$[0].subject").value("bob"))
        assertEquals(1,db.queryForObject("SELECT count(*) FROM app_user WHERE id=?",Int::class.java,bob)!!)
    }

    @Test fun `team journal records build actions and remains private`() {
        val build=build()
        mvc.perform(patch("/api/builds/$build/status").with(user("admin").roles("ADMIN")).with(csrf()).contentType("application/json").content("{\"status\":\"READY\"}"))
            .andExpect(status().isOk)
        mvc.perform(patch("/api/builds/$build/visibility").with(user("admin").roles("ADMIN")).with(csrf()).contentType("application/json").content("{\"isPublic\":true}"))
            .andExpect(status().isOk)
        val artifact=mvc.perform(multipart("/api/builds/$build/artifacts").file(file()).param("type","DISTRIBUTION").with(user("admin").roles("ADMIN")).with(csrf()))
            .andExpect(status().isCreated).andReturn()
        val artifactId=json.readTree(artifact.response.contentAsString).get("id").asLong()
        mvc.perform(delete("/api/artifacts/$artifactId").with(user("admin").roles("ADMIN")).with(csrf())).andExpect(status().isNoContent)
        val events=mvc.perform(get("/api/teams/900000/events").with(user("admin").roles("ADMIN")))
            .andExpect(status().isOk).andReturn()
        val actions=json.readTree(events.response.contentAsString).map { it.get("action").asText() }.toSet()
        assertTrue(actions.containsAll(setOf("PROJECT_CREATED","BUILD_CREATED","STATUS_CHANGED","BUILD_PUBLISHED","ARTIFACT_UPLOADED","ARTIFACT_DELETED")))
        registeredUserId("outsider")
        mvc.perform(get("/api/teams/900000/events").with(user("outsider"))).andExpect(status().isNotFound)
    }

}


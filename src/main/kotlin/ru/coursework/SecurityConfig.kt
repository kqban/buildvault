package ru.coursework

import org.springframework.boot.ApplicationRunner
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpMethod
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.security.web.SecurityFilterChain

@Configuration
class SecurityConfig {
    @Bean fun passwordEncoder(): PasswordEncoder = BCryptPasswordEncoder()
    @Bean fun initializeAdmin(accounts: AccountService) = ApplicationRunner { accounts.ensureAdmin() }

    @Bean fun security(http: HttpSecurity): SecurityFilterChain {
        http.authorizeHttpRequests {
            it.requestMatchers("/login.html", "/register.html", "/style.css", "/login.js", "/register.js", "/api/csrf", "/error").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/auth/register").permitAll()
                .requestMatchers("/api/users", "/api/users/**", "/users.html").hasRole("ADMIN")
                .requestMatchers(HttpMethod.GET, "/api/**").authenticated()
                .requestMatchers("/api/**").authenticated()
                .anyRequest().authenticated()
        }.formLogin {
            it.loginPage("/login.html").loginProcessingUrl("/login")
                .defaultSuccessUrl("/index.html", true).failureUrl("/login.html?error")
        }.logout { it.logoutSuccessUrl("/login.html") }
        http.exceptionHandling {
            it.authenticationEntryPoint { request, response, _ ->
                if (request.requestURI.removePrefix(request.contextPath).startsWith("/api/")) {
                    response.status = 401
                    response.contentType = "application/json;charset=UTF-8"
                    response.writer.write("{\"message\":\"Войдите в систему\"}")
                } else {
                    response.sendRedirect(request.contextPath + "/login.html")
                }
            }
        }
        return http.build()
    }
}

package ru.coursework

import org.springframework.dao.DataIntegrityViolationException
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.bind.annotation.*
import org.springframework.web.server.ResponseStatusException
import org.springframework.web.multipart.MaxUploadSizeExceededException
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException

@RestControllerAdvice
class ApiErrors {
    private fun error(code: HttpStatus, message: String) = ResponseEntity.status(code).body(mapOf("status" to code.value(), "message" to message))
    @ExceptionHandler(DataIntegrityViolationException::class) fun conflict(e: DataIntegrityViolationException) = error(HttpStatus.CONFLICT,"Такая запись уже существует или нарушает связи данных")
    @ExceptionHandler(MethodArgumentNotValidException::class) fun invalid(e: MethodArgumentNotValidException) = error(HttpStatus.BAD_REQUEST,"Проверьте обязательные поля, длину и формат значений")
    @ExceptionHandler(HttpMessageNotReadableException::class, MethodArgumentTypeMismatchException::class) fun malformed(e: Exception) = error(HttpStatus.BAD_REQUEST,"Некорректный формат данных")
    @ExceptionHandler(MaxUploadSizeExceededException::class) fun large(e: Exception) = error(HttpStatus.PAYLOAD_TOO_LARGE,"Файл превышает лимит 25 МБ")
    @ExceptionHandler(ResponseStatusException::class) fun status(e: ResponseStatusException) = ResponseEntity.status(e.statusCode).body(mapOf("status" to e.statusCode.value(),"message" to (e.reason ?: "Запрос не выполнен")))
}

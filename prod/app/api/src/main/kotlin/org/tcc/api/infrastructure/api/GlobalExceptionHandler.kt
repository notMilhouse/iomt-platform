package org.tcc.api.infrastructure.api

import jakarta.validation.ConstraintViolationException
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.bind.MissingServletRequestParameterException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException
import org.springframework.web.multipart.MaxUploadSizeExceededException
import org.springframework.web.multipart.support.MissingServletRequestPartException
import org.tcc.api.domain.exception.ConflictException
import org.tcc.api.domain.exception.FaceExtractionException
import org.tcc.api.domain.exception.ForbiddenException
import org.tcc.api.domain.exception.InferenceServiceUnavailableException
import org.tcc.api.domain.exception.PayloadTooLargeException
import org.tcc.api.domain.exception.ResourceNotFoundException
import org.tcc.api.domain.exception.UnauthorizedException
import java.net.URI

@RestControllerAdvice
class GlobalExceptionHandler {

    private val logger = LoggerFactory.getLogger(javaClass)

    @ExceptionHandler(MethodArgumentNotValidException::class)
    fun handleValidation(ex: MethodArgumentNotValidException): ProblemDetail {
        val fieldErrors = ex.bindingResult.fieldErrors.associate {
            it.field to (it.defaultMessage ?: "Invalid value")
        }
        return ProblemDetail.forStatusAndDetail(
            HttpStatus.BAD_REQUEST,
            "One or more request fields failed validation."
        ).apply {
            title = "Validation Failed"
            type = URI.create("urn:smartscale:error:validation-failed")
            setProperty("errors", fieldErrors)
        }
    }

    @ExceptionHandler(ConstraintViolationException::class)
    fun handleConstraintViolation(ex: ConstraintViolationException): ProblemDetail {
        val errors = ex.constraintViolations.associate {
            it.propertyPath.toString() to it.message
        }
        return ProblemDetail.forStatusAndDetail(
            HttpStatus.BAD_REQUEST,
            "Request constraint violation."
        ).apply {
            title = "Constraint Violation"
            type = URI.create("urn:smartscale:error:validation-failed")
            setProperty("errors", errors)
        }
    }

    @ExceptionHandler(
        IllegalArgumentException::class,
        HttpMessageNotReadableException::class,
        MethodArgumentTypeMismatchException::class,
        MissingServletRequestPartException::class,
        MissingServletRequestParameterException::class
    )
    fun handleBadRequest(ex: Exception): ProblemDetail {
        val detail = when (ex) {
            is HttpMessageNotReadableException -> "Malformed JSON or incompatible field value in request body."
            is MethodArgumentTypeMismatchException -> "Invalid value for parameter '${ex.name}'."
            else -> ex.message ?: "Invalid request."
        }
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, detail).apply {
            title = "Bad Request"
            type = URI.create("urn:smartscale:error:bad-request")
        }
    }

    @ExceptionHandler(UnauthorizedException::class)
    fun handleUnauthorized(ex: UnauthorizedException): ProblemDetail =
        ProblemDetail.forStatusAndDetail(
            HttpStatus.UNAUTHORIZED,
            ex.message ?: "Authentication required."
        ).apply {
            title = "Unauthorized"
            type = URI.create("urn:smartscale:error:unauthorized")
        }

    @ExceptionHandler(ForbiddenException::class)
    fun handleForbidden(ex: ForbiddenException): ProblemDetail =
        ProblemDetail.forStatusAndDetail(
            HttpStatus.FORBIDDEN,
            ex.message ?: "Access denied."
        ).apply {
            title = "Forbidden"
            type = URI.create("urn:smartscale:error:forbidden")
        }

    @ExceptionHandler(ConflictException::class)
    fun handleConflict(ex: ConflictException): ProblemDetail =
        ProblemDetail.forStatusAndDetail(
            HttpStatus.CONFLICT,
            ex.message ?: "Resource conflict."
        ).apply {
            title = "Conflict"
            type = URI.create("urn:smartscale:error:conflict")
        }

    @ExceptionHandler(ResourceNotFoundException::class)
    fun handleNotFound(ex: ResourceNotFoundException): ProblemDetail =
        ProblemDetail.forStatusAndDetail(
            HttpStatus.NOT_FOUND,
            ex.message ?: "Requested resource was not found."
        ).apply {
            title = "Resource Not Found"
            type = URI.create("urn:smartscale:error:not-found")
        }

    @ExceptionHandler(MaxUploadSizeExceededException::class, PayloadTooLargeException::class)
    fun handlePayloadTooLarge(ex: Exception): ProblemDetail =
        ProblemDetail.forStatusAndDetail(
            HttpStatus.PAYLOAD_TOO_LARGE,
            ex.message ?: "Uploaded file exceeds the maximum allowed size of 10 MB."
        ).apply {
            title = "Payload Too Large"
            type = URI.create("urn:smartscale:error:payload-too-large")
        }

    @ExceptionHandler(FaceExtractionException::class)
    fun handleFaceExtraction(ex: FaceExtractionException): ProblemDetail =
        ProblemDetail.forStatusAndDetail(
            HttpStatus.UNPROCESSABLE_ENTITY,
            ex.message ?: "Unable to extract a valid facial embedding from the uploaded image."
        ).apply {
            title = "Face Extraction Failed"
            type = URI.create("urn:smartscale:error:face-extraction-failed")
            setProperty("errorCode", ex.errorCode)
        }

    @ExceptionHandler(InferenceServiceUnavailableException::class)
    fun handleInferenceUnavailable(ex: InferenceServiceUnavailableException): ProblemDetail =
        ProblemDetail.forStatusAndDetail(
            HttpStatus.SERVICE_UNAVAILABLE,
            ex.message ?: "Face inference service is currently unavailable."
        ).apply {
            title = "Inference Service Unavailable"
            type = URI.create("urn:smartscale:error:inference-unavailable")
        }

    @ExceptionHandler(Exception::class)
    fun handleUnexpected(ex: Exception): ProblemDetail {
        logger.error("Unhandled exception in REST controller", ex)
        return ProblemDetail.forStatusAndDetail(
            HttpStatus.INTERNAL_SERVER_ERROR,
            "An unexpected internal server error occurred."
        ).apply {
            title = "Internal Server Error"
            type = URI.create("urn:smartscale:error:internal-error")
        }
    }
}

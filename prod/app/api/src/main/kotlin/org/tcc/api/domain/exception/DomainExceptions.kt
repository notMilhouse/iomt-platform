package org.tcc.api.domain.exception

class ResourceNotFoundException(message: String) : RuntimeException(message)

class UnauthorizedException(message: String) : RuntimeException(message)

class ForbiddenException(message: String) : RuntimeException(message)

class ConflictException(message: String) : RuntimeException(message)

class FaceExtractionException(
    val errorCode: String,
    message: String
) : RuntimeException(message)

class InferenceServiceUnavailableException(
    message: String,
    cause: Throwable? = null
) : RuntimeException(message, cause)

class PayloadTooLargeException(message: String) : RuntimeException(message)

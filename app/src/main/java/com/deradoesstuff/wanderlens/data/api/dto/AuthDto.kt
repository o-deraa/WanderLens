package com.deradoesstuff.wanderlens.data.api.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Wire contracts for the `/api/v1/auth` endpoints (P10.1).
 *
 * There is no field here for a password hash or a session token hash: the backend never
 * sends one, so the client cannot accidentally store one.
 */

@Serializable
data class RegisterRequestDto(
    @SerialName("email") val email: String,
    @SerialName("password") val password: String,
)

@Serializable
data class LoginRequestDto(
    @SerialName("email") val email: String,
    @SerialName("password") val password: String,
)

@Serializable
data class ChangePasswordRequestDto(
    @SerialName("current_password") val currentPassword: String,
    @SerialName("new_password") val newPassword: String,
)

@Serializable
data class AuthUserDto(
    @SerialName("id") val id: String,
    @SerialName("email") val email: String,
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
)

@Serializable
data class SessionResponseDto(
    @SerialName("token") val token: String,
    @SerialName("token_type") val tokenType: String = "bearer",
    @SerialName("expires_at") val expiresAt: String,
    @SerialName("user") val user: AuthUserDto,
)

@Serializable
data class MessageResponseDto(
    @SerialName("message") val message: String = "",
)

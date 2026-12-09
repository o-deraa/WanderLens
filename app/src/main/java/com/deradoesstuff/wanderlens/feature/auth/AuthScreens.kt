package com.deradoesstuff.wanderlens.feature.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * Sign in, create account and change password (P10.1).
 *
 * One screen file, one form column: the three forms are the same shape, so sharing the
 * field and button composables is less code than three near-copies. No social buttons and
 * no forgot-password link, because neither exists.
 */
@Composable
fun AuthScreen(
    viewModel: AuthViewModel,
    modifier: Modifier = Modifier,
    onContinueAsGuest: () -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    AuthFormScaffold(
        modifier = modifier,
        title = when (state.screen) {
            AuthUiState.Screen.LOGIN -> "Welcome back"
            AuthUiState.Screen.REGISTER -> "Create your account"
            AuthUiState.Screen.CHANGE_PASSWORD -> "Change password"
        },
        subtitle = when (state.screen) {
            AuthUiState.Screen.LOGIN -> "Sign in to reach your trips and AI features."
            AuthUiState.Screen.REGISTER -> "Your trips stay on this device."
            AuthUiState.Screen.CHANGE_PASSWORD ->
                "Changing your password signs out other devices."
        },
        error = state.error,
        notice = state.notice,
    ) {
        when (state.screen) {
            AuthUiState.Screen.LOGIN -> LoginForm(state, viewModel, onContinueAsGuest)
            AuthUiState.Screen.REGISTER -> RegisterForm(state, viewModel)
            AuthUiState.Screen.CHANGE_PASSWORD -> ChangePasswordForm(state, viewModel)
        }
    }
}

@Composable
private fun LoginForm(
    state: AuthUiState,
    viewModel: AuthViewModel,
    onContinueAsGuest: () -> Unit,
) {
    EmailField(state.email, state.emailError, viewModel::setEmail)
    PasswordField(
        label = "Password",
        value = state.password,
        visible = state.passwordVisible,
        onToggleVisibility = viewModel::togglePasswordVisibility,
        onValueChange = viewModel::setPassword,
        imeAction = ImeAction.Done,
        onSubmit = viewModel::login,
    )
    SubmitButton(
        label = "Sign In",
        enabled = state.canSubmitLogin,
        loading = state.isSubmitting,
        onClick = viewModel::login,
    )
    OutlinedButton(
        onClick = viewModel::showRegister,
        enabled = !state.isSubmitting,
        modifier = Modifier.fillMaxWidth(),
    ) { Text("Create Account") }
    TextButton(onClick = onContinueAsGuest, modifier = Modifier.fillMaxWidth()) {
        Text("Continue as Guest")
    }
    Text(
        "Guest mode opens the travel data already on this device and cannot use AI features.",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun RegisterForm(state: AuthUiState, viewModel: AuthViewModel) {
    EmailField(state.email, state.emailError, viewModel::setEmail)
    PasswordField(
        label = "Password",
        supporting = "At least $MIN_PASSWORD_LENGTH characters. Spaces are fine.",
        value = state.password,
        error = state.passwordError,
        visible = state.passwordVisible,
        onToggleVisibility = viewModel::togglePasswordVisibility,
        onValueChange = viewModel::setPassword,
        imeAction = ImeAction.Next,
    )
    PasswordField(
        label = "Confirm password",
        value = state.confirmPassword,
        error = state.confirmError,
        visible = state.passwordVisible,
        onToggleVisibility = viewModel::togglePasswordVisibility,
        onValueChange = viewModel::setConfirmPassword,
        imeAction = ImeAction.Done,
        onSubmit = viewModel::register,
    )
    SubmitButton(
        label = "Create Account",
        enabled = state.canSubmitRegister,
        loading = state.isSubmitting,
        onClick = viewModel::register,
    )
    TextButton(
        onClick = viewModel::showLogin,
        enabled = !state.isSubmitting,
        modifier = Modifier.fillMaxWidth(),
    ) { Text("Back to Sign In") }
}

@Composable
private fun ChangePasswordForm(state: AuthUiState, viewModel: AuthViewModel) {
    PasswordField(
        label = "Current password",
        value = state.currentPassword,
        visible = state.passwordVisible,
        onToggleVisibility = viewModel::togglePasswordVisibility,
        onValueChange = viewModel::setCurrentPassword,
        imeAction = ImeAction.Next,
    )
    PasswordField(
        label = "New password",
        supporting = "At least $MIN_PASSWORD_LENGTH characters.",
        value = state.newPassword,
        visible = state.passwordVisible,
        onToggleVisibility = viewModel::togglePasswordVisibility,
        onValueChange = viewModel::setNewPassword,
        imeAction = ImeAction.Next,
    )
    PasswordField(
        label = "Confirm new password",
        value = state.confirmNewPassword,
        error = if (
            state.confirmNewPassword.isNotEmpty() &&
            state.confirmNewPassword != state.newPassword
        ) {
            "The passwords do not match."
        } else {
            null
        },
        visible = state.passwordVisible,
        onToggleVisibility = viewModel::togglePasswordVisibility,
        onValueChange = viewModel::setConfirmNewPassword,
        imeAction = ImeAction.Done,
        onSubmit = viewModel::changePassword,
    )
    SubmitButton(
        label = "Change Password",
        enabled = state.canSubmitChangePassword,
        loading = state.isSubmitting,
        onClick = viewModel::changePassword,
    )
    TextButton(
        onClick = viewModel::showLogin,
        enabled = !state.isSubmitting,
        modifier = Modifier.fillMaxWidth(),
    ) { Text("Cancel") }
}

// ------------------------------------------------------------------------ shared bits

/**
 * Keyboard-safe, scrollable form container.
 *
 * `imePadding` keeps the submit button above the keyboard; the column scrolls so a small
 * screen with the keyboard open can still reach every field.
 */
@Composable
private fun AuthFormScaffold(
    modifier: Modifier,
    title: String,
    subtitle: String,
    error: String?,
    notice: String?,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(horizontal = 24.dp, vertical = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, style = MaterialTheme.typography.headlineSmall)
        Text(
            subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (error != null) {
            Text(error, color = MaterialTheme.colorScheme.error)
        }
        if (notice != null) {
            Text(notice, color = MaterialTheme.colorScheme.primary)
        }
        content()
    }
}

@Composable
private fun EmailField(value: String, error: String?, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text("Email") },
        singleLine = true,
        isError = error != null,
        supportingText = error?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Email,
            imeAction = ImeAction.Next,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentType = ContentType.EmailAddress },
    )
}

@Composable
private fun PasswordField(
    label: String,
    value: String,
    visible: Boolean,
    onToggleVisibility: () -> Unit,
    onValueChange: (String) -> Unit,
    supporting: String? = null,
    error: String? = null,
    imeAction: ImeAction = ImeAction.Next,
    onSubmit: (() -> Unit)? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        isError = error != null,
        supportingText = (error ?: supporting)?.let { { Text(it) } },
        visualTransformation = if (visible) {
            VisualTransformation.None
        } else {
            PasswordVisualTransformation()
        },
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Password,
            imeAction = imeAction,
        ),
        keyboardActions = androidx.compose.foundation.text.KeyboardActions(
            onDone = { onSubmit?.invoke() },
        ),
        // A text toggle rather than an eye icon: material-icons-core ships no Visibility
        // glyph, and pulling the extended icons library for one icon is not worth it.
        trailingIcon = {
            IconButton(
                onClick = onToggleVisibility,
                modifier = Modifier.semantics {
                    contentDescription = if (visible) "Hide password" else "Show password"
                },
            ) {
                Text(if (visible) "Hide" else "Show", style = MaterialTheme.typography.labelMedium)
            }
        },
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentType = ContentType.Password },
    )
}

@Composable
private fun SubmitButton(
    label: String,
    enabled: Boolean,
    loading: Boolean,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        // Loading disables the button: a duplicate submission cannot be started.
        enabled = enabled && !loading,
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
            )
        } else {
            Text(label)
        }
    }
}

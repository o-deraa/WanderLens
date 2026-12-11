package com.deradoesstuff.wanderlens.feature.auth

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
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
import com.deradoesstuff.wanderlens.core.designsystem.ScoutMascot
import com.deradoesstuff.wanderlens.core.designsystem.ScoutMood

/**
 * Sign in, create account and change password (P10.1), styled as part of the WanderLens
 * monochrome design system rather than as a generic Material form.
 *
 * Visual decisions, all taken from the Figma foundations:
 * * Scout greets the user — the same mascot that fronts onboarding and empty states.
 * * No colour accent: the ink/near-white primary carries the action, so the surface stays
 *   black-and-white and let the map and photos provide colour.
 * * Figtree type ramp and the 12 dp medium shape come from `WanderLensTheme`; nothing here
 *   defines its own typography or radii.
 * * One scrollable column with `imePadding`, so a small screen and the keyboard can
 *   coexist and the submit button stays reachable.
 */
@Composable
fun AuthScreen(
    viewModel: AuthViewModel,
    modifier: Modifier = Modifier,
    onContinueAsGuest: () -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .imePadding()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        AuthHeader(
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
            mood = when (state.screen) {
                AuthUiState.Screen.LOGIN -> ScoutMood.Happy
                AuthUiState.Screen.REGISTER -> ScoutMood.Happy
                AuthUiState.Screen.CHANGE_PASSWORD -> ScoutMood.Thinking
            },
        )

        state.error?.let { AuthBanner(it, isError = true) }
        state.notice?.let { AuthBanner(it, isError = false) }

        when (state.screen) {
            AuthUiState.Screen.LOGIN -> LoginForm(state, viewModel, onContinueAsGuest)
            AuthUiState.Screen.REGISTER -> RegisterForm(state, viewModel)
            AuthUiState.Screen.CHANGE_PASSWORD -> ChangePasswordForm(state, viewModel)
        }
    }
}

// --------------------------------------------------------------------------- sections

@Composable
private fun AuthHeader(title: String, subtitle: String, mood: ScoutMood) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.size(72.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                ScoutMascot(
                    mood = mood,
                    modifier = Modifier.size(64.dp),
                )
            }
        }
        Text(title, style = MaterialTheme.typography.displaySmall)
        Text(
            subtitle,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Feedback line. Monochrome by design: an error is ink plus weight, not a red alarm. */
@Composable
private fun AuthBanner(message: String, isError: Boolean) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            color = if (isError) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.padding(14.dp),
        )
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

    OrDivider()

    // Guest entry is a deliberate second path, not an afterthought: the P9 collection on
    // this device stays reachable without an account.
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

@Composable
private fun OrDivider() {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        HorizontalDivider(
            Modifier.weight(1f),
            color = MaterialTheme.colorScheme.outlineVariant,
        )
        Text(
            "or",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        HorizontalDivider(
            Modifier.weight(1f),
            color = MaterialTheme.colorScheme.outlineVariant,
        )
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
        shape = MaterialTheme.shapes.medium,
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
        shape = MaterialTheme.shapes.medium,
        visualTransformation = if (visible) {
            VisualTransformation.None
        } else {
            PasswordVisualTransformation()
        },
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Password,
            imeAction = imeAction,
        ),
        keyboardActions = KeyboardActions(onDone = { onSubmit?.invoke() }),
        // A text toggle rather than an eye icon: material-icons-core ships no Visibility
        // glyph and pulling the extended icon set for one icon is not worth the dependency.
        trailingIcon = {
            IconButton(
                onClick = onToggleVisibility,
                modifier = Modifier.semantics {
                    contentDescription = if (visible) "Hide password" else "Show password"
                },
            ) {
                Text(
                    if (visible) "Hide" else "Show",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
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
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp),
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.onPrimary,
            )
        } else {
            Text(label, style = MaterialTheme.typography.labelLarge)
        }
    }
}

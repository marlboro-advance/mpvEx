package app.gyrolet.mpvrx.presentation.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActionScope
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import app.gyrolet.mpvrx.ui.theme.AppMotion
import androidx.compose.material3.OutlinedSecureTextField as MaterialOutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField as MaterialOutlinedTextField

internal val LocalAppInputShape = staticCompositionLocalOf<Shape?> { null }

object AppTextFieldDefaults {
  @Composable
  fun colors(): TextFieldColors {
    val colors = MaterialTheme.colorScheme
    return OutlinedTextFieldDefaults.colors(
      focusedContainerColor = lerp(colors.surfaceContainerHigh, colors.primaryContainer, 0.3f),
      unfocusedContainerColor = colors.surfaceContainerHigh,
      disabledContainerColor = colors.onSurface.copy(alpha = 0.04f),
      errorContainerColor = colors.errorContainer.copy(alpha = 0.3f),
      unfocusedBorderColor = colors.outline,
    )
  }
}

@Composable
private fun appInputShape(
  interactionSource: MutableInteractionSource,
  shape: Shape?,
): Shape {
  if (shape != null) return shape
  LocalAppInputShape.current?.let { return it }
  val focused by interactionSource.collectIsFocusedAsState()
  val corner by animateDpAsState(
    targetValue = if (focused) 16.dp else 24.dp,
    animationSpec = if (AppMotion.shouldReduceMotion()) snap() else tween(200),
    label = "input_field_corner",
  )
  return RoundedCornerShape(corner)
}

/**
 * Bridges the legacy hoisted-[String] model onto [TextFieldState], which the state-based text
 * fields now own. Typing flows out through [onValueChange]; a value changed from elsewhere (a
 * reset, a fill, a filter that rewrites the text) is applied to the state with the cursor placed
 * at the end, matching what replacing a controlled field's value did.
 */
@Composable
internal fun rememberTextFieldStateForValue(
  value: String,
  onValueChange: (String) -> Unit,
): TextFieldState {
  val state = rememberTextFieldState(initialText = value)
  val currentValue by rememberUpdatedState(value)
  val currentOnValueChange by rememberUpdatedState(onValueChange)
  LaunchedEffect(state) {
    snapshotFlow { state.text.toString() }.collect { text ->
      if (text != currentValue) currentOnValueChange(text)
    }
  }
  LaunchedEffect(value) {
    if (value != state.text.toString()) state.setTextAndPlaceCursorAtEnd(value)
  }
  return state
}

/** [TextFieldValue] twin of [rememberTextFieldStateForValue], preserving the selection. */
@Composable
internal fun rememberTextFieldStateForValue(
  value: TextFieldValue,
  onValueChange: (TextFieldValue) -> Unit,
): TextFieldState {
  val state =
    rememberTextFieldState(
      initialText = value.text,
      initialSelection = value.selection,
    )
  val currentValue by rememberUpdatedState(value)
  val currentOnValueChange by rememberUpdatedState(onValueChange)
  LaunchedEffect(state) {
    snapshotFlow { state.text.toString() to state.selection }.collect { (text, selection) ->
      val current = currentValue
      if (text != current.text || selection != current.selection) {
        val composition = state.composition
        currentOnValueChange(
          TextFieldValue(
            text = text,
            selection = selection,
            composition = composition?.takeIf { !it.collapsed },
          ),
        )
      }
    }
  }
  LaunchedEffect(value) {
    when {
      value.text != state.text.toString() -> state.setTextAndPlaceCursorAtEnd(value.text)
      value.selection != state.selection -> state.edit { selection = value.selection }
    }
  }
  return state
}

/**
 * Adapts the legacy [KeyboardActions] (one callback per IME action) to the state-based fields'
 * single [KeyboardActionHandler], dispatching on the configured IME action. A callback that calls
 * `defaultKeyboardAction()` runs the field's default action, as before.
 */
@Composable
private fun keyboardActionHandlerFor(
  keyboardActions: KeyboardActions,
  keyboardOptions: KeyboardOptions,
): KeyboardActionHandler =
  remember(keyboardActions, keyboardOptions.imeAction) {
    KeyboardActionHandler { performDefaultAction ->
      val callback =
        when (keyboardOptions.imeAction) {
          ImeAction.Done -> keyboardActions.onDone
          ImeAction.Go -> keyboardActions.onGo
          ImeAction.Next -> keyboardActions.onNext
          ImeAction.Previous -> keyboardActions.onPrevious
          ImeAction.Search -> keyboardActions.onSearch
          ImeAction.Send -> keyboardActions.onSend
          else -> null
        }
      if (callback == null) {
        performDefaultAction()
      } else {
        callback(
          object : KeyboardActionScope {
            override fun defaultKeyboardAction(imeAction: ImeAction) {
              performDefaultAction()
            }
          },
        )
      }
    }
  }

@Composable
fun AppTextField(
  value: String,
  onValueChange: (String) -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  readOnly: Boolean = false,
  textStyle: TextStyle = LocalTextStyle.current,
  label: (@Composable () -> Unit)? = null,
  placeholder: (@Composable () -> Unit)? = null,
  leadingIcon: (@Composable () -> Unit)? = null,
  trailingIcon: (@Composable () -> Unit)? = null,
  prefix: (@Composable () -> Unit)? = null,
  suffix: (@Composable () -> Unit)? = null,
  supportingText: (@Composable () -> Unit)? = null,
  isError: Boolean = false,
  outputTransformation: OutputTransformation? = null,
  keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
  keyboardActions: KeyboardActions = KeyboardActions.Default,
  singleLine: Boolean = false,
  maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
  minLines: Int = 1,
  interactionSource: MutableInteractionSource? = null,
  shape: Shape? = null,
  colors: TextFieldColors = AppTextFieldDefaults.colors(),
) {
  val interactions = interactionSource ?: remember { MutableInteractionSource() }
  MaterialOutlinedTextField(
    state = rememberTextFieldStateForValue(value, onValueChange),
    modifier = modifier,
    enabled = enabled,
    readOnly = readOnly,
    textStyle = textStyle,
    label = label?.let { content -> @Composable { content() } },
    placeholder = placeholder,
    leadingIcon = leadingIcon,
    trailingIcon = trailingIcon,
    prefix = prefix,
    suffix = suffix,
    supportingText = supportingText,
    isError = isError,
    outputTransformation = outputTransformation,
    keyboardOptions = keyboardOptions,
    onKeyboardAction = keyboardActionHandlerFor(keyboardActions, keyboardOptions),
    lineLimits =
      if (singleLine) {
        TextFieldLineLimits.SingleLine
      } else {
        TextFieldLineLimits.MultiLine(minLines, maxLines)
      },
    interactionSource = interactions,
    shape = appInputShape(interactions, shape),
    colors = colors,
  )
}

@Composable
fun AppTextField(
  value: TextFieldValue,
  onValueChange: (TextFieldValue) -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  readOnly: Boolean = false,
  textStyle: TextStyle = LocalTextStyle.current,
  label: (@Composable () -> Unit)? = null,
  placeholder: (@Composable () -> Unit)? = null,
  leadingIcon: (@Composable () -> Unit)? = null,
  trailingIcon: (@Composable () -> Unit)? = null,
  prefix: (@Composable () -> Unit)? = null,
  suffix: (@Composable () -> Unit)? = null,
  supportingText: (@Composable () -> Unit)? = null,
  isError: Boolean = false,
  outputTransformation: OutputTransformation? = null,
  keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
  keyboardActions: KeyboardActions = KeyboardActions.Default,
  singleLine: Boolean = false,
  maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
  minLines: Int = 1,
  interactionSource: MutableInteractionSource? = null,
  shape: Shape? = null,
  colors: TextFieldColors = AppTextFieldDefaults.colors(),
) {
  val interactions = interactionSource ?: remember { MutableInteractionSource() }
  MaterialOutlinedTextField(
    state = rememberTextFieldStateForValue(value, onValueChange),
    modifier = modifier,
    enabled = enabled,
    readOnly = readOnly,
    textStyle = textStyle,
    label = label?.let { content -> @Composable { content() } },
    placeholder = placeholder,
    leadingIcon = leadingIcon,
    trailingIcon = trailingIcon,
    prefix = prefix,
    suffix = suffix,
    supportingText = supportingText,
    isError = isError,
    outputTransformation = outputTransformation,
    keyboardOptions = keyboardOptions,
    onKeyboardAction = keyboardActionHandlerFor(keyboardActions, keyboardOptions),
    lineLimits =
      if (singleLine) {
        TextFieldLineLimits.SingleLine
      } else {
        TextFieldLineLimits.MultiLine(minLines, maxLines)
      },
    interactionSource = interactions,
    shape = appInputShape(interactions, shape),
    colors = colors,
  )
}

/** Masks every character with a bullet, the [OutputTransformation] successor of the old password visual transformation. */
internal object PasswordOutputTransformation : OutputTransformation {
  override fun TextFieldBuffer.transformOutput() {
    val length = this.length
    if (length > 0) replace(0, length, "•".repeat(length))
  }
}

/**
 * Password/credential variant of [AppTextField], backed by the secure text field: the text is
 * obscured according to [textObfuscationMode] (instead of a visual transformation) and copy/cut
 * are disabled while obscured, as secure fields require.
 */
@Composable
fun AppSecureTextField(
  value: String,
  onValueChange: (String) -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  textStyle: TextStyle = LocalTextStyle.current,
  label: (@Composable () -> Unit)? = null,
  placeholder: (@Composable () -> Unit)? = null,
  leadingIcon: (@Composable () -> Unit)? = null,
  trailingIcon: (@Composable () -> Unit)? = null,
  prefix: (@Composable () -> Unit)? = null,
  suffix: (@Composable () -> Unit)? = null,
  supportingText: (@Composable () -> Unit)? = null,
  isError: Boolean = false,
  textObfuscationMode: TextObfuscationMode = TextObfuscationMode.Hidden,
  keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
  keyboardActions: KeyboardActions = KeyboardActions.Default,
  interactionSource: MutableInteractionSource? = null,
  shape: Shape? = null,
  colors: TextFieldColors = AppTextFieldDefaults.colors(),
) {
  val interactions = interactionSource ?: remember { MutableInteractionSource() }
  MaterialOutlinedSecureTextField(
    state = rememberTextFieldStateForValue(value, onValueChange),
    modifier = modifier,
    enabled = enabled,
    textStyle = textStyle,
    label = label?.let { content -> @Composable { content() } },
    placeholder = placeholder,
    leadingIcon = leadingIcon,
    trailingIcon = trailingIcon,
    prefix = prefix,
    suffix = suffix,
    supportingText = supportingText,
    isError = isError,
    textObfuscationMode = textObfuscationMode,
    keyboardOptions = keyboardOptions,
    onKeyboardAction = keyboardActionHandlerFor(keyboardActions, keyboardOptions),
    interactionSource = interactions,
    shape = appInputShape(interactions, shape),
    colors = colors,
  )
}

@Composable
fun AppSecureTextField(
  value: TextFieldValue,
  onValueChange: (TextFieldValue) -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  textStyle: TextStyle = LocalTextStyle.current,
  label: (@Composable () -> Unit)? = null,
  placeholder: (@Composable () -> Unit)? = null,
  leadingIcon: (@Composable () -> Unit)? = null,
  trailingIcon: (@Composable () -> Unit)? = null,
  prefix: (@Composable () -> Unit)? = null,
  suffix: (@Composable () -> Unit)? = null,
  supportingText: (@Composable () -> Unit)? = null,
  isError: Boolean = false,
  textObfuscationMode: TextObfuscationMode = TextObfuscationMode.Hidden,
  keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
  keyboardActions: KeyboardActions = KeyboardActions.Default,
  interactionSource: MutableInteractionSource? = null,
  shape: Shape? = null,
  colors: TextFieldColors = AppTextFieldDefaults.colors(),
) {
  val interactions = interactionSource ?: remember { MutableInteractionSource() }
  MaterialOutlinedSecureTextField(
    state = rememberTextFieldStateForValue(value, onValueChange),
    modifier = modifier,
    enabled = enabled,
    textStyle = textStyle,
    label = label?.let { content -> @Composable { content() } },
    placeholder = placeholder,
    leadingIcon = leadingIcon,
    trailingIcon = trailingIcon,
    prefix = prefix,
    suffix = suffix,
    supportingText = supportingText,
    isError = isError,
    textObfuscationMode = textObfuscationMode,
    keyboardOptions = keyboardOptions,
    onKeyboardAction = keyboardActionHandlerFor(keyboardActions, keyboardOptions),
    interactionSource = interactions,
    shape = appInputShape(interactions, shape),
    colors = colors,
  )
}

/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package app.gyrolet.mpvrx.ui.preferences

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.ui.unit.dp
import app.gyrolet.mpvrx.R
import app.gyrolet.mpvrx.preferences.AiPreferences
import app.gyrolet.mpvrx.preferences.AiProvider
import app.gyrolet.mpvrx.preferences.preference.collectAsState
import app.gyrolet.mpvrx.repository.ai.AiModelInfo
import app.gyrolet.mpvrx.repository.ai.AiService
import app.gyrolet.mpvrx.ui.icons.Icon
import app.gyrolet.mpvrx.ui.icons.Icons
import app.gyrolet.mpvrx.ui.preferences.PreferenceCard
import app.gyrolet.mpvrx.ui.preferences.PreferenceDivider
import app.gyrolet.mpvrx.ui.preferences.PreferenceSectionHeader
import app.gyrolet.mpvrx.ui.preferences.components.SwitchPreference
import app.gyrolet.mpvrx.ui.utils.LocalBackStack
import app.gyrolet.mpvrx.ui.utils.popSafely
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import me.zhanghai.compose.preference.TextFieldPreference
import org.koin.compose.koinInject
import app.gyrolet.mpvrx.presentation.components.AppAlertDialog as AlertDialog
import app.gyrolet.mpvrx.presentation.components.AppDialogTextButton as TextButton
import app.gyrolet.mpvrx.presentation.components.AppSecureTextField
import app.gyrolet.mpvrx.presentation.components.AppTextField as TextField
import app.gyrolet.mpvrx.ui.components.AppToast as Toast
import app.gyrolet.mpvrx.ui.preferences.components.AppListPreference as ListPreference

private val allLanguages =
  mapOf(
    "en" to "English",
    "es" to "Spanish",
    "fr" to "French",
    "de" to "German",
    "it" to "Italian",
    "pt" to "Portuguese",
    "ru" to "Russian",
    "zh" to "Chinese",
    "ja" to "Japanese",
    "ko" to "Korean",
    "ar" to "Arabic",
    "hi" to "Hindi",
    "bn" to "Bengali",
    "vi" to "Vietnamese",
    "te" to "Telugu",
    "ta" to "Tamil",
    "ur" to "Urdu",
    "tr" to "Turkish",
    "pl" to "Polish",
    "uk" to "Ukrainian",
    "nl" to "Dutch",
    "el" to "Greek",
    "hu" to "Hungarian",
    "sv" to "Swedish",
    "cs" to "Czech",
    "ro" to "Romanian",
    "da" to "Danish",
    "fi" to "Finnish",
    "no" to "Norwegian",
    "he" to "Hebrew",
    "id" to "Indonesian",
    "th" to "Thai",
    "ms" to "Malay",
    "fa" to "Persian",
    "sk" to "Slovak",
    "bg" to "Bulgarian",
    "hr" to "Croatian",
    "sr" to "Serbian",
    "sl" to "Slovenian",
    "et" to "Estonian",
    "lv" to "Latvian",
    "lt" to "Lithuanian",
    "af" to "Afrikaans",
    "sw" to "Swahili",
  )

@Serializable
object AiIntegrationScreen : ScrollableSettingsScreen {
  @OptIn(ExperimentalMaterial3Api::class)
  @Composable
  override fun Content() {
    val context = LocalContext.current
    val backstack = LocalBackStack.current
    val preferences = koinInject<AiPreferences>()
    val aiService = koinInject<AiService>()
    val scope = rememberCoroutineScope()

    val enabled by preferences.enabled.collectAsState()
    val provider by preferences.provider.collectAsState()
    val openCodeKey by preferences.openCodeApiKey.collectAsState()
    val groqKey by preferences.groqApiKey.collectAsState()
    val openaiKey by preferences.openaiApiKey.collectAsState()
    val anthropicKey by preferences.anthropicApiKey.collectAsState()
    val openrouterKey by preferences.openrouterApiKey.collectAsState()
    val togetherKey by preferences.togetherApiKey.collectAsState()
    val customOpenAiKey by preferences.customOpenAiApiKey.collectAsState()
    val customOpenAiBaseUrl by preferences.customOpenAiBaseUrl.collectAsState()
    val selectedModel by preferences.selectedModelFor(provider).collectAsState()
    val customPromptEnabled by preferences.customPromptEnabled.collectAsState()
    val customPrompt by preferences.customPrompt.collectAsState()
    val customRenamePrompt by preferences.customRenamePrompt.collectAsState()
    val customSubtitleTranslationPrompt by preferences.customSubtitleTranslationPrompt.collectAsState()
    val customSubtitleFormatPrompt by preferences.customSubtitleFormatPrompt.collectAsState()
    val renameWithAi by preferences.renameWithAi.collectAsState()
    val subtitleFormatWithAi by preferences.subtitleFormatWithAi.collectAsState()
    val subtitleTranslationEnabled by preferences.subtitleTranslationEnabled.collectAsState()
    val subtitleTranslationFirstTime by preferences.subtitleTranslationFirstTime.collectAsState()
    val subtitleGenerationOutputFormat by preferences.subtitleGenerationOutputFormat.collectAsState()
    val autoTranslateLanguages by preferences.autoTranslateLanguages.collectAsState()
    val realtimeSubsEnabled by preferences.realtimeSubsEnabled.collectAsState()

    var models by remember { mutableStateOf<List<AiModelInfo>>(emptyList()) }
    var isLoadingModels by remember { mutableStateOf(false) }
    var isVerifying by remember { mutableStateOf(false) }
    var verifyResult by remember { mutableStateOf<String?>(null) }
    var isVerifyingModel by remember { mutableStateOf(false) }
    var verifyModelResult by remember { mutableStateOf<String?>(null) }
    var showApiKey by remember { mutableStateOf(false) }
    var modelLoadError by remember { mutableStateOf<String?>(null) }
    var showSubtitleTranslationWarning by remember { mutableStateOf(false) }
    var modelLoadRequestId by remember { mutableStateOf(0) }
    var configurationRevision by remember { mutableStateOf(0) }
    var keyVerificationRequestId by remember { mutableStateOf(0) }
    var modelVerificationRequestId by remember { mutableStateOf(0) }

    val json = koinInject<Json>()
    val activeApiKey =
      when (provider) {
        AiProvider.OPENCODE -> openCodeKey
        AiProvider.GROQ -> groqKey
        AiProvider.OPENAI -> openaiKey
        AiProvider.ANTHROPIC -> anthropicKey
        AiProvider.OPENROUTER -> openrouterKey
        AiProvider.TOGETHER -> togetherKey
        AiProvider.CUSTOM_OPENAI -> customOpenAiKey
      }
    val isCustomProvider = provider == AiProvider.CUSTOM_OPENAI
    val providerConfigured = if (isCustomProvider) customOpenAiBaseUrl.isNotBlank() else activeApiKey.isNotBlank()

    fun isCurrentRequest(
      revision: Int,
      requestedProvider: AiProvider,
      requestedBaseUrl: String,
      requestedApiKey: String,
    ): Boolean =
      revision == configurationRevision &&
        preferences.enabled.get() &&
        preferences.provider.get() == requestedProvider &&
        aiService.getApiKey(requestedProvider) == requestedApiKey &&
        (requestedProvider != AiProvider.CUSTOM_OPENAI || preferences.customOpenAiBaseUrl.get() == requestedBaseUrl)

    fun loadModels() {
      val requestedProvider = provider
      val requestedBaseUrl = customOpenAiBaseUrl
      val requestedApiKey = activeApiKey
      val revision = configurationRevision
      val requestId = ++modelLoadRequestId
      scope.launch {
        isLoadingModels = true
        modelLoadError = null
        aiService
          .fetchModelsForProvider(requestedProvider)
          .onSuccess { fetchedModels ->
            if (requestId != modelLoadRequestId ||
              !isCurrentRequest(revision, requestedProvider, requestedBaseUrl, requestedApiKey)
            ) {
              return@onSuccess
            }
            models = fetchedModels
            preferences.availableModelsFor(requestedProvider).set(
              json.encodeToString(
                kotlinx.serialization.builtins.ListSerializer(AiModelInfo.serializer()),
                fetchedModels,
              ),
            )
            val selectedPreference = preferences.selectedModelFor(requestedProvider)
            if (selectedPreference.get().isBlank() ||
              (
                requestedProvider != AiProvider.CUSTOM_OPENAI &&
                  fetchedModels.none {
                    it.id == selectedPreference.get()
                  }
              )
            ) {
              selectedPreference.set(fetchedModels.first().id)
            }
          }.onFailure { e ->
            if (requestId == modelLoadRequestId &&
              isCurrentRequest(revision, requestedProvider, requestedBaseUrl, requestedApiKey)
            ) {
              modelLoadError = e.message ?: context.getString(R.string.generic_unknown_error)
            }
          }
        if (requestId == modelLoadRequestId &&
          isCurrentRequest(revision, requestedProvider, requestedBaseUrl, requestedApiKey)
        ) {
          isLoadingModels = false
        }
      }
    }

    LaunchedEffect(enabled, provider, activeApiKey, if (isCustomProvider) customOpenAiBaseUrl else "") {
      configurationRevision++
      modelLoadRequestId++
      keyVerificationRequestId++
      modelVerificationRequestId++
      isLoadingModels = false
      modelLoadError = null
      models = emptyList()
      isVerifying = false
      isVerifyingModel = false
      verifyResult = null
      verifyModelResult = null
      showApiKey = false
      val stored = preferences.availableModelsFor(provider).get()
      if (stored.isNotBlank() && stored != "[]") {
        try {
          models =
            json.decodeFromString(
              kotlinx.serialization.builtins.ListSerializer(AiModelInfo.serializer()),
              stored,
            )
        } catch (_: SerializationException) {
          modelLoadError = context.getString(R.string.pref_ai_cached_models_invalid)
        }
      }
      if (enabled && providerConfigured) {
        val scheduledRequestId = modelLoadRequestId
        delay(600L)
        if (scheduledRequestId == modelLoadRequestId) loadModels()
      }
    }

    LaunchedEffect(selectedModel) {
      modelVerificationRequestId++
      verifyModelResult = null
      isVerifyingModel = false
    }

    Scaffold(
      topBar = {
        SettingsTopAppBar(
          title =
            androidx.compose.ui.res
              .stringResource(app.gyrolet.mpvrx.R.string.pref_section_ai_title),
          onBack = { backstack.popSafely() },
        )
      },
    ) { padding ->
      ProvideExpressivePreferenceLocals {
        val (settingsListState, settingsHighlight) =
          rememberSettingsSearchList(AiIntegrationScreen, MaterialTheme.colorScheme.primary)
        LazyColumn(
          state = settingsListState,
          contentPadding = settingsContentPadding(),
          modifier =
            Modifier
              .fillMaxSize()
              .padding(padding)
              .then(settingsHighlight),
        ) {
          item {
            PreferenceSectionHeader(
              position = PreferenceSectionPosition.First,
              title = stringResource(R.string.pref_ai_features_section),
              modifier = if (enabled) Modifier.settingsSearchTarget(R.string.pref_section_ai_title) else Modifier,
            )
          }

          item {
            PreferenceCard {
              SwitchPreference(
                modifier = Modifier.settingsSearchTarget(R.string.pref_ai_enabled_title, fallback = !enabled),
                value = enabled,
                onValueChange = { preferences.enabled.set(it) },
                title = {
                  Text(
                    androidx.compose.ui.res
                      .stringResource(app.gyrolet.mpvrx.R.string.pref_ai_enabled_title),
                  )
                },
                summary = {
                  Text(
                    if (enabled) "AI features are active" else "AI features are disabled",
                    color = MaterialTheme.colorScheme.outline,
                  )
                },
              )
            }
          }

          if (enabled) {
            item {
              PreferenceSectionHeader(
                position = PreferenceSectionPosition.Middle,
                title = stringResource(R.string.pref_ai_provider_section),
              )
            }

            item {
              PreferenceCard {
                val providers = AiProvider.values().toList()
                ExpressivePreferenceItem {
                  ListPreference(
                    modifier = Modifier.settingsSearchTarget(R.string.pref_ai_provider_title),
                    value = provider,
                    onValueChange = {
                      preferences.provider.set(it)
                    },
                    values = providers,
                    valueToText = {
                      androidx.compose.ui.text
                        .AnnotatedString(it.displayName)
                    },
                    title = {
                      Text(
                        androidx.compose.ui.res
                          .stringResource(app.gyrolet.mpvrx.R.string.pref_ai_provider_title),
                      )
                    },
                    summary = {
                      Text(provider.displayName, color = MaterialTheme.colorScheme.outline)
                    },
                  )
                }
              }
            }

            val apiKeyInfo =
              @Suppress("REDUNDANT_ELSE_IN_WHEN")
              when (provider) {
                AiProvider.OPENCODE ->
                  ApiKeyInfo(
                    "OpenCode API Key",
                    "Get your key from opencode.ai/auth",
                    "sk-...",
                    openCodeKey,
                    preferences.openCodeApiKey::set,
                  )
                AiProvider.GROQ ->
                  ApiKeyInfo(
                    "Groq API Key",
                    "Get your key from console.groq.com",
                    "gsk_...",
                    groqKey,
                    preferences.groqApiKey::set,
                  )
                AiProvider.OPENAI ->
                  ApiKeyInfo(
                    "OpenAI API Key",
                    "Get your key from platform.openai.com/api-keys",
                    "sk-...",
                    openaiKey,
                    preferences.openaiApiKey::set,
                  )
                AiProvider.ANTHROPIC ->
                  ApiKeyInfo(
                    "Anthropic API Key",
                    "Get your key from console.anthropic.com",
                    "sk-ant-...",
                    anthropicKey,
                    preferences.anthropicApiKey::set,
                  )
                AiProvider.OPENROUTER ->
                  ApiKeyInfo(
                    "OpenRouter API Key",
                    "Get your key from openrouter.ai/keys",
                    "sk-or-...",
                    openrouterKey,
                    preferences.openrouterApiKey::set,
                  )
                AiProvider.TOGETHER ->
                  ApiKeyInfo(
                    "Together API Key",
                    "Get your key from api.together.xyz/settings/api-keys",
                    "...",
                    togetherKey,
                    preferences.togetherApiKey::set,
                  )
                AiProvider.CUSTOM_OPENAI ->
                  ApiKeyInfo(
                    context.getString(R.string.pref_custom_openai_key_title),
                    context.getString(R.string.pref_custom_openai_key_summary),
                    "...",
                    customOpenAiKey,
                    preferences.customOpenAiApiKey::set,
                  )
                else -> null
              }

            if (apiKeyInfo != null) {
              item {
                PreferenceSectionHeader(
                  position = PreferenceSectionPosition.Middle,
                  title = stringResource(R.string.pref_api_config_section),
                  modifier = Modifier.settingsSearchTarget(R.string.search_api_key_config_title),
                )
              }

              item {
                PreferenceCard {
                  if (isCustomProvider) {
                    ExpressivePreferenceItem {
                      TextFieldPreference(
                        modifier = Modifier.settingsSearchTarget(R.string.pref_custom_openai_base_url_title),
                        value = customOpenAiBaseUrl,
                        onValueChange = { value ->
                          if (preferences.customOpenAiBaseUrl.get() != value) {
                            preferences.customOpenAiBaseUrl.set(value)
                            preferences.availableModelsFor(AiProvider.CUSTOM_OPENAI).set("[]")
                            preferences.selectedModelFor(AiProvider.CUSTOM_OPENAI).set("")
                            preferences.lastVerified.set(0L)
                          }
                        },
                        textToValue = { it.trim().trimEnd('/') },
                        title = { Text(stringResource(R.string.pref_custom_openai_base_url_title)) },
                        summary = { Text(stringResource(R.string.pref_custom_openai_base_url_summary)) },
                        textField = { value, onValueChange, _ ->
                          TextField(
                            value = value,
                            onValueChange = onValueChange,
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("https://example.com/v1") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                            singleLine = true,
                          )
                        },
                      )
                    }
                    PreferenceDivider()
                  }
                  ExpressivePreferenceItem {
                    TextFieldPreference(
                      modifier =
                        if (isCustomProvider) {
                          Modifier.settingsSearchTarget(R.string.pref_custom_openai_key_title)
                        } else {
                          Modifier
                        },
                      value = apiKeyInfo.apiKey,
                      onValueChange = apiKeyInfo.onChange,
                      textToValue = { it.trim() },
                      title = { Text(apiKeyInfo.title) },
                      summary = {
                        if (apiKeyInfo.apiKey.isBlank()) {
                          Text(
                            apiKeyInfo.hint,
                            color =
                              if (isCustomProvider) {
                                MaterialTheme.colorScheme.outline
                              } else {
                                MaterialTheme.colorScheme.error
                              },
                          )
                        } else {
                          Text(
                            androidx.compose.ui.res
                              .stringResource(app.gyrolet.mpvrx.R.string.pref_api_key_saved),
                            color = MaterialTheme.colorScheme.outline,
                          )
                        }
                      },
                      textField = { value, onValueChange, _ ->
                        Column {
                          Text(stringResource(R.string.pref_paste_api_key, apiKeyInfo.title))
                          AppSecureTextField(
                            value = value,
                            onValueChange = onValueChange,
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text(apiKeyInfo.placeholder) },
                            textObfuscationMode =
                              if (showApiKey) TextObfuscationMode.Visible else TextObfuscationMode.Hidden,
                          )
                        }
                      },
                    )
                  }

                  PreferenceDivider()

                  Row(
                    modifier =
                      Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                  ) {
                    Button(
                      onClick = { showApiKey = !showApiKey },
                      modifier = Modifier.weight(1f),
                      colors =
                        ButtonDefaults.buttonColors(
                          containerColor = MaterialTheme.colorScheme.secondaryContainer,
                          contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ),
                      shape = MaterialTheme.shapes.extraLarge,
                    ) {
                      Text(
                        if (showApiKey) {
                          stringResource(
                            R.string.pref_hide_key,
                          )
                        } else {
                          stringResource(R.string.pref_show_key)
                        },
                      )
                    }

                    Button(
                      onClick = {
                        val revision = configurationRevision
                        val requestId = ++keyVerificationRequestId
                        val requestedProvider = provider
                        val requestedBaseUrl = customOpenAiBaseUrl
                        val requestedApiKey = activeApiKey
                        scope.launch {
                          isVerifying = true
                          verifyResult = null
                          aiService
                            .verifyKey(requestedProvider)
                            .onSuccess {
                              if (requestId == keyVerificationRequestId &&
                                isCurrentRequest(revision, requestedProvider, requestedBaseUrl, requestedApiKey)
                              ) {
                                verifyResult = it
                                preferences.lastVerified.set(System.currentTimeMillis())
                              }
                            }.onFailure { e ->
                              if (requestId == keyVerificationRequestId &&
                                isCurrentRequest(revision, requestedProvider, requestedBaseUrl, requestedApiKey)
                              ) {
                                verifyResult = "Verification failed: ${e.message}"
                              }
                            }
                          if (requestId == keyVerificationRequestId &&
                            isCurrentRequest(revision, requestedProvider, requestedBaseUrl, requestedApiKey)
                          ) {
                            isVerifying = false
                          }
                        }
                      },
                      modifier = Modifier.weight(1f),
                      enabled = !isVerifying && providerConfigured,
                      colors =
                        ButtonDefaults.buttonColors(
                          containerColor = MaterialTheme.colorScheme.primary,
                        ),
                      shape = MaterialTheme.shapes.extraLarge,
                    ) {
                      if (isVerifying) {
                        CircularProgressIndicator(
                          modifier = Modifier.size(18.dp),
                          strokeWidth = 2.dp,
                          color = MaterialTheme.colorScheme.onPrimary,
                        )
                      } else {
                        Text(
                          stringResource(
                            if (isCustomProvider) {
                              R.string.pref_custom_openai_check_endpoint
                            } else {
                              R.string.pref_verify_key
                            },
                          ),
                        )
                      }
                    }
                  }

                  if (verifyResult != null) {
                    Row(
                      modifier =
                        Modifier
                          .fillMaxWidth()
                          .padding(horizontal = 16.dp, vertical = 4.dp),
                      verticalAlignment = Alignment.CenterVertically,
                    ) {
                      val isSuccess = verifyResult!!.contains("successfully") || verifyResult!!.contains("ready")
                      Icon(
                        imageVector = if (isSuccess) Icons.RoundedFilled.Check else Icons.RoundedFilled.Warning,
                        contentDescription = null,
                        tint = if (isSuccess) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp),
                      )
                      Spacer(modifier = Modifier.size(8.dp))
                      Text(
                        text = verifyResult!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isSuccess) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                      )
                    }
                  }
                }
              }

              item {
                PreferenceSectionHeader(
                  position = PreferenceSectionPosition.Middle,
                  title = stringResource(R.string.pref_model_section),
                  modifier = Modifier.settingsSearchTarget(R.string.search_ai_model_selection_title),
                )
              }

              item {
                PreferenceCard {
                  if (isCustomProvider) {
                    ExpressivePreferenceItem {
                      TextFieldPreference(
                        modifier = Modifier.settingsSearchTarget(R.string.pref_custom_openai_model_title),
                        value = selectedModel,
                        onValueChange = preferences.selectedModelFor(AiProvider.CUSTOM_OPENAI)::set,
                        textToValue = { it.trim() },
                        title = { Text(stringResource(R.string.pref_custom_openai_model_title)) },
                        summary = {
                          Text(
                            if (selectedModel.isNotBlank()) {
                              selectedModel
                            } else {
                              stringResource(R.string.pref_custom_openai_model_summary)
                            },
                            color = MaterialTheme.colorScheme.outline,
                          )
                        },
                        textField = { value, onValueChange, _ ->
                          TextField(
                            value = value,
                            onValueChange = onValueChange,
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                          )
                        },
                      )
                    }
                    PreferenceDivider()
                  }
                  Row(
                    modifier =
                      Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                  ) {
                    Text(
                      text =
                        androidx.compose.ui.res.stringResource(
                          app.gyrolet.mpvrx.R.string.pref_available_models_header,
                        ),
                      style = MaterialTheme.typography.labelLarge,
                      fontWeight = FontWeight.Bold,
                    )
                    Button(
                      onClick = { loadModels() },
                      enabled = !isLoadingModels && providerConfigured,
                      colors =
                        ButtonDefaults.buttonColors(
                          containerColor = MaterialTheme.colorScheme.primary,
                        ),
                      shape = MaterialTheme.shapes.extraLarge,
                    ) {
                      if (isLoadingModels) {
                        CircularProgressIndicator(
                          modifier = Modifier.size(18.dp),
                          strokeWidth = 2.dp,
                          color = MaterialTheme.colorScheme.onPrimary,
                        )
                      } else {
                        Icon(
                          imageVector = Icons.RoundedFilled.Refresh,
                          contentDescription =
                            androidx.compose.ui.res.stringResource(
                              app.gyrolet.mpvrx.R.string.ui_refresh,
                            ),
                          modifier = Modifier.size(18.dp),
                        )
                      }
                      Spacer(modifier = Modifier.size(4.dp))
                      Text(
                        androidx.compose.ui.res
                          .stringResource(app.gyrolet.mpvrx.R.string.pref_fetch_models),
                      )
                    }
                  }

                  if (modelLoadError != null) {
                    Text(
                      text = modelLoadError!!,
                      color = MaterialTheme.colorScheme.error,
                      style = MaterialTheme.typography.bodySmall,
                      modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                  }

                  if (models.isNotEmpty()) {
                    var showModelDialog by remember { mutableStateOf(false) }

                    val modelDisplayNames = models.associate { it.id to it.displayName }

                    Surface(
                      onClick = { showModelDialog = true },
                      shape =
                        if (LocalInsidePreferenceCard.current) {
                          MaterialTheme.shapes.small
                        } else {
                          MaterialTheme.shapes.medium
                        },
                      color =
                        if (LocalInsidePreferenceCard.current) {
                          androidx.compose.ui.graphics.Color.Transparent
                        } else {
                          MaterialTheme.colorScheme.surfaceVariant
                            .copy(
                              alpha = 0.3f,
                            )
                        },
                      modifier =
                        Modifier
                          .fillMaxWidth()
                          .then(
                            if (LocalInsidePreferenceCard.current) {
                              Modifier
                            } else {
                              Modifier.padding(
                                horizontal = 16.dp,
                                vertical = 4.dp,
                              )
                            },
                          ),
                    ) {
                      Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                      ) {
                        Column(modifier = Modifier.weight(1f)) {
                          Text(
                            text =
                              androidx.compose.ui.res.stringResource(
                                app.gyrolet.mpvrx.R.string.pref_model_section,
                              ),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                          )
                          Text(
                            text =
                              if (selectedModel.isNotBlank()) {
                                modelDisplayNames[selectedModel] ?: selectedModel
                              } else {
                                "Tap to select a model"
                              },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.outline,
                          )
                        }
                        if (selectedModel.isNotBlank()) {
                          val isFree = models.firstOrNull { it.id == selectedModel }?.isFree == true
                          if (isFree) {
                            FreeTag()
                            Spacer(modifier = Modifier.width(8.dp))
                          }
                        }
                        Icon(
                          Icons.RoundedFilled.ArrowDropDown,
                          contentDescription = null,
                          tint = MaterialTheme.colorScheme.outline,
                        )
                      }
                    }

                    if (showModelDialog) {
                      ModelSearchDialog(
                        models = models,
                        selectedModelId = selectedModel,
                        onSelect = { preferences.selectedModelFor(provider).set(it) },
                        onDismiss = { showModelDialog = false },
                      )
                    }
                  } else {
                    Text(
                      text =
                        if (isCustomProvider) {
                          stringResource(R.string.pref_custom_openai_model_summary)
                        } else {
                          "Tap 'Fetch Models' to load available models from ${provider.displayName}"
                        },
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.outline,
                      modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                  }

                  PreferenceDivider()

                  Column(
                    modifier =
                      Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                  ) {
                    Text(
                      text =
                        androidx.compose.ui.res.stringResource(
                          app.gyrolet.mpvrx.R.string.pref_verify_model_header,
                        ),
                      style = MaterialTheme.typography.labelLarge,
                      fontWeight = FontWeight.Bold,
                    )

                    Button(
                      onClick = {
                        val revision = configurationRevision
                        val requestId = ++modelVerificationRequestId
                        val requestedProvider = provider
                        val requestedBaseUrl = customOpenAiBaseUrl
                        val requestedApiKey = activeApiKey
                        val requestedModel = selectedModel
                        scope.launch {
                          isVerifyingModel = true
                          verifyModelResult = null
                          aiService
                            .verifyModel(requestedProvider)
                            .onSuccess {
                              if (requestId == modelVerificationRequestId &&
                                isCurrentRequest(revision, requestedProvider, requestedBaseUrl, requestedApiKey) &&
                                preferences.selectedModelFor(requestedProvider).get() == requestedModel
                              ) {
                                verifyModelResult = it
                              }
                            }.onFailure { e ->
                              if (requestId == modelVerificationRequestId &&
                                isCurrentRequest(revision, requestedProvider, requestedBaseUrl, requestedApiKey) &&
                                preferences.selectedModelFor(requestedProvider).get() == requestedModel
                              ) {
                                verifyModelResult = "Error: ${e.message}"
                              }
                            }
                          if (requestId == modelVerificationRequestId &&
                            isCurrentRequest(revision, requestedProvider, requestedBaseUrl, requestedApiKey) &&
                            preferences.selectedModelFor(requestedProvider).get() == requestedModel
                          ) {
                            isVerifyingModel = false
                          }
                        }
                      },
                      modifier = Modifier.fillMaxWidth(),
                      enabled = !isVerifyingModel && providerConfigured && selectedModel.isNotBlank(),
                      colors =
                        ButtonDefaults.buttonColors(
                          containerColor = MaterialTheme.colorScheme.tertiary,
                        ),
                      shape = MaterialTheme.shapes.extraLarge,
                    ) {
                      if (isVerifyingModel) {
                        CircularProgressIndicator(
                          modifier = Modifier.size(18.dp),
                          strokeWidth = 2.dp,
                          color = MaterialTheme.colorScheme.onTertiary,
                        )
                        Spacer(Modifier.width(8.dp))
                      }
                      Text(
                        androidx.compose.ui.res
                          .stringResource(app.gyrolet.mpvrx.R.string.pref_check_model_access),
                      )
                    }

                    if (verifyModelResult != null) {
                      val lines = verifyModelResult!!.split("\n")
                      Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth(),
                      ) {
                        Column(
                          modifier = Modifier.padding(12.dp),
                          verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                          lines.forEach { line ->
                            val isPositive =
                              line.startsWith("Available") ||
                                line.startsWith("Free") ||
                                line.startsWith("API access working")
                            val isWarning =
                              line.startsWith("Quota") ||
                                line.startsWith("Paid") ||
                                line.startsWith("âš ")
                            Row(
                              verticalAlignment = Alignment.CenterVertically,
                              horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                              Icon(
                                imageVector =
                                  when {
                                    isPositive -> Icons.RoundedFilled.Check
                                    isWarning -> Icons.RoundedFilled.Warning
                                    else -> Icons.RoundedFilled.Close
                                  },
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint =
                                  when {
                                    isPositive -> MaterialTheme.colorScheme.primary
                                    isWarning -> MaterialTheme.colorScheme.error
                                    else -> MaterialTheme.colorScheme.error
                                  },
                              )
                              Text(
                                text = line,
                                style = MaterialTheme.typography.bodySmall,
                              )
                            }
                          }
                        }
                      }
                    }
                  }
                }
              }
            }

            item {
              PreferenceSectionHeader(
                position = PreferenceSectionPosition.Middle,
                title = stringResource(R.string.pref_ai_features_subsection),
              )
            }

            item {
              PreferenceCard {
                SwitchPreference(
                  modifier = Modifier.settingsSearchTarget(R.string.pref_ai_rename_title),
                  value = renameWithAi,
                  onValueChange = { preferences.renameWithAi.set(it) },
                  title = {
                    Text(
                      androidx.compose.ui.res
                        .stringResource(app.gyrolet.mpvrx.R.string.pref_ai_rename_title),
                    )
                  },
                  summary = {
                    Text(
                      androidx.compose.ui.res
                        .stringResource(app.gyrolet.mpvrx.R.string.pref_ai_rename_summary),
                      color = MaterialTheme.colorScheme.outline,
                    )
                  },
                )

                PreferenceDivider()

                SwitchPreference(
                  modifier = Modifier.settingsSearchTarget(R.string.pref_ai_search_title),
                  value = subtitleFormatWithAi,
                  onValueChange = { preferences.subtitleFormatWithAi.set(it) },
                  title = {
                    Text(
                      androidx.compose.ui.res
                        .stringResource(app.gyrolet.mpvrx.R.string.pref_ai_search_title),
                    )
                  },
                  summary = {
                    Text(
                      androidx.compose.ui.res
                        .stringResource(app.gyrolet.mpvrx.R.string.pref_ai_search_summary),
                      color = MaterialTheme.colorScheme.outline,
                    )
                  },
                )
              }
            }

            item {
              PreferenceSectionHeader(
                position = PreferenceSectionPosition.Middle,
                title = stringResource(R.string.pref_stt_section),
                modifier = Modifier.settingsSearchTarget(R.string.search_stt_title),
              )
            }

            item {
              PreferenceCard {
                val sttProviders = listOf(AiProvider.GROQ, AiProvider.OPENAI, AiProvider.OPENROUTER)
                val sttProvider by preferences.sttProvider.collectAsState()
                val sttModel by preferences.sttModelFor(sttProvider).collectAsState()

                SwitchPreference(
                  modifier = Modifier.settingsSearchTarget(R.string.pref_stt_title),
                  value = realtimeSubsEnabled,
                  onValueChange = { preferences.realtimeSubsEnabled.set(it) },
                  title = {
                    Text(
                      androidx.compose.ui.res
                        .stringResource(app.gyrolet.mpvrx.R.string.pref_stt_title),
                    )
                  },
                  summary = {
                    Text(
                      androidx.compose.ui.res
                        .stringResource(app.gyrolet.mpvrx.R.string.pref_stt_summary),
                      color = MaterialTheme.colorScheme.outline,
                    )
                  },
                )

                PreferenceDivider()

                ExpressivePreferenceItem {
                  ListPreference(
                    modifier = Modifier.settingsSearchTarget(R.string.pref_stt_output_format_title),
                    value = subtitleGenerationOutputFormat,
                    onValueChange = { preferences.subtitleGenerationOutputFormat.set(it) },
                    values = listOf("srt", "vtt"),
                    valueToText = {
                      androidx.compose.ui.text
                        .AnnotatedString(it.uppercase())
                    },
                    title = {
                      Text(
                        androidx.compose.ui.res
                          .stringResource(app.gyrolet.mpvrx.R.string.pref_stt_output_format_title),
                      )
                    },
                    summary = {
                      Text(
                        subtitleGenerationOutputFormat.uppercase(),
                        color = MaterialTheme.colorScheme.outline,
                      )
                    },
                  )
                }

                PreferenceDivider()

                ExpressivePreferenceItem {
                  ListPreference(
                    modifier = Modifier.settingsSearchTarget(R.string.pref_stt_provider_title),
                    value = sttProvider,
                    onValueChange = preferences.sttProvider::set,
                    values = sttProviders,
                    valueToText = {
                      androidx.compose.ui.text
                        .AnnotatedString(it.displayName)
                    },
                    title = {
                      Text(
                        androidx.compose.ui.res
                          .stringResource(app.gyrolet.mpvrx.R.string.pref_stt_provider_title),
                      )
                    },
                    summary = {
                      Text(
                        androidx.compose.ui.res
                          .stringResource(app.gyrolet.mpvrx.R.string.pref_stt_provider_summary),
                        color = MaterialTheme.colorScheme.outline,
                      )
                    },
                  )
                }

                PreferenceDivider()

                SttModelSelector(
                  sttProvider = sttProvider,
                  sttModel = sttModel,
                  apiKey =
                    when (sttProvider) {
                      AiProvider.GROQ -> groqKey
                      AiProvider.OPENAI -> openaiKey
                      AiProvider.OPENROUTER -> openrouterKey
                      else -> ""
                    },
                  onSelectModel = { preferences.sttModelFor(sttProvider).set(it) },
                )

                PreferenceDivider()

                val sttLanguage by preferences.sttLanguage.collectAsState()
                ExpressivePreferenceItem {
                  ListPreference(
                    modifier = Modifier.settingsSearchTarget(R.string.pref_audio_language_title),
                    value = sttLanguage,
                    onValueChange = { preferences.sttLanguage.set(it) },
                    values =
                      listOf(
                        "",
                        "en",
                        "es",
                        "fr",
                        "de",
                        "hi",
                        "ja",
                        "zh",
                        "ko",
                        "pt",
                        "ru",
                        "ar",
                        "it",
                        "nl",
                        "pl",
                        "tr",
                        "vi",
                        "th",
                      ),
                    valueToText = { lang ->
                      androidx.compose.ui.text.AnnotatedString(
                        when (lang) {
                          "" -> "Auto-detect"
                          "en" -> "English"
                          "es" -> "Spanish"
                          "fr" -> "French"
                          "de" -> "German"
                          "hi" -> "Hindi"
                          "ja" -> "Japanese"
                          "zh" -> "Chinese"
                          "ko" -> "Korean"
                          "pt" -> "Portuguese"
                          "ru" -> "Russian"
                          "ar" -> "Arabic"
                          "it" -> "Italian"
                          "nl" -> "Dutch"
                          "pl" -> "Polish"
                          "tr" -> "Turkish"
                          "vi" -> "Vietnamese"
                          "th" -> "Thai"
                          else -> lang
                        },
                      )
                    },
                    title = {
                      Text(
                        androidx.compose.ui.res
                          .stringResource(app.gyrolet.mpvrx.R.string.pref_audio_language_title),
                      )
                    },
                    summary = {
                      Text(
                        if (sttLanguage.isBlank()) "Auto-detect speech language" else sttLanguage.uppercase(),
                        color = MaterialTheme.colorScheme.outline,
                      )
                    },
                  )
                }
              }
            }

            item {
              PreferenceSectionHeader(
                position = PreferenceSectionPosition.Middle,
                title = stringResource(R.string.pref_translation_section),
                modifier = Modifier.settingsSearchTarget(R.string.pref_translation_section),
              )
            }

            item {
              PreferenceCard {
                SwitchPreference(
                  modifier = Modifier.settingsSearchTarget(R.string.pref_enable_translation_title),
                  value = subtitleTranslationEnabled,
                  onValueChange = { enabled ->
                    preferences.subtitleTranslationEnabled.set(enabled)
                    if (enabled && subtitleTranslationFirstTime) {
                      showSubtitleTranslationWarning = true
                    }
                  },
                  title = {
                    Text(
                      androidx.compose.ui.res
                        .stringResource(app.gyrolet.mpvrx.R.string.pref_enable_translation_title),
                    )
                  },
                  summary = {
                    Text(
                      androidx.compose.ui.res.stringResource(
                        app.gyrolet.mpvrx.R.string.pref_enable_translation_summary,
                      ),
                      color = MaterialTheme.colorScheme.outline,
                    )
                  },
                )

                PreferenceDivider()

                AutoTranslateLanguageConfig(
                  languages = autoTranslateLanguages,
                  onLanguagesChange = { preferences.autoTranslateLanguages.set(it) },
                )
              }
            }

            item {
              PreferenceSectionHeader(
                position = PreferenceSectionPosition.Last,
                title = stringResource(R.string.pref_custom_prompt_section),
                modifier = Modifier.settingsSearchTarget(R.string.search_custom_ai_prompts_title),
              )
            }

            item {
              PreferenceCard {
                SwitchPreference(
                  modifier = Modifier.settingsSearchTarget(R.string.pref_override_instructions_title),
                  value = customPromptEnabled,
                  onValueChange = { preferences.customPromptEnabled.set(it) },
                  title = {
                    Text(
                      androidx.compose.ui.res
                        .stringResource(app.gyrolet.mpvrx.R.string.pref_override_instructions_title),
                    )
                  },
                  summary = {
                    Text(
                      if (customPromptEnabled) {
                        "Custom prompt will be used instead of built-in instructions"
                      } else {
                        "Built-in AI instructions will be used"
                      },
                      color = MaterialTheme.colorScheme.outline,
                    )
                  },
                )

                if (customPromptEnabled) {
                  PreferenceDivider()

                  Column(
                    modifier =
                      Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                  ) {
                    Text(
                      text =
                        androidx.compose.ui.res.stringResource(
                          app.gyrolet.mpvrx.R.string.pref_custom_prompts_header,
                        ),
                      style = MaterialTheme.typography.labelLarge,
                      fontWeight = FontWeight.Bold,
                    )

                    Text(
                      text =
                        androidx.compose.ui.res.stringResource(
                          app.gyrolet.mpvrx.R.string.pref_custom_prompts_description,
                        ),
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.outline,
                    )

                    TextField(
                      value = customRenamePrompt,
                      onValueChange = { preferences.customRenamePrompt.set(it) },
                      modifier =
                        Modifier
                          .fillMaxWidth()
                          .height(140.dp),
                      label = {
                        Text(
                          androidx.compose.ui.res.stringResource(
                            app.gyrolet.mpvrx.R.string.pref_custom_rename_prompt_label,
                          ),
                        )
                      },
                      placeholder = {
                        Text(
                          androidx.compose.ui.res.stringResource(
                            app.gyrolet.mpvrx.R.string.ui_instructions_for_ai_file_renaming,
                          ),
                        )
                      },
                      maxLines = 6,
                    )

                    TextField(
                      value = customSubtitleTranslationPrompt,
                      onValueChange = { preferences.customSubtitleTranslationPrompt.set(it) },
                      modifier =
                        Modifier
                          .fillMaxWidth()
                          .height(140.dp),
                      label = {
                        Text(
                          androidx.compose.ui.res.stringResource(
                            app.gyrolet.mpvrx.R.string.pref_custom_translation_prompt_label,
                          ),
                        )
                      },
                      placeholder = {
                        Text(
                          androidx.compose.ui.res.stringResource(
                            app.gyrolet.mpvrx.R.string.ui_instructions_for_ai_subtitle_translation,
                          ),
                        )
                      },
                      maxLines = 6,
                    )

                    TextField(
                      value = customSubtitleFormatPrompt,
                      onValueChange = { preferences.customSubtitleFormatPrompt.set(it) },
                      modifier =
                        Modifier
                          .fillMaxWidth()
                          .height(140.dp),
                      label = {
                        Text(
                          androidx.compose.ui.res.stringResource(
                            app.gyrolet.mpvrx.R.string.pref_custom_format_prompt_label,
                          ),
                        )
                      },
                      placeholder = {
                        Text(
                          androidx.compose.ui.res.stringResource(
                            app.gyrolet.mpvrx.R.string.ui_instructions_for_formatting_subtitle_search_queries,
                          ),
                        )
                      },
                      maxLines = 6,
                    )

                    if (customPrompt.isNotBlank()) {
                      Text(
                        text =
                          androidx.compose.ui.res.stringResource(
                            app.gyrolet.mpvrx.R.string.pref_legacy_prompt_info,
                          ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline,
                      )
                    }
                  }
                }
              }
            }
          }
        }
      }

      if (showSubtitleTranslationWarning) {
        AlertDialog(
          onDismissRequest = {
            showSubtitleTranslationWarning = false
            preferences.subtitleTranslationFirstTime.set(false)
          },
          title = {
            Text(
              androidx.compose.ui.res
                .stringResource(app.gyrolet.mpvrx.R.string.pref_translation_section),
            )
          },
          text = {
            Text(
              androidx.compose.ui.res.stringResource(
                app.gyrolet.mpvrx.R.string.ui_subtitle_translation_can_be_a_bit_messy,
              ) +
                "For best results, use better models and don't rant that subs aren't working properly.",
            )
          },
          confirmButton = {
            TextButton(onClick = {
              showSubtitleTranslationWarning = false
              preferences.subtitleTranslationFirstTime.set(false)
            }) {
              Text(
                androidx.compose.ui.res
                  .stringResource(app.gyrolet.mpvrx.R.string.got_it),
              )
            }
          },
        )
      }
    }
  }

  private data class ApiKeyInfo(
    val title: String,
    val hint: String,
    val placeholder: String,
    val apiKey: String,
    val onChange: (String) -> Unit,
  )

  @Composable
  private fun SttModelSelector(
    sttProvider: AiProvider,
    sttModel: String,
    apiKey: String,
    onSelectModel: (String) -> Unit,
  ) {
    val aiService = koinInject<AiService>()
    val preferences = koinInject<AiPreferences>()
    val json = koinInject<Json>()
    val context = LocalContext.current
    var showDialog by remember { mutableStateOf(false) }
    var sttModels by remember { mutableStateOf<List<AiModelInfo>>(emptyList()) }
    var isLoadingStt by remember { mutableStateOf(false) }
    var requestId by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()

    fun cachedModels(): List<AiModelInfo> =
      runCatching {
        json.decodeFromString(
          kotlinx.serialization.builtins.ListSerializer(AiModelInfo.serializer()),
          preferences.sttAvailableModelsFor(sttProvider).get(),
        )
      }.getOrDefault(emptyList())

    fun refreshModels(
      openWhenReady: Boolean,
      showError: Boolean,
    ) {
      val requestedProvider = sttProvider
      val currentRequest = ++requestId
      isLoadingStt = true
      scope.launch {
        aiService
          .fetchSpeechModelsForProvider(requestedProvider)
          .onSuccess { fetchedModels ->
            if (currentRequest != requestId || requestedProvider != sttProvider) return@onSuccess
            sttModels = fetchedModels
            preferences.sttAvailableModelsFor(requestedProvider).set(
              json.encodeToString(
                kotlinx.serialization.builtins.ListSerializer(AiModelInfo.serializer()),
                fetchedModels,
              ),
            )
            if (fetchedModels.none { it.id == sttModel }) onSelectModel(fetchedModels.first().id)
            if (openWhenReady) showDialog = true
          }.onFailure { error ->
            if (currentRequest == requestId && showError) {
              Toast
                .makeText(
                  context,
                  context.getString(
                    R.string.toast_failed_to_load_models,
                    error.message ?: context.getString(R.string.generic_unknown_error),
                  ),
                  Toast.LENGTH_SHORT,
                ).show()
            }
          }
        if (currentRequest == requestId) isLoadingStt = false
      }
    }

    LaunchedEffect(sttProvider, apiKey) {
      requestId++
      isLoadingStt = false
      sttModels = cachedModels()
      if (apiKey.isNotBlank()) {
        delay(600L)
        refreshModels(openWhenReady = false, showError = false)
      }
    }

    Surface(
      onClick = {
        if (sttModels.isNotEmpty()) {
          showDialog = true
        }
        if (!isLoadingStt) refreshModels(openWhenReady = sttModels.isEmpty(), showError = true)
      },
      shape = if (LocalInsidePreferenceCard.current) MaterialTheme.shapes.small else MaterialTheme.shapes.medium,
      color =
        if (LocalInsidePreferenceCard.current) {
          androidx.compose.ui.graphics.Color.Transparent
        } else {
          MaterialTheme.colorScheme.surfaceVariant
            .copy(
              alpha = 0.3f,
            )
        },
      modifier =
        Modifier
          .fillMaxWidth()
          .then(
            if (LocalInsidePreferenceCard.current) Modifier else Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
          ),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text =
              androidx.compose.ui.res
                .stringResource(app.gyrolet.mpvrx.R.string.ui_real_time_model),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
          )
          Text(
            text =
              if (sttModel.isNotBlank()) {
                sttModel
              } else if (isLoadingStt) {
                "Loading..."
              } else {
                "Tap to select STT model"
              },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.outline,
          )
        }
        if (isLoadingStt) {
          CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
        } else {
          Icon(Icons.RoundedFilled.ArrowDropDown, contentDescription = null, tint = MaterialTheme.colorScheme.outline)
        }
      }
    }

    if (showDialog) {
      ModelSearchDialog(
        models = sttModels,
        selectedModelId = sttModel,
        onSelect = onSelectModel,
        onDismiss = { showDialog = false },
      )
    }
  }

  @Composable
  private fun AutoTranslateLanguageConfig(
    languages: String,
    onLanguagesChange: (String) -> Unit,
  ) {
    val selectedCodes = remember(languages) { languages.split(",").filter { it.isNotBlank() }.toMutableSet() }
    var adding by remember { mutableStateOf(false) }
    var addingSearch by remember { mutableStateOf("") }

    Column(
      modifier =
        Modifier
          .fillMaxWidth()
          .padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Text(
        text =
          androidx.compose.ui.res
            .stringResource(app.gyrolet.mpvrx.R.string.ui_auto_translate_target_languages),
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
      )
      Text(
        text =
          androidx.compose.ui.res.stringResource(
            app.gyrolet.mpvrx.R.string.ui_when_translating_subtitles_if_1_language_is_configured_it_transl,
          ),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.outline,
      )

      if (selectedCodes.isEmpty()) {
        Text(
          text =
            androidx.compose.ui.res
              .stringResource(app.gyrolet.mpvrx.R.string.ui_no_target_languages_configured),
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.error.copy(alpha = 0.7f),
        )
      } else {
        Row(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          modifier = Modifier.horizontalScroll(rememberScrollState()),
        ) {
          selectedCodes.forEach { code ->
            val langName = allLanguages[code] ?: code.uppercase()
            Surface(
              shape = RoundedCornerShape(20.dp),
              color = MaterialTheme.colorScheme.primary,
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
              ) {
                Text(
                  text = langName,
                  style = MaterialTheme.typography.labelSmall,
                  maxLines = 1,
                  color = MaterialTheme.colorScheme.onPrimary,
                )
                Spacer(modifier = Modifier.width(4.dp))
                IconButton(
                  onClick = {
                    selectedCodes.remove(code)
                    onLanguagesChange(selectedCodes.joinToString(","))
                  },
                  modifier = Modifier.size(20.dp),
                ) {
                  Icon(
                    Icons.RoundedFilled.Close,
                    contentDescription = "Remove $langName",
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.onPrimary,
                  )
                }
              }
            }
          }
        }
      }

      Spacer(modifier = Modifier.height(4.dp))

      if (adding) {
        TextField(
          value = addingSearch,
          onValueChange = { addingSearch = it },
          modifier = Modifier.fillMaxWidth(),
          placeholder = {
            Text(
              androidx.compose.ui.res
                .stringResource(app.gyrolet.mpvrx.R.string.ui_search_languages),
            )
          },
          singleLine = true,
          shape = RoundedCornerShape(12.dp),
        )

        val filtered =
          allLanguages
            .filter { (_, name) ->
              addingSearch.isBlank() || name.contains(addingSearch, ignoreCase = true)
            }.toList()
            .sortedBy { it.second }

        Column(
          modifier =
            Modifier
              .heightIn(max = 200.dp)
              .verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
          filtered.forEach { (code, name) ->
            Surface(
              onClick = {
                selectedCodes.add(code)
                onLanguagesChange(selectedCodes.joinToString(","))
                addingSearch = ""
              },
              shape = RoundedCornerShape(8.dp),
              color =
                if (selectedCodes.contains(
                    code,
                  )
                ) {
                  MaterialTheme.colorScheme.primary
                } else {
                  MaterialTheme.colorScheme.surface
                },
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
              ) {
                val isSelected = selectedCodes.contains(code)
                Checkbox(
                  checked = isSelected,
                  onCheckedChange = {
                    if (isSelected) {
                      selectedCodes.remove(code)
                    } else {
                      selectedCodes.add(code)
                    }
                    onLanguagesChange(selectedCodes.joinToString(","))
                  },
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                  text = name,
                  style = MaterialTheme.typography.bodyMedium,
                  color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.weight(1f))
                Text(
                  text = code.uppercase(),
                  style = MaterialTheme.typography.labelSmall,
                  color =
                    if (isSelected) {
                      MaterialTheme.colorScheme.onPrimary.copy(
                        alpha = 0.8f,
                      )
                    } else {
                      MaterialTheme.colorScheme.outline
                    },
                )
              }
            }
          }
        }
      }

      Button(
        onClick = { adding = !adding },
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors =
          ButtonDefaults.buttonColors(
            containerColor =
              if (adding) {
                MaterialTheme.colorScheme.errorContainer
              } else {
                MaterialTheme.colorScheme.secondaryContainer
              },
            contentColor =
              if (adding) {
                MaterialTheme.colorScheme.onErrorContainer
              } else {
                MaterialTheme.colorScheme.onSecondaryContainer
              },
          ),
      ) {
        Icon(
          imageVector = if (adding) Icons.RoundedFilled.Check else Icons.RoundedFilled.Add,
          contentDescription = null,
          modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(if (adding) stringResource(R.string.ui_done) else stringResource(R.string.pref_add_language))
      }
    }
  }
}

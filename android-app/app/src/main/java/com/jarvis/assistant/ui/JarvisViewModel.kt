package com.jarvis.assistant.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.jarvis.assistant.ai.FreeLlmRouter
import com.jarvis.assistant.data.ChatTurnDto
import com.jarvis.assistant.data.ConnectedDeviceDto
import com.jarvis.assistant.data.DirectLanBridge
import com.jarvis.assistant.data.JarvisCoreState
import com.jarvis.assistant.data.LlmProviderId
import com.jarvis.assistant.data.ProviderSlotConfig
import com.jarvis.assistant.data.SecureKeyVault
import com.jarvis.assistant.data.SupabaseRealtimeRepository
import com.jarvis.assistant.platform.AndroidActionExecutor
import com.jarvis.assistant.platform.AndroidVoiceEngine
import com.jarvis.assistant.platform.JarvisHandsAccessibilityService
import com.jarvis.assistant.platform.JarvisWakeWordService
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

data class JarvisUiState(
    val coreState: JarvisCoreState = JarvisCoreState.IDLE,
    val voiceRmsLevel: Float = 0f,
    val userTranscript: String = "Di “Jarvis, abre YouTube en mi computadora” o toca la esfera.",
    val assistantReply: String = "Núcleo espacial Android listo. Ecosistema BYOK activo.",
    val lastThought: String = "",
    val conversationTurns: List<ChatTurnDto> = emptyList(),
    val factsCount: Int = 0,
    val activeProviderLabel: String = "Groq / Local Reflex",
    val latencyMs: Long? = null,
    val failoverNotice: String = "",
    val providerSlots: List<ProviderSlotConfig> = emptyList(),
    val lanPcIp: String = "",
    val lanPin: String = "",
    val lanPcName: String = "",
    val isLanPaired: Boolean = false,
    val isHandsEnabled: Boolean = false,
    val isAlwaysWakeEnabled: Boolean = false,
    val isGuardianEnabled: Boolean = false,
    val isGuardianAdvancedAiEnabled: Boolean = false,
    val isGuardianQuietHoursEnabled: Boolean = true,
    val guardianRepeatIntervalSeconds: Int = 45,
    val isOrbOverlayEnabled: Boolean = false,
    val supabaseUrl: String = "",
    val supabaseAnonKey: String = "",
    val authenticatedEmail: String = "",
    val deviceKey: String = "",
    val connectedDevices: List<ConnectedDeviceDto> = emptyList(),
    val bridgeStatusMessage: String = ""
)

class JarvisViewModel(application: Application) : AndroidViewModel(application) {

    private val vault = SecureKeyVault(application)
    private val storageJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private var chatHistory: List<ChatTurnDto> = vault.loadConversationHistory(storageJson)
    private var userFacts: List<String> = vault.loadUserFacts(storageJson)
    private val llmRouter = FreeLlmRouter()
    private val lanBridge = DirectLanBridge(vault)
    private var lanPollJob: Job? = null
    private val supabaseRepo = SupabaseRealtimeRepository(vault)
    private val actionExecutor = AndroidActionExecutor(application)

    private val _uiState = MutableStateFlow(
        JarvisUiState(
            conversationTurns = chatHistory,
            factsCount = userFacts.size,
            providerSlots = vault.loadProviderSlots(),
            lanPcIp = vault.lanPcIp,
            lanPin = vault.lanPin,
            lanPcName = vault.lanPcName,
            isLanPaired = lanBridge.isPaired(),
            isHandsEnabled = actionExecutor.isHandsControlEnabled(),
            isAlwaysWakeEnabled = vault.alwaysListeningWakeWord,
            isGuardianEnabled = vault.guardianEnabled,
            isGuardianAdvancedAiEnabled = vault.guardianAdvancedAiEnabled,
            isGuardianQuietHoursEnabled = vault.guardianQuietHoursEnabled,
            guardianRepeatIntervalSeconds = vault.guardianRepeatIntervalSeconds,
            isOrbOverlayEnabled = vault.orbOverlayEnabled,
            supabaseUrl = vault.supabaseUrl,
            supabaseAnonKey = vault.supabaseAnonKey,
            authenticatedEmail = vault.supabaseUserEmail,
            deviceKey = vault.deviceKey
        )
    )
    val uiState: StateFlow<JarvisUiState> = _uiState.asStateFlow()

    private val voiceEngine = AndroidVoiceEngine(
        context = application,
        onRmsLevelChanged = { rms ->
            _uiState.update { it.copy(voiceRmsLevel = rms) }
        },
        onSpeechRecognized = { text ->
            submitUtterance(text)
        },
        onListeningStateChanged = { listening ->
            JarvisWakeWordService.isForegroundMicBusy = listening
            _uiState.update { state ->
                if (listening) state.copy(coreState = JarvisCoreState.LISTENING)
                else if (state.coreState == JarvisCoreState.LISTENING) state.copy(coreState = JarvisCoreState.IDLE)
                else state
            }
        },
        onSpeakingStateChanged = { speaking ->
            _uiState.update { state ->
                if (speaking) state.copy(coreState = JarvisCoreState.SPEAKING)
                else state.copy(coreState = JarvisCoreState.IDLE)
            }
        }
    )

    init {
        viewModelScope.launch {
            JarvisHandsAccessibilityService.isConnected.collect { connected ->
                _uiState.update {
                    it.copy(isHandsEnabled = connected || actionExecutor.isHandsControlEnabled())
                }
            }
        }
        viewModelScope.launch {
            JarvisWakeWordService.isRunning.collect { running ->
                _uiState.update { it.copy(isAlwaysWakeEnabled = running) }
            }
        }
        viewModelScope.launch {
            JarvisWakeWordService.lastBackgroundReply.collect { bgReply ->
                if (bgReply.isNotBlank()) {
                    chatHistory = vault.loadConversationHistory(storageJson)
                    userFacts = vault.loadUserFacts(storageJson)
                    _uiState.update {
                        it.copy(
                            conversationTurns = chatHistory,
                            factsCount = userFacts.size,
                            assistantReply = bgReply
                        )
                    }
                }
            }
        }
        if (lanBridge.isPaired()) {
            startLanBackgroundPoller()
        }
        if (supabaseRepo.isAuthenticated()) {
            connectRealtimeEcosystem()
        }
    }

    fun setAlwaysWakeEnabled(enabled: Boolean) {
        val ctx = getApplication<Application>()
        vault.alwaysListeningWakeWord = enabled
        if (enabled) {
            JarvisWakeWordService.start(ctx)
        } else {
            JarvisWakeWordService.stop(ctx)
        }
        _uiState.update { it.copy(isAlwaysWakeEnabled = enabled) }
    }

    fun toggleAlwaysWakeWord() {
        actionExecutor.performPrecisionHapticTick(strong = true)
        setAlwaysWakeEnabled(!_uiState.value.isAlwaysWakeEnabled)
    }

    fun setGuardianEnabled(enabled: Boolean) {
        if (!enabled) vault.orbAlertActive = false
        actionExecutor.performPrecisionHapticTick(strong = true)
        vault.guardianEnabled = enabled
        _uiState.update { it.copy(isGuardianEnabled = enabled) }
    }

    fun toggleGuardian() {
        setGuardianEnabled(!_uiState.value.isGuardianEnabled)
    }

    fun setOrbOverlayEnabled(enabled: Boolean) {
        vault.orbOverlayEnabled = enabled
        if (!enabled) vault.orbAlertActive = false
        _uiState.update { it.copy(isOrbOverlayEnabled = enabled) }
    }

    fun setGuardianQuietHoursEnabled(enabled: Boolean) {
        vault.guardianQuietHoursEnabled = enabled
        _uiState.update { it.copy(isGuardianQuietHoursEnabled = enabled) }
    }

    fun cycleGuardianRepeatInterval() {
        val options = intArrayOf(30, 45, 90)
        val current = _uiState.value.guardianRepeatIntervalSeconds
        val next = options[(options.indexOf(current).let { if (it == -1) 1 else it } + 1) % options.size]
        vault.guardianRepeatIntervalSeconds = next
        _uiState.update { it.copy(guardianRepeatIntervalSeconds = next) }
    }

    fun setGuardianAdvancedAiEnabled(enabled: Boolean) {
        actionExecutor.performPrecisionHapticTick()
        vault.guardianAdvancedAiEnabled = enabled
        _uiState.update { it.copy(isGuardianAdvancedAiEnabled = enabled) }
    }

    fun openHandsControlSetup() {
        actionExecutor.performPrecisionHapticTick(strong = true)
        actionExecutor.openHandsAccessibilitySettings()
    }

    fun toggleVoiceSphere() {
        actionExecutor.performPrecisionHapticTick(strong = true)
        if (_uiState.value.coreState == JarvisCoreState.LISTENING) {
            voiceEngine.stopListening()
        } else {
            voiceEngine.startListening()
        }
    }

    fun submitUtterance(rawText: String) {
        val text = rawText.trim()
        if (text.isEmpty()) return

        actionExecutor.performPrecisionHapticTick()
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    userTranscript = text,
                    coreState = JarvisCoreState.THINKING
                )
            }

            val decision = llmRouter.routePrompt(
                userUtterance = text,
                slots = _uiState.value.providerSlots,
                history = chatHistory,
                userFacts = userFacts
            )
            val intent = decision.intent

            if (!intent.memoryFact.isNullOrBlank()) {
                userFacts = vault.appendUserFact(storageJson, intent.memoryFact)
            }

            _uiState.update {
                it.copy(
                    lastThought = intent.thought.orEmpty(),
                    factsCount = userFacts.size,
                    activeProviderLabel = decision.providerName,
                    latencyMs = decision.latencyMs,
                    failoverNotice = if (decision.failoverNotes.isNotEmpty()) {
                        "Relevo automático → ${decision.providerName}"
                    } else ""
                )
            }

            val finalSpoken: String
            if (intent.executionScope == "REMOTE" && intent.targetDevice == "WINDOWS") {
                _uiState.update { it.copy(coreState = JarvisCoreState.REMOTE_SYNC) }

                val lanSent = if (lanBridge.isPaired()) {
                    lanBridge.sendCommandToPc(intent.commandType, intent.payload)
                } else null

                finalSpoken = if (lanSent != null && lanSent.isSuccess) {
                    intent.spokenReply
                } else if (supabaseRepo.isAuthenticated()) {
                    val remoteRes = supabaseRepo.dispatchCommandToWindows(
                        commandType = intent.commandType,
                        payload = intent.payload,
                        providerName = decision.providerName,
                        latencyMs = decision.latencyMs
                    )
                    remoteRes.fold(
                        onSuccess = { intent.spokenReply },
                        onFailure = { err -> "${intent.spokenReply} (${err.message})" }
                    )
                } else {
                    val reason = lanSent?.exceptionOrNull()?.message
                        ?: "Vincula primero tu PC con el código PIN de 6 dígitos en la pestaña Ecosistema."
                    "Aún no estoy conectado a tu PC. $reason"
                }

                _uiState.update { it.copy(assistantReply = finalSpoken) }
                delay(400)
                voiceEngine.speak(finalSpoken)
            } else if (intent.executionScope == "LOCAL") {
                val localStatus = actionExecutor.executeLocalAction(intent.commandType, intent.payload)
                finalSpoken = intent.spokenReply.ifBlank { localStatus }
                _uiState.update { it.copy(assistantReply = finalSpoken) }
                voiceEngine.speak(finalSpoken)
            } else {
                finalSpoken = intent.spokenReply
                _uiState.update { it.copy(assistantReply = finalSpoken) }
                voiceEngine.speak(finalSpoken)
            }

            chatHistory = (chatHistory + listOf(
                ChatTurnDto(role = "user", content = text),
                ChatTurnDto(role = "assistant", content = finalSpoken)
            )).takeLast(36)
            vault.saveConversationHistory(storageJson, chatHistory)
            _uiState.update { it.copy(conversationTurns = chatHistory, factsCount = userFacts.size) }
        }
    }

    fun clearConversationMemory() {
        actionExecutor.performPrecisionHapticTick()
        chatHistory = emptyList()
        userFacts = emptyList()
        vault.clearMemory()
        _uiState.update {
            it.copy(
                conversationTurns = emptyList(),
                factsCount = 0,
                lastThought = "",
                assistantReply = "Memoria reiniciada en Android. Empecemos una conversación limpia."
            )
        }
    }

    fun updateProviderSlot(id: LlmProviderId, apiKey: String, enabled: Boolean) {
        actionExecutor.performPrecisionHapticTick()
        vault.saveProviderSlot(id, apiKey, enabled)
        _uiState.update { state ->
            state.copy(
                providerSlots = state.providerSlots.map { slot ->
                    if (slot.provider == id) slot.copy(apiKey = apiKey, enabled = enabled)
                    else slot
                }
            )
        }
    }

    fun pingProviderSlot(slot: ProviderSlotConfig) {
        actionExecutor.performPrecisionHapticTick()
        viewModelScope.launch {
            _uiState.update { state ->
                state.copy(
                    providerSlots = state.providerSlots.map {
                        if (it.provider == slot.provider) it.copy(statusLabel = "TESTING...")
                        else it
                    }
                )
            }

            val (ok, ms, statusDetail) = llmRouter.pingProvider(slot)
            _uiState.update { state ->
                state.copy(
                    providerSlots = state.providerSlots.map {
                        if (it.provider == slot.provider) {
                            it.copy(
                                lastPingMs = if (ok) ms else null,
                                statusLabel = statusDetail
                            )
                        } else it
                    }
                )
            }
        }
    }

    fun connectSupabaseBridge(url: String, anonKey: String, email: String, password: String) {
        actionExecutor.performPrecisionHapticTick(strong = true)
        vault.supabaseUrl = url
        vault.supabaseAnonKey = anonKey
        _uiState.update {
            it.copy(
                supabaseUrl = url.trim(),
                supabaseAnonKey = anonKey.trim(),
                bridgeStatusMessage = "Autenticando puente Realtime..."
            )
        }

        viewModelScope.launch {
            val result = supabaseRepo.signInWithEmail(email, password)
            result.fold(
                onSuccess = { signedEmail ->
                    _uiState.update {
                        it.copy(
                            authenticatedEmail = signedEmail,
                            bridgeStatusMessage = "Puente Realtime sincronizado con RLS activo."
                        )
                    }
                    connectRealtimeEcosystem()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(bridgeStatusMessage = "Error: ${err.message}")
                    }
                }
            )
        }
    }

    fun pairWithPcWifi(ip: String, pin: String) {
        actionExecutor.performPrecisionHapticTick(strong = true)
        _uiState.update { it.copy(bridgeStatusMessage = "Conectando por Wi-Fi con $ip...") }
        viewModelScope.launch {
            val res = lanBridge.pairWithPc(ip, pin)
            res.fold(
                onSuccess = { hostName ->
                    _uiState.update {
                        it.copy(
                            lanPcIp = vault.lanPcIp,
                            lanPin = vault.lanPin,
                            lanPcName = hostName,
                            isLanPaired = true,
                            bridgeStatusMessage = "¡Vinculado con $hostName! Ya puedes hablar entre tu celular y tu PC."
                        )
                    }
                    startLanBackgroundPoller()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(bridgeStatusMessage = err.message ?: "No se pudo conectar.")
                    }
                }
            )
        }
    }

    fun unpairPcWifi() {
        actionExecutor.performPrecisionHapticTick()
        lanPollJob?.cancel()
        lanBridge.unpair()
        _uiState.update {
            it.copy(
                lanPcIp = "",
                lanPin = "",
                lanPcName = "",
                isLanPaired = false,
                bridgeStatusMessage = "Vínculo Wi-Fi desconectado."
            )
        }
    }

    private fun startLanBackgroundPoller() {
        lanPollJob?.cancel()
        lanPollJob = viewModelScope.launch {
            while (isActive && lanBridge.isPaired()) {
                val pending = lanBridge.pollCommandsFromPc()
                for (cmd in pending) {
                    _uiState.update { it.copy(coreState = JarvisCoreState.REMOTE_SYNC) }
                    val outcome = actionExecutor.executeLocalAction(cmd.command_type, cmd.payload)
                    _uiState.update {
                        it.copy(
                            assistantReply = "Orden desde PC: $outcome",
                            coreState = JarvisCoreState.SPEAKING
                        )
                    }
                    voiceEngine.speak(outcome)
                }
                delay(2400)
            }
        }
    }

    fun applyScannedQrPayload(rawQr: String) {
        val parsed = com.jarvis.assistant.data.PairingQrParser.parsePayload(rawQr) ?: return
        if (parsed.mode == "lan" && parsed.lanIp.isNotBlank() && parsed.lanPin.isNotBlank()) {
            pairWithPcWifi(parsed.lanIp, parsed.lanPin)
            return
        }
        if (parsed.supabaseUrl.startsWith("https://")) {
            vault.supabaseUrl = parsed.supabaseUrl
            _uiState.update {
                it.copy(
                    supabaseUrl = parsed.supabaseUrl,
                    bridgeStatusMessage = "QR vinculado con ${parsed.hostDevice}. Ingresa tu cuenta para activar Realtime."
                )
            }
        }
    }

    fun signOutBridge() {
        supabaseRepo.signOut()
        _uiState.update {
            it.copy(
                authenticatedEmail = "",
                connectedDevices = emptyList(),
                bridgeStatusMessage = "Sesión cerrada."
            )
        }
    }

    private fun connectRealtimeEcosystem() {
        viewModelScope.launch {
            supabaseRepo.registerAndroidPresence()
            val devices = supabaseRepo.fetchEcosystemDevices()
            _uiState.update { it.copy(connectedDevices = devices) }
        }

        supabaseRepo.connectRealtimeStream(
            onWindowsConfirmation = { confirmationText, commandId ->
                if (!SupabaseRealtimeRepository.tryClaimConfirmation(commandId)) {
                    return@connectRealtimeStream // Ya fue anunciada por el servicio de segundo plano
                }
                viewModelScope.launch {
                    _uiState.update {
                        it.copy(
                            assistantReply = "Confirmación PC: $confirmationText",
                            coreState = JarvisCoreState.SPEAKING
                        )
                    }
                    voiceEngine.speak(confirmationText)
                }
            },
            onIncomingAndroidCommand = { cmd ->
                if (!SupabaseRealtimeRepository.tryClaimIncomingCommand(cmd.id)) {
                    return@connectRealtimeStream // Ya fue ejecutada por el servicio de segundo plano
                }
                viewModelScope.launch {
                    val outcome = actionExecutor.executeLocalAction(cmd.commandType, cmd.payloadJson)
                    cmd.id?.let { supabaseRepo.markCommandCompleted(it, outcome) }
                    _uiState.update { it.copy(assistantReply = outcome) }
                    voiceEngine.speak(outcome)
                }
            }
        )
    }

    override fun onCleared() {
        super.onCleared()
        supabaseRepo.disconnectRealtime()
        voiceEngine.shutdown()
    }
}

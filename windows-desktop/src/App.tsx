import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { AnimatePresence, motion } from 'framer-motion';
import {
  AlertTriangle,
  Mic,
  MicOff,
  Minus,
  Orbit,
  SendHorizontal,
  X,
} from 'lucide-react';
import { AcousticMeshSphere } from './components/AcousticMeshSphere';
import { OrbIsland } from './components/OrbIsland';
import { ByokSettingsPanel } from './components/ByokSettingsPanel';
import { EcosystemPanel } from './components/EcosystemPanel';
import { HistoryDeck, TelemetryDeck, WorkstationRail } from './components/WorkstationChrome';
import {
  ConnectedDeviceRecord,
  ConversationTurn,
  DeviceCommandRecord,
  JarvisCoreState,
  ProviderConfig,
  SystemTelemetry,
} from './types/jarvis';
import {
  appendUserFact,
  clearJarvisMemory,
  loadConversationHistory,
  loadUserFacts,
  saveConversationHistory,
} from './services/memoryStore';
import {
  DEFAULT_PROVIDERS,
  loadProvidersEncrypted,
  loadSupabaseBridgeConfig,
  saveProvidersEncrypted,
  saveSupabaseBridgeConfig,
} from './services/encryptedVault';
import {
  buildDeterministicLocalIntent,
  routeJarvisPrompt,
} from './services/freeLlmRouter';
import {
  executeLocalWindowsCommand,
  fetchWindowsGuardianAlerts,
  fetchWindowsGuardianStatus,
  fetchWindowsTelemetry,
  queueDirectLanCommandForAndroid,
  acknowledgeWindowsGuardianAlerts,
  setWindowsGuardianEnabled,
  updateWindowsGuardianConfig,
  speakWithEdgeTts,
  GuardianAlert,
  GuardianStatus,
} from './services/windowsSidecarClient';
import { SupabaseRealtimeBridge } from './services/supabaseBridge';

type ActiveTab = 'core' | 'ecosystem' | 'byok';

interface SpeechRecognitionInstance {
  lang: string;
  interimResults: boolean;
  continuous: boolean;
  onresult: ((ev: { results: ArrayLike<ArrayLike<{ transcript: string }>> }) => void) | null;
  onerror: (() => void) | null;
  onend: (() => void) | null;
  start: () => void;
  stop: () => void;
}

export const App: React.FC = () => {
  const [activeTab, setActiveTab] = useState<ActiveTab>('core');
  const [coreState, setCoreState] = useState<JarvisCoreState>('idle');
  const [audioLevel, setAudioLevel] = useState<number>(0);
  const [promptInput, setPromptInput] = useState<string>('');
  const [transcript, setTranscript] = useState<string>(
    'Di "Jarvis, abre YouTube en mi computadora" o presiona el núcleo acústico.'
  );
  const [assistantReply, setAssistantReply] = useState<string>(
    'Isla espacial activa. Motor BYOK y sidecar nativo de Windows sincronizados.'
  );
  const [activeProviderLabel, setActiveProviderLabel] = useState<string>('Groq / Local Reflex');
  const [latencyMs, setLatencyMs] = useState<number | null>(null);
  const [failoverNotice, setFailoverNotice] = useState<string | null>(null);
  const [remoteDirection, setRemoteDirection] = useState<
    'ANDROID_TO_WINDOWS' | 'WINDOWS_TO_ANDROID'
  >('ANDROID_TO_WINDOWS');

  const [providers, setProviders] = useState<ProviderConfig[]>(DEFAULT_PROVIDERS);
  const [conversationHistory, setConversationHistory] = useState<ConversationTurn[]>(() =>
    loadConversationHistory()
  );
  const [userFacts, setUserFacts] = useState<string[]>(() => loadUserFacts());
  const [lastThought, setLastThought] = useState<string | null>(null);
  const historyEndRef = useRef<HTMLDivElement | null>(null);
  const [telemetry, setTelemetry] = useState<SystemTelemetry>({
    hostname: 'WINDOWS-11-STUDIO',
    os: 'Windows 11',
    cpu_percent: 7.2,
    ram_percent: 38.4,
    ram_used_gb: 12.3,
    ram_total_gb: 32.0,
    battery_percent: 98,
    power_plugged: true,
    uptime_seconds: 1200,
    sidecarOnline: false,
  });

  const initialBridgeCfg = useMemo(() => loadSupabaseBridgeConfig(), []);
  const [supabaseUrl, setSupabaseUrl] = useState(initialBridgeCfg.url);
  const [supabaseAnonKey, setSupabaseAnonKey] = useState(initialBridgeCfg.anonKey);
  const [userEmail, setUserEmail] = useState<string | null>(null);
  const [userId, setUserId] = useState<string | null>(null);
  const [devices, setDevices] = useState<ConnectedDeviceRecord[]>([]);
  const [recentCommands, setRecentCommands] = useState<DeviceCommandRecord[]>([]);
  const [windowsGuardian, setWindowsGuardian] = useState<GuardianStatus>({
    enabled: false,
    access: 'unavailable',
    pending_alerts: 0,
    platform: 'unknown',
    quiet_hours_enabled: true,
    quiet_start_minutes: 1380,
    quiet_end_minutes: 420,
    repeat_interval_seconds: 45,
    quiet_hours_now: false,
  });
  const [windowsGuardianAlert, setWindowsGuardianAlert] = useState<GuardianAlert | null>(null);
  const seenGuardianAlertIds = useRef(new Set<string>());
  const sidecarOnlineRef = useRef(false);
  const [orbMode, setOrbMode] = useState<boolean>(() => {
    try { return localStorage.getItem('jarvis.orb_mode') === '1'; } catch { return false; }
  });

  const acknowledgeWindowsGuardianAlert = useCallback(async () => {
    setWindowsGuardianAlert(null);
    await acknowledgeWindowsGuardianAlerts();
  }, []);

  const setOrbWindowMode = async (enabled: boolean) => {
    setOrbMode(enabled);
    try { localStorage.setItem('jarvis.orb_mode', enabled ? '1' : '0'); } catch { /* noop */ }
    try {
      const { getCurrentWindow, LogicalSize } = await import('@tauri-apps/api/window');
      const win = getCurrentWindow();
      if (enabled) {
        await win.setMinSize(new LogicalSize(260, 280));
        await win.setMaxSize(new LogicalSize(340, 380));
        await win.setSize(new LogicalSize(312, 340));
        await win.center();
      } else {
        await win.setMaxSize(null);
        await win.setMinSize(new LogicalSize(1120, 680));
        await win.setSize(new LogicalSize(1380, 860));
        await win.center();
      }
    } catch {
      // Web preview: solo cambia el estado y persiste la preferencia.
    }
  };

  const bridgeRef = useRef<SupabaseRealtimeBridge | null>(null);
  const recognitionRef = useRef<SpeechRecognitionInstance | null>(null);
  const micStreamRef = useRef<MediaStream | null>(null);
  const micRafRef = useRef<number>(0);
  // General wake-word STT (not local keyword spotting): background listening is ON by default and
  // JARVIS only acts after it hears “Jarvis”. The header toggle makes the state visible and reversible.
  const [alwaysWakePc, setAlwaysWakePc] = useState<boolean>(() => {
    try {
      return localStorage.getItem('jarvis.background_jarvis_stt') !== 'false';
    } catch {
      return true;
    }
  });
  const wakeRecRef = useRef<SpeechRecognitionInstance | null>(null);
  const awaitingWakeFollowupRef = useRef<boolean>(false);

  // 1. Load encrypted BYOK API keys on mount
  useEffect(() => {
    void loadProvidersEncrypted().then(setProviders);
  }, []);

  // 2. Poll real hardware telemetry from Python FastAPI sidecar
  useEffect(() => {
    let mounted = true;
    const refresh = async () => {
      const snap = await fetchWindowsTelemetry();
      if (mounted) {
        setTelemetry(snap);
        sidecarOnlineRef.current = Boolean(snap.sidecarOnline);
      }
    };
    void refresh();
    const timer = window.setInterval(() => void refresh(), 4000);
    const refreshGuardian = async () => {
      const status = await fetchWindowsGuardianStatus();
      if (mounted) setWindowsGuardian(status);
      const alerts = await fetchWindowsGuardianAlerts();
      const fresh = alerts.find((alert) => !seenGuardianAlertIds.current.has(alert.id));
      if (fresh && mounted) {
        seenGuardianAlertIds.current.add(fresh.id);
        setWindowsGuardianAlert(fresh);
      }
    };
    void refreshGuardian();
    const guardianTimer = window.setInterval(() => void refreshGuardian(), 5000);
    return () => {
      mounted = false;
      clearInterval(timer);
      clearInterval(guardianTimer);
    };
  }, []);

  const toggleWindowsGuardianQuietHours = async () => {
    const next = await updateWindowsGuardianConfig({
      quiet_hours_enabled: !(windowsGuardian.quiet_hours_enabled ?? true),
    });
    setWindowsGuardian(next);
  };

  const cycleWindowsGuardianInterval = async () => {
    const options = [30, 45, 90];
    const current = windowsGuardian.repeat_interval_seconds ?? 45;
    const idx = options.indexOf(current);
    const nextValue = options[(idx === -1 ? 1 : idx + 1) % options.length];
    const next = await updateWindowsGuardianConfig({ repeat_interval_seconds: nextValue });
    setWindowsGuardian(next);
  };

  const toggleWindowsGuardian = async () => {
    const next = await setWindowsGuardianEnabled(!windowsGuardian.enabled);
    setWindowsGuardian(next);
    if (!next.enabled) {
      setWindowsGuardianAlert(null);
      return;
    }
    if (next.access !== 'authorized') {
      setWindowsGuardianAlert({
        id: `guardian-access-${Date.now()}`,
        source: 'Windows',
        title: 'Permiso de notificaciones pendiente',
        body: 'Activa el acceso de JARVIS a las notificaciones de Windows para que Vigía pueda leer avisos urgentes.',
        advice: 'Abre Configuración → Sistema → Notificaciones y concede acceso a JARVIS.',
        priority: 'IMPORTANT',
        created_at: Date.now() / 1000,
      });
    }
  };

  // 3. Keyboard shortcut inside browser/webview (`Alt + Space` focuses input)
  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.altKey && e.code === 'Space') {
        e.preventDefault();
        setActiveTab('core');
      }
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, []);

  const stopMicMeter = useCallback(() => {
    cancelAnimationFrame(micRafRef.current);
    if (micStreamRef.current) {
      micStreamRef.current.getTracks().forEach((t) => t.stop());
      micStreamRef.current = null;
    }
    setAudioLevel(0);
  }, []);

  // Handle incoming Realtime command dispatched from Android phone
  const executeIncomingCommandFromAndroid = useCallback(
    async (cmd: DeviceCommandRecord) => {
      setActiveTab('core');
      setRemoteDirection('ANDROID_TO_WINDOWS');
      setCoreState('remote_sync');
      setTranscript(`Orden remota desde ANDROID · ${cmd.command_type}`);

      // Summon Tauri floating island if minimized to tray
      try {
        const { invoke } = await import('@tauri-apps/api/core');
        await invoke('summon_island');
      } catch {
        // Running in standard browser preview
      }

      await bridgeRef.current?.markCommandResult(
        cmd.id,
        'EXECUTING',
        'Ejecutando acción en Windows...'
      );

      const isGuardianVoice =
        cmd.command_type === 'SPEAK_TEXT' && cmd.payload_json?.source === 'guardian';
      const execResult = await executeLocalWindowsCommand(
        cmd.command_type,
        isGuardianVoice ? { ...(cmd.payload_json ?? {}), __ui: 'react' } : cmd.payload_json ?? {}
      );

      setAssistantReply(execResult.responseText);

      if (isGuardianVoice) {
        const rawText = typeof cmd.payload_json?.text === 'string' ? cmd.payload_json.text : '';
        const appMatch = rawText.match(/^Alerta urgente de ([^.]+)\./i);
        const sourceName = appMatch?.[1]?.trim() || 'Android';
        const body = rawText.replace(/^Alerta urgente de [^.]+\.\s*/i, '').trim().slice(0, 180);
        setWindowsGuardianAlert({
          id: `guardian-remote-${cmd.id}`,
          source: sourceName,
          title: 'Vigía Android · urgente',
          body,
          advice: 'Atiéndela ahora. Se repite 3 veces con calma (Android + Windows).',
          priority: 'URGENT',
          created_at: Date.now() / 1000,
        });
      }

      await bridgeRef.current?.markCommandResult(
        cmd.id,
        execResult.ok ? 'COMPLETED' : 'FAILED',
        execResult.responseText
      );

      if (bridgeRef.current) {
        setRecentCommands(await bridgeRef.current.listRecentCommands());
      }

      if (isGuardianVoice) {
        // Sidecar speaks natively 3× when online. If it is unreachable (web sandbox),
        // fall back to one calm edge-TTS pass so the urgent alert is never silent.
        if (sidecarOnlineRef.current) {
          setCoreState('idle');
        } else {
          const spoken = typeof cmd.payload_json?.text === 'string' ? cmd.payload_json.text : execResult.responseText;
          setCoreState('speaking');
          await speakWithEdgeTts(spoken, (lvl) => setAudioLevel(lvl), () => setCoreState('idle'));
        }
      } else {
        setCoreState('speaking');
        await speakWithEdgeTts(
          execResult.responseText,
          (lvl) => setAudioLevel(lvl),
          () => setCoreState('idle')
        );
      }
    },
    []
  );

  // 4. Initialize Supabase Realtime Bridge whenever URL/Key change
  useEffect(() => {
    const bridge = new SupabaseRealtimeBridge(
      supabaseUrl,
      supabaseAnonKey,
      initialBridgeCfg.deviceId
    );
    bridgeRef.current = bridge;

    if (!bridge.isConfigured()) {
      return;
    }

    let cancelled = false;
    const bootstrap = async () => {
      const user = await bridge.getSessionUser();
      if (cancelled || !user) return;

      setUserEmail(user.email ?? 'usuario@jarvis');
      setUserId(user.id);
      await bridge.upsertWindowsDevicePresence(user.id, telemetry.hostname, {
        cpu: telemetry.cpu_percent,
        ram: telemetry.ram_percent,
      });
      setDevices(await bridge.listEcosystemDevices());
      setRecentCommands(await bridge.listRecentCommands());

      bridge.subscribeToRealtimeEcosystem(
        user.id,
        (incomingCmd) => {
          void executeIncomingCommandFromAndroid(incomingCmd);
        },
        (updatedCmd) => {
          setRecentCommands((prev) => {
            const filtered = prev.filter((c) => c.id !== updatedCmd.id);
            return [updatedCmd, ...filtered].slice(0, 8);
          });
        },
        () => {
          void bridge.listEcosystemDevices().then(setDevices);
        }
      );
    };

    void bootstrap();

    return () => {
      cancelled = true;
      void bridge.unsubscribe();
    };
  }, [
    supabaseUrl,
    supabaseAnonKey,
    initialBridgeCfg.deviceId,
    telemetry.hostname,
    telemetry.cpu_percent,
    telemetry.ram_percent,
    executeIncomingCommandFromAndroid,
  ]);

  const handleUpdateProviders = (updated: ProviderConfig[]) => {
    setProviders(updated);
    void saveProvidersEncrypted(updated);
  };

  const processUserUtterance = useCallback(
    async (rawText: string) => {
      const clean = rawText.trim();
      if (!clean) return;

      setTranscript(clean);
      setCoreState('thinking');

      const routed = await routeJarvisPrompt(
        clean,
        providers,
        'WINDOWS',
        conversationHistory,
        userFacts
      );
      setActiveProviderLabel(routed.providerLabel);
      setLatencyMs(routed.latencyMs);
      setLastThought(routed.intent.thought ?? null);

      if (routed.intent.memory_fact) {
        const updatedFacts = appendUserFact(routed.intent.memory_fact);
        setUserFacts(updatedFacts);
      }

      if (routed.failoverTrail.length > 0) {
        const hopped = routed.failoverTrail.map((f) => f.provider.toUpperCase()).join(' → ');
        setFailoverNotice(`ROTACIÓN AUTOMÁTICA: ${hopped} → ${routed.providerLabel.toUpperCase()}`);
      } else {
        setFailoverNotice(null);
      }

      const { intent } = routed;
      let finalSpoken = intent.spoken_reply;
      let actionBadge: string | undefined;

      if (intent.execution_scope === 'LOCAL') {
        const localExec = await executeLocalWindowsCommand(
          intent.command_type,
          intent.payload
        );
        actionBadge = intent.command_type;
        finalSpoken = intent.spoken_reply || localExec.responseText;
      } else if (intent.execution_scope === 'REMOTE' && intent.target_device === 'ANDROID') {
        actionBadge = `ANDROID · ${intent.command_type}`;
        setRemoteDirection('WINDOWS_TO_ANDROID');
        setCoreState('remote_sync');

        // 1. Always push instantaneously to Zero-Config Wi-Fi PIN Queue (works with zero accounts!)
        const lanQueued = await queueDirectLanCommandForAndroid(
          intent.command_type,
          intent.payload
        );
        if (lanQueued) {
          setRecentCommands((prev) =>
            [
              {
                id: `lan-${Date.now()}`,
                user_id: 'lan-direct',
                source_device: 'WINDOWS' as const,
                target_device: 'ANDROID' as const,
                command_type: intent.command_type,
                payload_json: intent.payload,
                status: 'DELIVERED' as const,
                created_at: new Date().toISOString(),
              },
              ...prev,
            ].slice(0, 8)
          );
        }

        // 2. Also push via Cloud Supabase Realtime if user enabled outside-home mode
        if (bridgeRef.current?.isConfigured() && userId) {
          const inserted = await bridgeRef.current.dispatchRemoteCommand({
            userId,
            sourceDevice: 'WINDOWS',
            targetDevice: 'ANDROID',
            commandType: intent.command_type,
            payload: intent.payload,
            providerUsed: routed.providerLabel,
            latencyMs: routed.latencyMs,
          });
          if (inserted) {
            setRecentCommands((prev) => [inserted, ...prev].slice(0, 8));
          }
        }
      }

      const nowIso = new Date().toISOString();
      const updatedTurns: ConversationTurn[] = [
        ...conversationHistory,
        { id: `u-${Date.now()}`, role: 'user' as const, content: clean, timestamp: nowIso },
        {
          id: `a-${Date.now() + 1}`,
          role: 'assistant' as const,
          content: finalSpoken,
          timestamp: nowIso,
          provider: routed.providerLabel,
          actionBadge,
        },
      ].slice(-40);

      setConversationHistory(updatedTurns);
      saveConversationHistory(updatedTurns);

      setAssistantReply(finalSpoken);
      setCoreState('speaking');
      setTimeout(() => {
        historyEndRef.current?.scrollIntoView({ behavior: 'smooth' });
      }, 60);

      await speakWithEdgeTts(
        finalSpoken,
        (lvl) => setAudioLevel(lvl),
        () => setCoreState('idle')
      );
    },
    [providers, userId, conversationHistory, userFacts]
  );

  // Continuous "Jarvis" Wake-Word Sentinel on Windows Desktop (works while gaming/working in other apps)
  useEffect(() => {
    try {
      localStorage.setItem('jarvis.background_jarvis_stt', alwaysWakePc ? 'true' : 'false');
    } catch {
      // ignore
    }
    if (!alwaysWakePc) {
      wakeRecRef.current?.stop();
      wakeRecRef.current = null;
      return;
    }
    if (coreState !== 'idle') {
      wakeRecRef.current?.stop();
      return;
    }

    const SpeechRecognitionCtor =
      (window as unknown as Record<string, unknown>).SpeechRecognition ||
      (window as unknown as Record<string, unknown>).webkitSpeechRecognition;
    if (typeof SpeechRecognitionCtor !== 'function') return;

    let cancelled = false;
    const startLoop = () => {
      if (cancelled || !alwaysWakePc) return;
      try {
        const rec = new (SpeechRecognitionCtor as new () => SpeechRecognitionInstance)();
        rec.lang = 'es-MX';
        rec.interimResults = false;
        rec.continuous = false;

        rec.onresult = (ev) => {
          const raw = (ev.results?.[0]?.[0]?.transcript ?? '').trim();
          const lower = raw.toLowerCase();
          if (!raw) return;

          if (awaitingWakeFollowupRef.current) {
            awaitingWakeFollowupRef.current = false;
            void processUserUtterance(raw);
            return;
          }

          const aliases = ['jarvis', 'yarvis', 'harvis', 'llarvis'];
          const hit = aliases.find((a) => lower.includes(a));
          if (!hit) return;

          const idx = lower.indexOf(hit);
          const after = raw
            .slice(idx + hit.length)
            .replace(/^[,.:¿¡\s]+/, '')
            .trim();

          if (after.length < 2) {
            awaitingWakeFollowupRef.current = true;
            setTranscript('Te escucho... di tu orden');
            void speakWithEdgeTts('Sí, dime.', () => {}, () => {});
          } else {
            void processUserUtterance(after);
          }
        };

        rec.onend = () => {
          if (!cancelled && alwaysWakePc) {
            window.setTimeout(startLoop, 350);
          }
        };

        rec.onerror = () => {
          if (!cancelled && alwaysWakePc) {
            window.setTimeout(startLoop, 900);
          }
        };

        wakeRecRef.current = rec;
        rec.start();
      } catch {
        // retry gently
      }
    };

    const t = window.setTimeout(startLoop, 400);
    return () => {
      cancelled = true;
      window.clearTimeout(t);
      wakeRecRef.current?.stop();
    };
  }, [alwaysWakePc, coreState, processUserUtterance]);

  const toggleVoiceCapture = async () => {
    if (coreState === 'listening') {
      recognitionRef.current?.stop();
      stopMicMeter();
      setCoreState('idle');
      return;
    }

    setCoreState('listening');
    setTranscript('Escuchando tu voz...');

    // Start live WebAudio microphone RMS analyzer for fluid sphere deformation
    try {
      const stream = await navigator.mediaDevices.getUserMedia({ audio: true });
      micStreamRef.current = stream;
      const audioCtx = new AudioContext();
      const src = audioCtx.createMediaStreamSource(stream);
      const analyser = audioCtx.createAnalyser();
      analyser.fftSize = 256;
      src.connect(analyser);
      const data = new Uint8Array(analyser.frequencyBinCount);

      const updateMeter = () => {
        analyser.getByteTimeDomainData(data);
        let sumSquares = 0;
        for (let i = 0; i < data.length; i++) {
          const norm = (data[i] - 128) / 128;
          sumSquares += norm * norm;
        }
        const rms = Math.sqrt(sumSquares / data.length);
        setAudioLevel(Math.min(1, rms * 4.5));
        micRafRef.current = requestAnimationFrame(updateMeter);
      };
      micRafRef.current = requestAnimationFrame(updateMeter);
    } catch {
      // Simulate gentle organic response if mic permission isn't available in sandbox
      setAudioLevel(0.35);
    }

    const SpeechRecognitionCtor =
      (window as unknown as Record<string, unknown>).SpeechRecognition ||
      (window as unknown as Record<string, unknown>).webkitSpeechRecognition;

    if (typeof SpeechRecognitionCtor === 'function') {
      const recognition = new (SpeechRecognitionCtor as new () => SpeechRecognitionInstance)();
      recognition.lang = 'es-MX';
      recognition.interimResults = false;
      recognition.continuous = false;

      recognition.onresult = (event) => {
        const spoken = event.results?.[0]?.[0]?.transcript ?? '';
        stopMicMeter();
        void processUserUtterance(spoken);
      };

      recognition.onerror = () => {
        stopMicMeter();
        setCoreState('idle');
        setTranscript('Micrófono sin captura. Usa la barra táctil inferior o verifica permisos.');
      };

      recognition.onend = () => {
        stopMicMeter();
      };

      recognitionRef.current = recognition;
      recognition.start();
    } else {
      // Graceful fallback when browser lacks Web SpeechRecognition
      window.setTimeout(() => {
        stopMicMeter();
        setCoreState('idle');
        setTranscript('Dictado web no disponible en este navegador; escribe tu orden abajo.');
      }, 1600);
    }
  };

  const handleSimulateRemoteAndroidOrder = async (sampleOrder: string) => {
    const parsed = buildDeterministicLocalIntent(sampleOrder, 'ANDROID');
    const simulatedCmd: DeviceCommandRecord = {
      id: `sim-${Date.now()}`,
      user_id: userId ?? 'demo-user',
      source_device: 'ANDROID',
      target_device: 'WINDOWS',
      command_type: parsed.command_type,
      payload_json: parsed.payload,
      status: 'COMPLETED',
      response_text: parsed.spoken_reply,
      provider_used: 'Supabase Realtime Bridge',
      latency_ms: 38,
      created_at: new Date().toISOString(),
    };
    setRecentCommands((prev) => [simulatedCmd, ...prev].slice(0, 8));
    await executeIncomingCommandFromAndroid(simulatedCmd);
  };

  const handleMinimizeWindow = async () => {
    try {
      const { getCurrentWindow } = await import('@tauri-apps/api/window');
      await getCurrentWindow().hide();
    } catch {
      // No-op in web preview
    }
  };

  const handleSubmitForm = (e: React.FormEvent) => {
    e.preventDefault();
    if (!promptInput.trim()) return;
    const text = promptInput;
    setPromptInput('');
    void processUserUtterance(text);
  };

  const configuredCount = providers.filter((p) => p.enabled && p.apiKey.trim().length > 8).length;

  if (orbMode) {
    return (
      <OrbIsland
        state={coreState}
        audioLevel={audioLevel}
        alwaysBackground={alwaysWakePc}
        windowsGuardianAlert={windowsGuardianAlert}
        windowsGuardianQuietNow={windowsGuardian.quiet_hours_now ?? false}
        onTriggerVoice={() => void toggleVoiceCapture()}
        onAcknowledgeAlert={() => void acknowledgeWindowsGuardianAlert()}
        onExitOrbMode={() => void setOrbWindowMode(false)}
      />
    );
  }

  return (
    <div className="workstation-shell select-none">
      <motion.main
        initial={{ opacity: 0, scale: 0.985, y: 10 }}
        animate={{ opacity: 1, scale: 1, y: 0 }}
        transition={{ type: 'spring', stiffness: 260, damping: 30 }}
        className="workstation-frame"
      >
        {/* Precision drag titlebar */}
        <header data-tauri-drag-region className="workstation-titlebar">
          <div className="titlebar-cluster" data-tauri-drag-region>
            <div className="titlebar-sigil" aria-hidden="true" />
            <div>
              <div className="titlebar-title">JARVIS / Mando</div>
              <div className="titlebar-sub">SPATIAL OS · ESTACIÓN WINDOWS</div>
            </div>
          </div>

          <div className="titlebar-cluster no-drag">
            <span className="titlebar-index">SPATIAL OS · 2026</span>
            <span className="titlebar-divider" aria-hidden="true" />
            <button
              type="button"
              onClick={() => setAlwaysWakePc((v) => !v)}
              title="Segundo plano: JARVIS oye y solo responde tras escuchar 'Jarvis'; no procesa ni ejecuta conversación ambiental"
              className={`quiet-toggle ${alwaysWakePc ? 'is-on' : ''}`}
            >
              <span className="quiet-toggle-dot" />
              {alwaysWakePc ? 'JARVIS EN 2º PLANO ACTIVADO' : 'ACTIVAR ESCUCHA EN 2º PLANO'}
            </button>
            <button
              type="button"
              onClick={() => void setOrbWindowMode(true)}
              title="Modo orbe flotante — ventana mínima, siempre encima"
              className="window-button"
              aria-label="Modo orbe flotante"
            >
              <Orbit size={14} strokeWidth={1.7} />
            </button>
            <button
              type="button"
              onClick={() => void handleMinimizeWindow()}
              title="Ocultar en bandeja del sistema"
              className="window-button"
              aria-label="Ocultar JARVIS"
            >
              <Minus size={14} strokeWidth={1.7} />
            </button>
          </div>
        </header>

        {/* Command workstation: rail / viewport / telemetry */}
        <div className="workstation-body">
          <WorkstationRail
            activeTab={activeTab}
            onSelect={setActiveTab}
            configuredCount={configuredCount}
          />

          <main className="workstation-workspace" aria-label="Espacio de trabajo JARVIS">
            <AnimatePresence mode="wait">
              {activeTab === 'core' && (
                <motion.div
                  key="core-mode"
                  initial={{ opacity: 0, y: 8 }}
                  animate={{ opacity: 1, y: 0 }}
                  exit={{ opacity: 0, y: -8 }}
                  transition={{ duration: 0.18 }}
                  className="workspace-inner"
                >
                  <div className="workspace-kicker">
                    <span>NÚCLEO ACÚSTICO / EN VIVO</span>
                    <b>{activeProviderLabel}</b>
                  </div>

                  <section className="core-stage" aria-label="Esfera acústica interactiva">
                    <AcousticMeshSphere
                      state={coreState}
                      audioLevel={audioLevel}
                      activeProviderLabel={activeProviderLabel}
                      latencyMs={latencyMs}
                      failoverNotice={failoverNotice}
                      remoteDirection={remoteDirection}
                      onTriggerVoice={() => void toggleVoiceCapture()}
                    />
                  </section>

                  <div className="core-caption" aria-live="polite">
                    <span>{transcript}</span>
                    <b>{assistantReply}</b>
                  </div>

                  <div className="quick-rail" aria-label="Órdenes rápidas">
                    {[
                      'Abre YouTube en mi PC',
                      'Estado del sistema',
                      'Pon alarma en mi Android',
                      'Bloquea mi PC',
                    ].map((chip) => (
                      <button
                        key={chip}
                        type="button"
                        onClick={() => void processUserUtterance(chip)}
                        className="quick-chip"
                      >
                        {chip}
                      </button>
                    ))}
                  </div>
                </motion.div>
              )}

              {activeTab === 'ecosystem' && (
                <motion.div
                  key="ecosystem-mode"
                  initial={{ opacity: 0, y: 8 }}
                  animate={{ opacity: 1, y: 0 }}
                  exit={{ opacity: 0, y: -8 }}
                  transition={{ duration: 0.18 }}
                  className="workstation-panel-scroll"
                >
                  <EcosystemPanel
                    supabaseUrl={supabaseUrl}
                    supabaseAnonKey={supabaseAnonKey}
                    deviceId={initialBridgeCfg.deviceId}
                    userEmail={userEmail}
                    devices={devices}
                    recentCommands={recentCommands}
                    telemetry={telemetry}
                    onSaveSupabaseConfig={(url, key) => {
                      const saved = saveSupabaseBridgeConfig(url, key);
                      setSupabaseUrl(saved.url);
                      setSupabaseAnonKey(saved.anonKey);
                    }}
                    onSignIn={async (email, password, isSignUp) => {
                      if (!bridgeRef.current) return;
                      const user = isSignUp
                        ? await bridgeRef.current.signUpWithEmail(email, password)
                        : await bridgeRef.current.signInWithEmail(email, password);
                      if (user) {
                        setUserEmail(user.email ?? email);
                        setUserId(user.id);
                      }
                    }}
                    onSignOut={async () => {
                      await bridgeRef.current?.signOut();
                      setUserEmail(null);
                      setUserId(null);
                      setDevices([]);
                    }}
                    onSimulateIncomingAndroidCommand={(cmdText) =>
                      void handleSimulateRemoteAndroidOrder(cmdText)
                    }
                  />
                </motion.div>
              )}

              {activeTab === 'byok' && (
                <motion.div
                  key="byok-mode"
                  initial={{ opacity: 0, y: 8 }}
                  animate={{ opacity: 1, y: 0 }}
                  exit={{ opacity: 0, y: -8 }}
                  transition={{ duration: 0.18 }}
                  className="workstation-panel-scroll"
                >
                  <ByokSettingsPanel
                    providers={providers}
                    onChangeProviders={handleUpdateProviders}
                  />
                </motion.div>
              )}
            </AnimatePresence>
          </main>

          <TelemetryDeck
            telemetry={telemetry}
            activeProviderLabel={activeProviderLabel}
            latencyMs={latencyMs}
            configuredCount={configuredCount}
            coreState={coreState}
            backgroundListening={alwaysWakePc}
            windowsGuardianEnabled={windowsGuardian.enabled}
            windowsGuardianAccess={windowsGuardian.access}
            windowsGuardianQuietHours={windowsGuardian.quiet_hours_enabled ?? true}
            windowsGuardianIntervalSeconds={windowsGuardian.repeat_interval_seconds ?? 45}
            windowsGuardianQuietNow={windowsGuardian.quiet_hours_now ?? false}
            onToggleWindowsGuardian={() => void toggleWindowsGuardian()}
            onToggleWindowsGuardianQuietHours={() => void toggleWindowsGuardianQuietHours()}
            onCycleWindowsGuardianInterval={() => void cycleWindowsGuardianInterval()}
          />
        </div>

        {/* Lower history / swarm console / command line */}
        <section className="lower-command-deck" aria-label="Historial y consola JARVIS">
          <form onSubmit={handleSubmitForm} className="command-console">
            <button
              type="button"
              onClick={() => void toggleVoiceCapture()}
              className={`console-button ${coreState === 'listening' ? 'is-listening' : ''}`}
              title="Hablar con JARVIS"
              aria-label="Hablar con JARVIS"
            >
              {coreState === 'listening' ? <MicOff size={16} /> : <Mic size={16} />}
            </button>

            <label className="command-field">
              <input
                type="text"
                value={promptInput}
                onChange={(e) => setPromptInput(e.target.value)}
                placeholder="Ordena a JARVIS en esta PC o en tu Android…"
                aria-label="Orden para JARVIS"
              />
            </label>

            <button
              type="submit"
              disabled={!promptInput.trim()}
              className="console-button send"
              title="Enviar orden"
              aria-label="Enviar orden"
            >
              <SendHorizontal size={16} />
            </button>
          </form>

          <HistoryDeck
            turns={conversationHistory}
            factsCount={userFacts.length}
            lastThought={lastThought}
            recentCommands={recentCommands}
            onClearMemory={() => {
              clearJarvisMemory();
              setConversationHistory([]);
              setUserFacts([]);
              setLastThought(null);
              setAssistantReply('Memoria reiniciada. Empecemos una conversación limpia.');
            }}
          />
        </section>

        <AnimatePresence>
          {windowsGuardianAlert && (
            <motion.aside
              key={windowsGuardianAlert.id}
              initial={{ opacity: 0, y: 22, scale: 0.96 }}
              animate={{ opacity: 1, y: 0, scale: 1 }}
              exit={{ opacity: 0, y: 12, scale: 0.98 }}
              transition={{ type: 'spring', stiffness: 300, damping: 28 }}
              className="guardian-alert-toast"
              role="alert"
              aria-live="assertive"
            >
              <div className="guardian-alert-topline">
                <span className="guardian-alert-sigil"><AlertTriangle size={14} /></span>
                <span>VIGÍA JARVIS · {windowsGuardianAlert.source}</span>
                <button type="button" onClick={() => void acknowledgeWindowsGuardianAlert()} aria-label="Cerrar aviso">
                  <X size={15} />
                </button>
              </div>
              <h3>{windowsGuardianAlert.title}</h3>
              {windowsGuardianAlert.body && <p className="guardian-alert-body">{windowsGuardianAlert.body}</p>}
              <p className="guardian-alert-advice">{windowsGuardianAlert.advice}</p>
              <div className="guardian-alert-footer">
                <span>3 avisos calmados · no ejecuta acciones</span>
                <button type="button" onClick={() => void acknowledgeWindowsGuardianAlert()}>Ya lo vi</button>
              </div>
            </motion.aside>
          )}
        </AnimatePresence>
      </motion.main>
    </div>
  );

};

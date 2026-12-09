import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { AnimatePresence, motion } from 'framer-motion';
import {
  BatteryCharging,
  Brain,
  Cpu,
  HardDrive,
  Layers,
  Mic,
  MicOff,
  Minus,
  RotateCcw,
  SendHorizontal,
  SlidersHorizontal,
  Volume2,
} from 'lucide-react';
import { AcousticMeshSphere } from './components/AcousticMeshSphere';
import { ByokSettingsPanel } from './components/ByokSettingsPanel';
import { EcosystemPanel } from './components/EcosystemPanel';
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
  fetchWindowsTelemetry,
  queueDirectLanCommandForAndroid,
  speakWithEdgeTts,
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
      if (mounted) setTelemetry(snap);
    };
    void refresh();
    const timer = window.setInterval(() => void refresh(), 4000);
    return () => {
      mounted = false;
      clearInterval(timer);
    };
  }, []);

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

      const execResult = await executeLocalWindowsCommand(
        cmd.command_type,
        cmd.payload_json ?? {}
      );

      setAssistantReply(execResult.responseText);

      await bridgeRef.current?.markCommandResult(
        cmd.id,
        execResult.ok ? 'COMPLETED' : 'FAILED',
        execResult.responseText
      );

      if (bridgeRef.current) {
        setRecentCommands(await bridgeRef.current.listRecentCommands());
      }

      setCoreState('speaking');
      await speakWithEdgeTts(
        execResult.responseText,
        (lvl) => setAudioLevel(lvl),
        () => setCoreState('idle')
      );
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

  return (
    <div className="h-screen w-screen flex items-center justify-center p-3 sm:p-5 select-none">
      {/* Main Spatial Floating Island */}
      <motion.main
        initial={{ opacity: 0, scale: 0.96, y: 10 }}
        animate={{ opacity: 1, scale: 1, y: 0 }}
        transition={{ type: 'spring', stiffness: 320, damping: 30 }}
        className="spatial-glass w-full max-w-[492px] h-full max-h-[736px] rounded-[28px] flex flex-col overflow-hidden"
      >
        {/* Top Draggable Precision Titlebar */}
        <header
          data-tauri-drag-region
          className="px-5 pt-4 pb-3 flex items-center justify-between border-b border-white/[0.07]"
        >
          <div className="flex items-center gap-2.5" data-tauri-drag-region>
            <div className="w-2 h-2 rounded-full bg-polestar-amber" />
            <span className="text-xs font-semibold tracking-[0.22em] text-alabaster uppercase">
              JARVIS
            </span>
            <span className="font-mono text-[10px] px-2 py-0.5 rounded-full bg-white/[0.04] border border-white/10 text-titanium">
              SPATIAL OS · v1.0
            </span>
          </div>

          <div className="flex items-center gap-2">
            <button
              type="button"
              onClick={() => setAlwaysWakePc((v) => !v)}
              title="Segundo plano: JARVIS oye y solo responde tras escuchar 'Jarvis'; no procesa ni ejecuta conversación ambiental"
              className={`inline-flex items-center gap-1.5 font-mono text-[10px] px-2.5 py-1 rounded-full border transition-colors ${
                alwaysWakePc
                  ? 'bg-polestar-amber/15 border-polestar-amber/50 text-alabaster'
                  : 'bg-white/[0.03] border-white/10 text-titanium hover:text-alabaster'
              }`}
            >
              <span
                className={`w-1.5 h-1.5 rounded-full ${
                  alwaysWakePc ? 'bg-polestar-amber animate-pulse' : 'bg-titanium'
                }`}
              />
              {alwaysWakePc ? 'JARVIS EN 2º PLANO ON' : 'JARVIS EN 2º PLANO OFF'}
            </button>
            <button
              type="button"
              onClick={() => void handleMinimizeWindow()}
              title="Ocultar en bandeja del sistema"
              className="w-7 h-7 rounded-full bg-white/[0.04] hover:bg-white/[0.1] border border-white/10 flex items-center justify-center text-titanium hover:text-alabaster transition-colors"
            >
              <Minus className="w-3.5 h-3.5" />
            </button>
          </div>
        </header>

        {/*Segmented Spatial Navigation */}
        <nav className="px-5 pt-3">
          <div className="grid grid-cols-3 p-1 rounded-2xl bg-obsidian/80 border border-white/[0.08]">
            {(
              [
                { id: 'core', label: 'Núcleo', icon: Volume2 },
                { id: 'ecosystem', label: 'Ecosistema', icon: Layers },
                {
                  id: 'byok',
                  label: `Motor IA (${configuredCount}/5)`,
                  icon: SlidersHorizontal,
                },
              ] as const
            ).map((tab) => {
              const Icon = tab.icon;
              const active = activeTab === tab.id;
              return (
                <button
                  key={tab.id}
                  type="button"
                  onClick={() => setActiveTab(tab.id)}
                  className={`relative py-1.5 px-2 rounded-xl text-xs font-medium flex items-center justify-center gap-1.5 transition-colors ${
                    active ? 'text-alabaster' : 'text-titanium hover:text-titanium-silver'
                  }`}
                >
                  {active && (
                    <motion.div
                      layoutId="activeSpatialTab"
                      transition={{ type: 'spring', stiffness: 400, damping: 32 }}
                      className="absolute inset-0 rounded-xl bg-white/[0.08] border border-white/[0.12]"
                    />
                  )}
                  <Icon className="w-3.5 h-3.5 relative z-10" />
                  <span className="relative z-10 truncate">{tab.label}</span>
                </button>
              );
            })}
          </div>
        </nav>

        {/* Dynamic Viewport */}
        <section className="flex-1 overflow-y-auto px-5 py-3">
          <AnimatePresence mode="wait">
            {activeTab === 'core' && (
              <motion.div
                key="core-view"
                initial={{ opacity: 0, y: 6 }}
                animate={{ opacity: 1, y: 0 }}
                exit={{ opacity: 0, y: -6 }}
                transition={{ duration: 0.18 }}
                className="h-full flex flex-col justify-between"
              >
                {/* Live 3D Acoustic Mesh Sphere */}
                <AcousticMeshSphere
                  state={coreState}
                  audioLevel={audioLevel}
                  activeProviderLabel={activeProviderLabel}
                  latencyMs={latencyMs}
                  failoverNotice={failoverNotice}
                  remoteDirection={remoteDirection}
                  onTriggerVoice={() => void toggleVoiceCapture()}
                />

                {/* Editorial Persistent Conversation & Reasoning Card */}
                <div className="spatial-card rounded-2xl p-3.5 space-y-2 my-1 flex flex-col max-h-[235px]">
                  <div className="flex items-center justify-between shrink-0">
                    <div className="flex items-center gap-1.5">
                      <Brain className="w-3.5 h-3.5 text-polestar-amber" />
                      <span className="font-mono text-[10px] uppercase tracking-wider text-alabaster">
                        Memoria Continua ({Math.floor(conversationHistory.length / 2)} turnos · {userFacts.length} recuerdos)
                      </span>
                    </div>
                    <div className="flex items-center gap-2">
                      <span className="font-mono text-[10px] text-titanium-silver">
                        {activeProviderLabel}
                      </span>
                      {conversationHistory.length > 0 && (
                        <button
                          type="button"
                          onClick={() => {
                            clearJarvisMemory();
                            setConversationHistory([]);
                            setUserFacts([]);
                            setLastThought(null);
                            setAssistantReply('Memoria reiniciada. Empecemos una conversación limpia.');
                          }}
                          title="Limpiar memoria de conversación"
                          className="text-titanium hover:text-alabaster transition-colors"
                        >
                          <RotateCcw className="w-3 h-3" />
                        </button>
                      )}
                    </div>
                  </div>

                  {lastThought && (
                    <p className="font-mono text-[10px] text-titanium truncate shrink-0">
                      Razonamiento: {lastThought}
                    </p>
                  )}

                  <div className="flex-1 overflow-y-auto space-y-2 pr-1 select-text">
                    {conversationHistory.length === 0 ? (
                      <>
                        <p className="text-xs text-titanium-silver leading-relaxed">
                          “{transcript}”
                        </p>
                        <div className="h-[1px] bg-white/[0.07]" />
                        <p className="text-sm font-medium text-alabaster leading-relaxed">
                          {assistantReply}
                        </p>
                      </>
                    ) : (
                      conversationHistory.slice(-12).map((turn) => (
                        <div
                          key={turn.id}
                          className={`rounded-xl px-3 py-2 text-xs leading-relaxed ${
                            turn.role === 'user'
                              ? 'bg-white/[0.03] text-titanium-silver ml-6 border border-white/[0.06]'
                              : 'bg-obsidian/70 text-alabaster mr-3 border border-white/10'
                          }`}
                        >
                          <div className="flex items-center justify-between mb-0.5">
                            <span className="font-mono text-[9px] uppercase tracking-wider text-titanium">
                              {turn.role === 'user' ? 'Tú' : 'JARVIS'}
                            </span>
                            {turn.actionBadge && (
                              <span className="font-mono text-[9px] text-polestar-amber">
                                {turn.actionBadge}
                              </span>
                            )}
                          </div>
                          <p>{turn.content}</p>
                        </div>
                      ))
                    )}
                    <div ref={historyEndRef} />
                  </div>
                </div>

                {/* Quick Tactile Command Chips */}
                <div className="flex items-center gap-1.5 overflow-x-auto py-1 no-scrollbar">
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
                      className="shrink-0 text-[11px] px-3 py-1.5 rounded-full bg-white/[0.035] hover:bg-white/[0.08] border border-white/10 text-titanium-silver hover:text-alabaster transition-colors"
                    >
                      {chip}
                    </button>
                  ))}
                </div>
              </motion.div>
            )}

            {activeTab === 'ecosystem' && (
              <motion.div
                key="ecosystem-view"
                initial={{ opacity: 0, y: 6 }}
                animate={{ opacity: 1, y: 0 }}
                exit={{ opacity: 0, y: -6 }}
                transition={{ duration: 0.18 }}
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
                key="byok-view"
                initial={{ opacity: 0, y: 6 }}
                animate={{ opacity: 1, y: 0 }}
                exit={{ opacity: 0, y: -6 }}
                transition={{ duration: 0.18 }}
              >
                <ByokSettingsPanel
                  providers={providers}
                  onChangeProviders={handleUpdateProviders}
                />
              </motion.div>
            )}
          </AnimatePresence>
        </section>

        {/* Command Input Bar + Precision Monospace Telemetry Footer */}
        <footer className="px-5 pb-4 pt-2 border-t border-white/[0.07] space-y-2.5 bg-obsidian/45">
          <form onSubmit={handleSubmitForm} className="flex items-center gap-2">
            <button
              type="button"
              onClick={() => void toggleVoiceCapture()}
              className={`w-9 h-9 rounded-xl flex items-center justify-center border transition-colors shrink-0 ${
                coreState === 'listening'
                  ? 'bg-polestar-amber text-obsidian border-polestar-amber'
                  : 'bg-white/[0.05] hover:bg-white/[0.1] text-alabaster border-white/10'
              }`}
              title="Hablar con JARVIS"
            >
              {coreState === 'listening' ? (
                <MicOff className="w-4 h-4" />
              ) : (
                <Mic className="w-4 h-4" />
              )}
            </button>

            <input
              type="text"
              value={promptInput}
              onChange={(e) => setPromptInput(e.target.value)}
              placeholder="Ordena a JARVIS en esta PC o en tu Android..."
              className="flex-1 titanium-input rounded-xl px-3.5 py-2 text-xs placeholder:text-titanium/60"
            />

            <button
              type="submit"
              disabled={!promptInput.trim()}
              className="w-9 h-9 rounded-xl bg-alabaster text-obsidian hover:bg-white disabled:opacity-35 flex items-center justify-center transition-opacity shrink-0"
              title="Enviar orden"
            >
              <SendHorizontal className="w-4 h-4" />
            </button>
          </form>

          {/* Monospace Hardware Telemetry Strip */}
          <div className="flex items-center justify-between font-mono text-[10px] text-titanium">
            <div className="flex items-center gap-3">
              <span className="inline-flex items-center gap-1">
                <Cpu className="w-3 h-3 text-titanium-silver" />
                CPU {telemetry.cpu_percent.toFixed(1)}%
              </span>
              <span className="inline-flex items-center gap-1">
                <HardDrive className="w-3 h-3 text-titanium-silver" />
                RAM {telemetry.ram_used_gb}/{telemetry.ram_total_gb}GB
              </span>
              <span className="inline-flex items-center gap-1">
                <BatteryCharging className="w-3 h-3 text-titanium-silver" />
                {telemetry.battery_percent}%
              </span>
            </div>

            <div className="flex items-center gap-1.5">
              <span
                className={`w-1.5 h-1.5 rounded-full ${
                  telemetry.sidecarOnline ? 'bg-alabaster' : 'bg-polestar-amber'
                }`}
              />
              <span>
                {telemetry.sidecarOnline ? 'SIDECAR PY · ACTIVO' : 'WEB SANDBOX'}
              </span>
            </div>
          </div>
        </footer>
      </motion.main>
    </div>
  );
};

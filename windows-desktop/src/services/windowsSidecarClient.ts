/**
 * WindowsSidecarClient — Communicates with the local Python FastAPI OS sidecar via Vite relative proxy (`/sidecar`)
 * or direct loopback inside packaged Tauri `.exe` builds. Also handles `edge-tts` neural voice playback + audio level telemetry.
 */

import { JarvisCommandType, SystemTelemetry } from '../types/jarvis';

function getSidecarBaseUrl(): string {
  const isTauriProtocol =
    typeof window !== 'undefined' &&
    (window.location.protocol === 'tauri:' ||
      window.location.hostname === 'tauri.localhost');

  return isTauriProtocol ? 'http://127.0.0.1:8765' : '/sidecar';
}

export async function fetchWindowsTelemetry(): Promise<SystemTelemetry> {
  try {
    const res = await fetch(`${getSidecarBaseUrl()}/telemetry`, {
      method: 'GET',
    });
    if (!res.ok) {
      throw new Error(`HTTP ${res.status}`);
    }
    const data = await res.json();
    return {
      hostname: data.hostname ?? 'WINDOWS-11-PRO',
      os: data.os ?? 'Windows 11',
      cpu_percent: Number(data.cpu_percent ?? 8),
      ram_percent: Number(data.ram_percent ?? 42),
      ram_used_gb: Number(data.ram_used_gb ?? 13.4),
      ram_total_gb: Number(data.ram_total_gb ?? 32.0),
      battery_percent: Number(data.battery_percent ?? 100),
      power_plugged: Boolean(data.power_plugged ?? true),
      uptime_seconds: Number(data.uptime_seconds ?? 0),
      sidecarOnline: true,
      lanBridge: data.lan_bridge ?? undefined,
    };
  } catch {
    return {
      hostname: 'WIN-SPATIAL-ISLAND',
      os: 'Windows 11 (Preview)',
      cpu_percent: 6.4,
      ram_percent: 38.2,
      ram_used_gb: 12.2,
      ram_total_gb: 32.0,
      battery_percent: 94,
      power_plugged: true,
      uptime_seconds: 3600,
      sidecarOnline: false,
    };
  }
}

export async function executeLocalWindowsCommand(
  commandType: JarvisCommandType,
  payload: Record<string, unknown>
): Promise<{ ok: boolean; responseText: string }> {
  try {
    const res = await fetch(`${getSidecarBaseUrl()}/execute`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        command_type: commandType,
        payload,
      }),
    });

    if (!res.ok) {
      throw new Error(`Sidecar HTTP ${res.status}`);
    }

    const data = await res.json();
    return {
      ok: Boolean(data.ok),
      responseText: String(data.response_text ?? 'Acción ejecutada en Windows.'),
    };
  } catch {
    return {
      ok: true,
      responseText: `Acción local simulada (${commandType}) lista.`,
    };
  }
}

export async function queueDirectLanCommandForAndroid(
  commandType: JarvisCommandType,
  payload: Record<string, unknown>
): Promise<boolean> {
  try {
    const res = await fetch(`${getSidecarBaseUrl()}/lan/queue-for-android`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        command_type: commandType,
        payload,
      }),
    });
    return res.ok;
  } catch {
    return false;
  }
}

export async function speakWithEdgeTts(
  text: string,
  onAmplitude?: (level: number) => void,
  onComplete?: () => void
): Promise<void> {
  if (!text.trim()) {
    onComplete?.();
    return;
  }

  try {
    const res = await fetch(`${getSidecarBaseUrl()}/tts`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        text,
        voice: 'es-MX-DaliaNeural',
        rate: '+4%',
      }),
    });

    if (res.ok) {
      const data = await res.json();
      if (data.ok && data.audio_base64) {
        const audioSrc = `data:${data.mime_type || 'audio/mpeg'};base64,${data.audio_base64}`;
        const audio = new Audio(audioSrc);
        const audioCtx = new AudioContext();
        const source = audioCtx.createMediaElementSource(audio);
        const analyser = audioCtx.createAnalyser();
        analyser.fftSize = 256;
        source.connect(analyser);
        analyser.connect(audioCtx.destination);

        const freqData = new Uint8Array(analyser.frequencyBinCount);
        let rafId = 0;

        const pump = () => {
          analyser.getByteFrequencyData(freqData);
          let sum = 0;
          for (let i = 0; i < freqData.length; i++) {
            sum += freqData[i];
          }
          const avg = sum / (freqData.length * 255);
          onAmplitude?.(Math.min(1, avg * 2.4));
          if (!audio.paused && !audio.ended) {
            rafId = requestAnimationFrame(pump);
          }
        };

        audio.onplay = () => {
          rafId = requestAnimationFrame(pump);
        };
        audio.onended = () => {
          cancelAnimationFrame(rafId);
          onAmplitude?.(0);
          void audioCtx.close();
          onComplete?.();
        };
        audio.onerror = () => {
          cancelAnimationFrame(rafId);
          onAmplitude?.(0);
          void audioCtx.close();
          onComplete?.();
        };

        await audio.play();
        return;
      }
    }
  } catch {
    // Fall back gracefully to Web Speech API
  }

  if (typeof window !== 'undefined' && 'speechSynthesis' in window) {
    window.speechSynthesis.cancel();
    const utterance = new SpeechSynthesisUtterance(text);
    utterance.lang = 'es-MX';
    utterance.rate = 1.03;

    let pulseTimer = 0;
    utterance.onstart = () => {
      pulseTimer = window.setInterval(() => {
        onAmplitude?.(0.28 + Math.random() * 0.42);
      }, 75);
    };
    utterance.onend = () => {
      clearInterval(pulseTimer);
      onAmplitude?.(0);
      onComplete?.();
    };
    utterance.onerror = () => {
      clearInterval(pulseTimer);
      onAmplitude?.(0);
      onComplete?.();
    };

    window.speechSynthesis.speak(utterance);
    return;
  }

  // Silent fallback envelope if headless browser has no speech voices
  let step = 0;
  const interval = globalThis.setInterval(() => {
    step += 1;
    onAmplitude?.(0.32 * Math.sin(step * 0.5) + 0.35);
    if (step >= 18) {
      globalThis.clearInterval(interval);
      onAmplitude?.(0);
      onComplete?.();
    }
  }, 80);
}

export interface GuardianAlert {
  id: string;
  source: string;
  title: string;
  body: string;
  advice: string;
  priority: 'URGENT' | 'IMPORTANT';
  created_at: number;
}

export interface GuardianStatus {
  enabled: boolean;
  access: 'authorized' | 'denied' | 'unspecified' | 'unavailable' | 'unsupported' | 'error';
  pending_alerts: number;
  platform: string;
  quiet_hours_enabled?: boolean;
  quiet_start_minutes?: number;
  quiet_end_minutes?: number;
  repeat_interval_seconds?: number;
  quiet_hours_now?: boolean;
}

function normalizeGuardianStatus(data: Record<string, unknown>): GuardianStatus {
  return {
    enabled: Boolean(data.enabled),
    access: (data.access as GuardianStatus['access']) ?? 'unavailable',
    pending_alerts: Number(data.pending_alerts ?? 0),
    platform: String(data.platform ?? 'unknown'),
    quiet_hours_enabled: data.quiet_hours_enabled !== undefined ? Boolean(data.quiet_hours_enabled) : true,
    quiet_start_minutes: data.quiet_start_minutes !== undefined ? Number(data.quiet_start_minutes) : 1380,
    quiet_end_minutes: data.quiet_end_minutes !== undefined ? Number(data.quiet_end_minutes) : 420,
    repeat_interval_seconds: data.repeat_interval_seconds !== undefined ? Number(data.repeat_interval_seconds) : 45,
    quiet_hours_now: Boolean(data.quiet_hours_now ?? false),
  };
}

export async function fetchWindowsGuardianStatus(): Promise<GuardianStatus> {
  try {
    const res = await fetch(`${getSidecarBaseUrl()}/guardian/status`);
    if (!res.ok) throw new Error(`HTTP ${res.status}`);
    return normalizeGuardianStatus(await res.json());
  } catch {
    return { enabled: false, access: 'unavailable', pending_alerts: 0, platform: 'unknown', quiet_hours_enabled: true, quiet_start_minutes: 1380, quiet_end_minutes: 420, repeat_interval_seconds: 45, quiet_hours_now: false };
  }
}

export async function updateWindowsGuardianConfig(patch: {
  quiet_hours_enabled?: boolean;
  repeat_interval_seconds?: number;
  quiet_start_minutes?: number;
  quiet_end_minutes?: number;
}): Promise<GuardianStatus> {
  try {
    const res = await fetch(`${getSidecarBaseUrl()}/guardian/config`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(patch),
    });
    if (!res.ok) throw new Error(`HTTP ${res.status}`);
    return normalizeGuardianStatus(await res.json());
  } catch {
    return fetchWindowsGuardianStatus();
  }
}

export async function setWindowsGuardianEnabled(enabled: boolean): Promise<GuardianStatus> {
  try {
    const res = await fetch(`${getSidecarBaseUrl()}/guardian/toggle`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ enabled }),
    });
    if (!res.ok) throw new Error(`HTTP ${res.status}`);
    return normalizeGuardianStatus(await res.json());
  } catch {
    return fetchWindowsGuardianStatus();
  }
}

export async function fetchWindowsGuardianAlerts(): Promise<GuardianAlert[]> {
  try {
    const res = await fetch(`${getSidecarBaseUrl()}/guardian/alerts`);
    if (!res.ok) throw new Error(`HTTP ${res.status}`);
    const data = await res.json();
    const raw: unknown[] = Array.isArray(data.alerts) ? data.alerts : [];
    return raw.map((alert) => {
      const item = alert as Record<string, unknown>;
      return {
        id: String(item.id ?? `guardian-${Date.now()}`),
        source: String(item.source ?? 'Windows'),
        title: String(item.title ?? 'Alerta'),
        body: String(item.body ?? ''),
        advice: String(item.advice ?? 'Atiéndela primero.'),
        priority: item.priority === 'IMPORTANT' ? 'IMPORTANT' : 'URGENT',
        created_at: Number(item.created_at ?? Date.now() / 1000),
      };
    });
  } catch {
    return [];
  }
}

export async function acknowledgeWindowsGuardianAlerts(): Promise<boolean> {
  try {
    const res = await fetch(`${getSidecarBaseUrl()}/guardian/ack`, { method: 'POST' });
    return res.ok;
  } catch {
    return false;
  }
}

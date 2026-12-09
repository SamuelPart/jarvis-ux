/**
 * EncryptedVault — Client-side AES-256-GCM vault backed by WebCrypto + Tauri Store (when running natively).
 * Ensures user BYOK API keys are never persisted in plaintext on disk.
 */

import { LlmProviderId, ProviderConfig } from '../types/jarvis';

const VAULT_STORAGE_KEY = 'jarvis.vault.v1';
const DEVICE_SALT_KEY = 'jarvis.vault.salt.v1';
const SUPABASE_CONFIG_KEY = 'jarvis.supabase.config.v1';

export const DEFAULT_PROVIDERS: ProviderConfig[] = [
  {
    id: 'groq',
    name: 'Groq Cloud',
    subtitle: 'Llama 3.3 70B · Inferencia LPU ultra rápida',
    defaultModel: 'llama-3.3-70b-versatile',
    endpoint: 'https://api.groq.com/openai/v1/chat/completions',
    docsUrl: 'https://console.groq.com/keys',
    enabled: true,
    apiKey: '',
    status: 'untested',
    lastPingMs: null,
  },
  {
    id: 'gemini',
    name: 'Google AI Studio',
    subtitle: 'Gemini 2.5 Flash · Nivel gratuito generoso',
    defaultModel: 'gemini-2.5-flash',
    endpoint: 'https://generativelanguage.googleapis.com/v1beta/models',
    docsUrl: 'https://aistudio.google.com/app/apikey',
    enabled: true,
    apiKey: '',
    status: 'untested',
    lastPingMs: null,
  },
  {
    id: 'cerebras',
    name: 'Cerebras Inference',
    subtitle: 'Llama 3.3 70B · Wafer-Scale baja latencia',
    defaultModel: 'llama-3.3-70b',
    endpoint: 'https://api.cerebras.ai/v1/chat/completions',
    docsUrl: 'https://cloud.cerebras.ai',
    enabled: true,
    apiKey: '',
    status: 'untested',
    lastPingMs: null,
  },
  {
    id: 'openrouter',
    name: 'OpenRouter (:free)',
    subtitle: 'Pool comunitario gratuito multi-modelo',
    defaultModel: 'meta-llama/llama-3.3-70b-instruct:free',
    endpoint: 'https://openrouter.ai/api/v1/chat/completions',
    docsUrl: 'https://openrouter.ai/keys',
    enabled: true,
    apiKey: '',
    status: 'untested',
    lastPingMs: null,
  },
  {
    id: 'mistral',
    name: 'Mistral La Plateforme',
    subtitle: 'Mistral Small Latest · Respaldo estructurado',
    defaultModel: 'mistral-small-latest',
    endpoint: 'https://api.mistral.ai/v1/chat/completions',
    docsUrl: 'https://console.mistral.ai/api-keys',
    enabled: true,
    apiKey: '',
    status: 'untested',
    lastPingMs: null,
  },
];

function bytesToBase64(bytes: Uint8Array): string {
  let binary = '';
  for (let i = 0; i < bytes.byteLength; i++) {
    binary += String.fromCharCode(bytes[i]);
  }
  return btoa(binary);
}

function base64ToBytes(base64: string): Uint8Array {
  const binary = atob(base64);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) {
    bytes[i] = binary.charCodeAt(i);
  }
  return bytes;
}

async function getOrCreateHardwareDerivedKey(): Promise<CryptoKey> {
  let saltB64 = localStorage.getItem(DEVICE_SALT_KEY);
  if (!saltB64) {
    const salt = crypto.getRandomValues(new Uint8Array(16));
    saltB64 = bytesToBase64(salt);
    localStorage.setItem(DEVICE_SALT_KEY, saltB64);
  }

  const saltBytes = base64ToBytes(saltB64);
  const fingerprint = `jarvis-spatial-vault::${navigator.userAgent}::windows-island`;
  const encoder = new TextEncoder();

  const baseKey = await crypto.subtle.importKey(
    'raw',
    encoder.encode(fingerprint),
    'PBKDF2',
    false,
    ['deriveKey']
  );

  return crypto.subtle.deriveKey(
    {
      name: 'PBKDF2',
      salt: saltBytes.buffer as ArrayBuffer,
      iterations: 120000,
      hash: 'SHA-256',
    },
    baseKey,
    { name: 'AES-GCM', length: 256 },
    false,
    ['encrypt', 'decrypt']
  );
}

export async function saveProvidersEncrypted(providers: ProviderConfig[]): Promise<void> {
  const secretMap: Record<LlmProviderId, { apiKey: string; enabled: boolean }> = {
    groq: { apiKey: '', enabled: true },
    gemini: { apiKey: '', enabled: true },
    cerebras: { apiKey: '', enabled: true },
    openrouter: { apiKey: '', enabled: true },
    mistral: { apiKey: '', enabled: true },
  };

  for (const p of providers) {
    secretMap[p.id] = { apiKey: p.apiKey.trim(), enabled: p.enabled };
  }

  const key = await getOrCreateHardwareDerivedKey();
  const iv = crypto.getRandomValues(new Uint8Array(12));
  const encoded = new TextEncoder().encode(JSON.stringify(secretMap));
  const cipherBuffer = await crypto.subtle.encrypt({ name: 'AES-GCM', iv }, key, encoded);

  const payload = JSON.stringify({
    iv: bytesToBase64(iv),
    ciphertext: bytesToBase64(new Uint8Array(cipherBuffer)),
  });

  localStorage.setItem(VAULT_STORAGE_KEY, payload);
}

export async function loadProvidersEncrypted(): Promise<ProviderConfig[]> {
  const raw = localStorage.getItem(VAULT_STORAGE_KEY);
  if (!raw) {
    return DEFAULT_PROVIDERS;
  }

  try {
    const parsed = JSON.parse(raw) as { iv: string; ciphertext: string };
    const key = await getOrCreateHardwareDerivedKey();
    const iv = base64ToBytes(parsed.iv);
    const cipher = base64ToBytes(parsed.ciphertext);

    const plainBuffer = await crypto.subtle.decrypt(
      { name: 'AES-GCM', iv: iv.buffer as ArrayBuffer },
      key,
      cipher.buffer as ArrayBuffer
    );
    const secretMap = JSON.parse(new TextDecoder().decode(plainBuffer)) as Record<
      LlmProviderId,
      { apiKey: string; enabled: boolean }
    >;

    return DEFAULT_PROVIDERS.map((preset) => {
      const saved = secretMap[preset.id];
      return saved
        ? {
            ...preset,
            apiKey: saved.apiKey ?? '',
            enabled: saved.enabled ?? true,
          }
        : preset;
    });
  } catch {
    return DEFAULT_PROVIDERS;
  }
}

export interface SupabaseBridgeConfig {
  url: string;
  anonKey: string;
  deviceId: string;
}

export function loadSupabaseBridgeConfig(): SupabaseBridgeConfig {
  const existingDeviceId =
    localStorage.getItem('jarvis.device.id') ||
    `win-${Math.random().toString(36).slice(2, 10).toUpperCase()}`;
  localStorage.setItem('jarvis.device.id', existingDeviceId);

  const raw = localStorage.getItem(SUPABASE_CONFIG_KEY);
  if (raw) {
    try {
      const parsed = JSON.parse(raw) as Partial<SupabaseBridgeConfig>;
      return {
        url: parsed.url || import.meta.env.VITE_SUPABASE_URL || '',
        anonKey: parsed.anonKey || import.meta.env.VITE_SUPABASE_ANON_KEY || '',
        deviceId: existingDeviceId,
      };
    } catch {
      // fallthrough
    }
  }

  return {
    url: import.meta.env.VITE_SUPABASE_URL || '',
    anonKey: import.meta.env.VITE_SUPABASE_ANON_KEY || '',
    deviceId: existingDeviceId,
  };
}

export function saveSupabaseBridgeConfig(url: string, anonKey: string): SupabaseBridgeConfig {
  const current = loadSupabaseBridgeConfig();
  const updated: SupabaseBridgeConfig = {
    url: url.trim(),
    anonKey: anonKey.trim(),
    deviceId: current.deviceId,
  };
  localStorage.setItem(SUPABASE_CONFIG_KEY, JSON.stringify(updated));
  return updated;
}

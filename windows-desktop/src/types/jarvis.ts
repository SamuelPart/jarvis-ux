export type JarvisCoreState =
  | 'idle'
  | 'listening'
  | 'thinking'
  | 'speaking'
  | 'remote_sync';

export type LlmProviderId =
  | 'groq'
  | 'gemini'
  | 'cerebras'
  | 'openrouter'
  | 'mistral';

export type DevicePlatform = 'ANDROID' | 'WINDOWS';

export type JarvisCommandType =
  | 'OPEN_URL'
  | 'OPEN_APP'
  | 'TYPE_TEXT'
  | 'MEDIA_CONTROL'
  | 'SET_VOLUME'
  | 'SYSTEM_POWER'
  | 'GET_TELEMETRY'
  | 'SET_ALARM'
  | 'MAKE_CALL'
  | 'OPEN_MAPS'
  | 'SEND_MESSAGE'
  | 'SCREEN_TAP'
  | 'SCREEN_SWIPE'
  | 'SYSTEM_NAV'
  | 'READ_SCREEN'
  | 'SPEAK_TEXT';

export interface ProviderConfig {
  id: LlmProviderId;
  name: string;
  subtitle: string;
  defaultModel: string;
  endpoint: string;
  docsUrl: string;
  enabled: boolean;
  apiKey: string;
  lastPingMs?: number | null;
  status?: 'untested' | 'healthy' | 'rate_limited' | 'error';
  lastError?: string;
}

export interface ConversationTurn {
  id: string;
  role: 'user' | 'assistant';
  content: string;
  timestamp: string;
  provider?: string;
  actionBadge?: string;
}

export interface JarvisStructuredIntent {
  thought?: string;
  spoken_reply: string;
  memory_fact?: string | null;
  execution_scope: 'LOCAL' | 'REMOTE' | 'NONE';
  target_device: DevicePlatform;
  command_type: JarvisCommandType;
  payload: Record<string, unknown>;
}

export interface RouterCompletionResult {
  intent: JarvisStructuredIntent;
  providerUsed: LlmProviderId | 'local-fallback';
  providerLabel: string;
  modelUsed: string;
  latencyMs: number;
  failoverTrail: Array<{
    provider: LlmProviderId;
    reason: string;
  }>;
}

export interface DeviceCommandRecord {
  id: string;
  user_id: string;
  source_device: DevicePlatform;
  target_device: DevicePlatform;
  command_type: JarvisCommandType;
  payload_json: Record<string, unknown>;
  status: 'PENDING' | 'DELIVERED' | 'EXECUTING' | 'COMPLETED' | 'FAILED';
  response_text?: string | null;
  provider_used?: string | null;
  latency_ms?: number | null;
  created_at: string;
  executed_at?: string | null;
}

export interface ConnectedDeviceRecord {
  id: string;
  user_id: string;
  device_key: string;
  device_name: string;
  platform: DevicePlatform;
  is_online: boolean;
  app_version: string;
  telemetry_json: Record<string, unknown>;
  last_seen_at: string;
}

export interface LanPairingStatus {
  lan_ip: string;
  port: number;
  pin: string;
  qr_payload: string;
  android_connected: boolean;
  android_device_name: string;
}

export interface SystemTelemetry {
  hostname: string;
  os: string;
  cpu_percent: number;
  ram_percent: number;
  ram_used_gb: number;
  ram_total_gb: number;
  battery_percent: number;
  power_plugged: boolean;
  uptime_seconds: number;
  sidecarOnline: boolean;
  lanBridge?: LanPairingStatus;
}

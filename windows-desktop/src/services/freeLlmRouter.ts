/**
 * FreeLlmRouter — Multi-provider BYOK AI engine with automatic 429/503/timeout failover
 * and deterministic JSON intent routing across WINDOWS <-> ANDROID.
 */

import {
  DevicePlatform,
  JarvisStructuredIntent,
  LlmProviderId,
  ProviderConfig,
  RouterCompletionResult,
} from '../types/jarvis';

const REQUEST_TIMEOUT_MS = 11000;

function buildSystemPrompt(currentPlatform: DevicePlatform): string {
  return `Eres JARVIS, un asistente ejecutivo de ingeniería de precisión conectado simultáneamente a un teléfono ANDROID y una estación WINDOWS 11.
Dispositivo actual desde donde habla el usuario: ${currentPlatform}.

Responde SIEMPRE con un objeto JSON válido sin bloques markdown adicionales, siguiendo exactamente este esquema:
{
  "spoken_reply": "Respuesta breve, serena y natural en español (máximo 22 palabras).",
  "execution_scope": "LOCAL" | "REMOTE" | "NONE",
  "target_device": "WINDOWS" | "ANDROID",
  "command_type": "OPEN_URL" | "OPEN_APP" | "TYPE_TEXT" | "MEDIA_CONTROL" | "SET_VOLUME" | "SYSTEM_POWER" | "GET_TELEMETRY" | "SET_ALARM" | "MAKE_CALL" | "OPEN_MAPS" | "SEND_MESSAGE" | "SPEAK_TEXT",
  "payload": {}
}

Reglas de enrutamiento:
1. Si el usuario menciona explícitamente "en mi PC", "en mi computadora", "en Windows", "en el escritorio":
   - target_device = "WINDOWS"
   - execution_scope = "${currentPlatform === 'WINDOWS' ? 'LOCAL' : 'REMOTE'}"
2. Si el usuario menciona "en mi celular", "en mi teléfono", "en Android", "pon una alarma", "llama a":
   - target_device = "ANDROID"
   - execution_scope = "${currentPlatform === 'ANDROID' ? 'LOCAL' : 'REMOTE'}"
3. Ejemplos de payload según command_type:
   - OPEN_URL: {"url": "https://youtube.com"}
   - OPEN_APP: {"app_name": "chrome"}
   - TYPE_TEXT: {"text": "texto dictado"}
   - MEDIA_CONTROL: {"action": "play_pause" | "next" | "previous" | "mute"}
   - SET_VOLUME: {"level": 65}
   - SYSTEM_POWER: {"action": "lock" | "shutdown" | "restart" | "cancel", "confirmed": true}
   - GET_TELEMETRY: {}
   - SET_ALARM: {"hour": 7, "minute": 30, "label": "Revisión"}
   - OPEN_MAPS: {"query": "cafeterías cercanas"}
   - SPEAK_TEXT: {"text": "respuesta conversacional"}`;
}

function extractJsonObject(raw: string): JarvisStructuredIntent {
  const trimmed = raw.trim();
  const start = trimmed.indexOf('{');
  const end = trimmed.lastIndexOf('}');
  if (start === -1 || end === -1 || end <= start) {
    throw new Error('Respuesta sin JSON válido');
  }

  const parsed = JSON.parse(trimmed.slice(start, end + 1)) as Partial<JarvisStructuredIntent>;
  return {
    spoken_reply:
      typeof parsed.spoken_reply === 'string' && parsed.spoken_reply.trim()
        ? parsed.spoken_reply.trim()
        : 'Orden procesada.',
    execution_scope:
      parsed.execution_scope === 'LOCAL' ||
      parsed.execution_scope === 'REMOTE' ||
      parsed.execution_scope === 'NONE'
        ? parsed.execution_scope
        : 'NONE',
    target_device: parsed.target_device === 'ANDROID' ? 'ANDROID' : 'WINDOWS',
    command_type: parsed.command_type ?? 'SPEAK_TEXT',
    payload:
      parsed.payload && typeof parsed.payload === 'object'
        ? (parsed.payload as Record<string, unknown>)
        : {},
  };
}

const MODEL_FALLBACKS: Record<LlmProviderId, string[]> = {
  groq: [
    'meta-llama/llama-4-scout-17b-16e-instruct',
    'openai/gpt-oss-120b',
    'openai/gpt-oss-20b',
    'qwen/qwen3-32b',
    'llama-3.3-70b-versatile',
  ],
  gemini: ['gemini-2.5-flash', 'gemini-2.5-flash-lite', 'gemini-flash-latest'],
  cerebras: ['llama3.1-8b', 'qwen-3-32b', 'llama-3.3-70b'],
  openrouter: [
    'openrouter/free',
    'meta-llama/llama-3.3-70b-instruct:free',
    'google/gemma-3-27b-it:free',
  ],
  mistral: ['mistral-small-latest', 'open-mistral-nemo'],
};

const MODELS_LIST_ENDPOINTS: Partial<Record<LlmProviderId, string>> = {
  groq: 'https://api.groq.com/openai/v1/models',
  cerebras: 'https://api.cerebras.ai/v1/models',
  mistral: 'https://api.mistral.ai/v1/models',
};

async function discoverLiveChatModel(
  provider: ProviderConfig
): Promise<string | null> {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), 7000);
  try {
    const isTauriProtocol =
      typeof window !== 'undefined' &&
      (window.location.protocol === 'tauri:' ||
        window.location.hostname === 'tauri.localhost');
    const proxyEndpoint = isTauriProtocol
      ? 'http://127.0.0.1:8765/llm-proxy'
      : '/sidecar/llm-proxy';

    if (provider.id === 'gemini') {
      const url = `${provider.endpoint}?key=${encodeURIComponent(provider.apiKey.trim())}`;
      const res = await fetch(proxyEndpoint, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        signal: controller.signal,
        body: JSON.stringify({ url, method: 'GET', headers: {} }),
      });
      if (!res.ok) return null;
      const wrapped = await res.json();
      const models = (wrapped?.data?.models ?? []) as Array<{
        name?: string;
        supportedGenerationMethods?: string[];
      }>;
      const preferred = models.find(
        (m) =>
          m.name?.includes('flash') &&
          m.supportedGenerationMethods?.includes('generateContent')
      ) ?? models.find((m) => m.supportedGenerationMethods?.includes('generateContent'));
      return preferred?.name ? preferred.name.replace(/^models\//, '') : null;
    }

    const listUrl = MODELS_LIST_ENDPOINTS[provider.id];
    if (!listUrl) return null;

    const res = await fetch(proxyEndpoint, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      signal: controller.signal,
      body: JSON.stringify({
        url: listUrl,
        method: 'GET',
        headers: { Authorization: `Bearer ${provider.apiKey.trim()}` },
      }),
    });
    if (!res.ok) return null;
    const wrapped = await res.json();
    const list = (wrapped?.data?.data ?? []) as Array<{ id?: string }>;
    const chatModels = list
      .map((m) => m.id ?? '')
      .filter(
        (id) =>
          id &&
          !id.includes('whisper') &&
          !id.includes('tts') &&
          !id.includes('playai') &&
          !id.includes('guard') &&
          !id.includes('embed') &&
          !id.includes('moderation')
      );
    return chatModels[0] ?? null;
  } catch {
    return null;
  } finally {
    clearTimeout(timer);
  }
}

export function detectKeyProviderMismatch(
  slotId: LlmProviderId,
  apiKey: string
): string | null {
  const k = apiKey.trim();
  if (!k) return null;
  if (k.startsWith('gsk_') && slotId !== 'groq') {
    return 'Esta clave empieza con "gsk_" (pertenece a Groq Cloud). Pégala en la tarjeta 01 · Groq Cloud.';
  }
  if (k.startsWith('AIza') && slotId !== 'gemini') {
    return 'Esta clave empieza con "AIza" (pertenece a Google AI Studio / Gemini). Pégala en la tarjeta 02 · Google AI Studio.';
  }
  if (k.startsWith('sk-or-') && slotId !== 'openrouter') {
    return 'Esta clave empieza con "sk-or-" (pertenece a OpenRouter). Pégala en la tarjeta 04 · OpenRouter.';
  }
  if (k.startsWith('csk-') && slotId !== 'cerebras') {
    return 'Esta clave empieza con "csk-" (pertenece a Cerebras). Pégala en la tarjeta 03 · Cerebras.';
  }
  return null;
}

async function postJsonViaLocalSidecarOrBrowser(
  targetUrl: string,
  headers: Record<string, string>,
  body: Record<string, unknown>,
  signal: AbortSignal
): Promise<Record<string, unknown>> {
  const isTauriProtocol =
    typeof window !== 'undefined' &&
    (window.location.protocol === 'tauri:' ||
      window.location.hostname === 'tauri.localhost');
  const proxyEndpoint = isTauriProtocol
    ? 'http://127.0.0.1:8765/llm-proxy'
    : '/sidecar/llm-proxy';

  // 1. Try local Python Sidecar bridge first (eliminates browser CORS blocks completely)
  try {
    const proxyRes = await fetch(proxyEndpoint, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      signal,
      body: JSON.stringify({
        url: targetUrl,
        headers,
        body,
      }),
    });

    if (proxyRes.ok) {
      const wrapped = (await proxyRes.json()) as {
        ok?: boolean;
        status?: number;
        error?: string;
        data?: Record<string, unknown>;
      };
      if (wrapped.ok && wrapped.data) {
        return wrapped.data;
      }
      if (wrapped.error) {
        throw new Error(wrapped.error);
      }
    }
  } catch (proxyErr) {
    // If Python returned an explicit provider HTTP error (401, 404, 429), surface it immediately
    if (proxyErr instanceof Error && proxyErr.message.startsWith('HTTP ')) {
      throw proxyErr;
    }
    // Otherwise fall back to direct browser fetch (e.g. if sidecar is offline)
  }

  // 2. Direct browser fetch fallback
  const directRes = await fetch(targetUrl, {
    method: 'POST',
    headers,
    signal,
    body: JSON.stringify(body),
  });

  if (!directRes.ok) {
    const rawErr = await directRes.text().catch(() => '');
    throw new Error(`HTTP ${directRes.status}${rawErr ? `: ${rawErr.slice(0, 120)}` : ''}`);
  }

  return (await directRes.json()) as Record<string, unknown>;
}

async function callSingleProviderWithModel(
  provider: ProviderConfig,
  modelName: string,
  userPrompt: string,
  currentPlatform: DevicePlatform
): Promise<{ intent: JarvisStructuredIntent; latencyMs: number; modelUsed: string }> {
  const started = performance.now();
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), REQUEST_TIMEOUT_MS);

  try {
    if (provider.id === 'gemini') {
      const url = `${provider.endpoint}/${modelName}:generateContent?key=${encodeURIComponent(
        provider.apiKey.trim()
      )}`;
      const data = await postJsonViaLocalSidecarOrBrowser(
        url,
        { 'Content-Type': 'application/json' },
        {
          systemInstruction: {
            parts: [{ text: buildSystemPrompt(currentPlatform) }],
          },
          contents: [
            {
              role: 'user',
              parts: [{ text: userPrompt }],
            },
          ],
          generationConfig: {
            temperature: 0.15,
            responseMimeType: 'application/json',
          },
        },
        controller.signal
      );

      const candidates = data.candidates as
        | Array<{ content?: { parts?: Array<{ text?: string }> } }>
        | undefined;
      const content: string = candidates?.[0]?.content?.parts?.[0]?.text ?? '';
      return {
        intent: extractJsonObject(content),
        latencyMs: Math.round(performance.now() - started),
        modelUsed: modelName,
      };
    }

    // OpenAI-compatible chat completions (Groq, Cerebras, OpenRouter, Mistral)
    const headers: Record<string, string> = {
      'Content-Type': 'application/json',
      Authorization: `Bearer ${provider.apiKey.trim()}`,
    };
    if (provider.id === 'openrouter') {
      headers['HTTP-Referer'] = 'https://github.com/SamuelPart/jarvis-ux';
      headers['X-Title'] = 'JARVIS Spatial Ecosystem';
    }

    const body: Record<string, unknown> = {
      model: modelName,
      temperature: 0.15,
      messages: [
        { role: 'system', content: buildSystemPrompt(currentPlatform) },
        { role: 'user', content: userPrompt },
      ],
    };

    if (provider.id === 'groq' || provider.id === 'mistral') {
      body.response_format = { type: 'json_object' };
    }

    const data = await postJsonViaLocalSidecarOrBrowser(
      provider.endpoint,
      headers,
      body,
      controller.signal
    );

    const choices = data.choices as
      | Array<{ message?: { content?: string } }>
      | undefined;
    const content: string = choices?.[0]?.message?.content ?? '';
    return {
      intent: extractJsonObject(content),
      latencyMs: Math.round(performance.now() - started),
      modelUsed: modelName,
    };
  } finally {
    clearTimeout(timer);
  }
}

async function callSingleProvider(
  provider: ProviderConfig,
  userPrompt: string,
  currentPlatform: DevicePlatform
): Promise<{ intent: JarvisStructuredIntent; latencyMs: number; modelUsed: string }> {
  const mismatch = detectKeyProviderMismatch(provider.id, provider.apiKey);
  if (mismatch) {
    throw new Error(mismatch);
  }

  const candidateModels = Array.from(
    new Set([provider.defaultModel, ...(MODEL_FALLBACKS[provider.id] ?? [])])
  );

  let lastError: unknown = null;
  for (const model of candidateModels) {
    try {
      return await callSingleProviderWithModel(provider, model, userPrompt, currentPlatform);
    } catch (err) {
      lastError = err;
      const msg = err instanceof Error ? err.message : '';
      // Retry next model in same provider when model slug returns 404 or 400
    if (msg.includes('404') || msg.includes('400')) {
        continue;
      }
      throw err;
    }
  }

  // Dynamic self-healing discovery: query `/models` for whatever chat model is currently active on the user's account
  const discoveredModel = await discoverLiveChatModel(provider);
  if (discoveredModel && !candidateModels.includes(discoveredModel)) {
    return await callSingleProviderWithModel(
      provider,
      discoveredModel,
      userPrompt,
      currentPlatform
    );
  }

  throw lastError instanceof Error ? lastError : new Error('HTTP 404');
}

/**
 * Deterministic local parser used when user tests JARVIS before adding BYOK keys,
 * or if every remote provider is offline. Keeps voice commands immediately responsive.
 */
export function buildDeterministicLocalIntent(
  userPrompt: string,
  currentPlatform: DevicePlatform
): JarvisStructuredIntent {
  const lower = userPrompt.toLowerCase().trim();
  const mentionsAndroid =
    lower.includes('celular') ||
    lower.includes('teléfono') ||
    lower.includes('telefono') ||
    lower.includes('android') ||
    lower.includes('móvil');
  const mentionsPc =
    lower.includes('pc') ||
    lower.includes('computadora') ||
    lower.includes('ordenador') ||
    lower.includes('windows') ||
    lower.includes('escritorio');

  const targetDevice: DevicePlatform = mentionsAndroid
    ? 'ANDROID'
    : mentionsPc
      ? 'WINDOWS'
      : currentPlatform;

  const scope: 'LOCAL' | 'REMOTE' =
    targetDevice === currentPlatform ? 'LOCAL' : 'REMOTE';

  if (lower.includes('youtube')) {
    return {
      spoken_reply:
        scope === 'REMOTE'
          ? `Enviando apertura de YouTube a ${targetDevice === 'WINDOWS' ? 'tu PC' : 'tu Android'}.`
          : 'Abriendo YouTube ahora mismo.',
      execution_scope: scope,
      target_device: targetDevice,
      command_type: 'OPEN_URL',
      payload: { url: 'https://www.youtube.com' },
    };
  }

  if (lower.includes('github')) {
    return {
      spoken_reply: 'Abriendo GitHub en el navegador.',
      execution_scope: scope,
      target_device: targetDevice,
      command_type: 'OPEN_URL',
      payload: { url: 'https://github.com' },
    };
  }

  const appCandidates = ['chrome', 'spotify', 'vscode', 'notepad', 'calculadora', 'explorer', 'edge'];
  for (const app of appCandidates) {
    if (lower.includes(app)) {
      return {
        spoken_reply:
          scope === 'REMOTE'
            ? `Despachando apertura de ${app.toUpperCase()} hacia ${targetDevice}.`
            : `Iniciando ${app} en el sistema.`,
        execution_scope: scope,
        target_device: targetDevice,
        command_type: 'OPEN_APP',
        payload: { app_name: app },
      };
    }
  }

  if (lower.startsWith('escribe ') || lower.includes('escribe esto')) {
    const cleaned = userPrompt
      .replace(/^(jarvis[, ]*)?(escribe( esto)?( en mi pc)?[: ]*)/i, '')
      .trim();
    return {
      spoken_reply: 'Transcribiendo texto en la ventana activa.',
      execution_scope: scope,
      target_device: 'WINDOWS',
      command_type: 'TYPE_TEXT',
      payload: { text: cleaned || 'Hola desde JARVIS Spatial Bridge.' },
    };
  }

  if (lower.includes('bloquea') || lower.includes('bloquear')) {
    return {
      spoken_reply: 'Bloqueando estación de trabajo Windows.',
      execution_scope: currentPlatform === 'WINDOWS' ? 'LOCAL' : 'REMOTE',
      target_device: 'WINDOWS',
      command_type: 'SYSTEM_POWER',
      payload: { action: 'lock', confirmed: true },
    };
  }

  if (lower.includes('apaga') && (lower.includes('pc') || lower.includes('computadora'))) {
    return {
      spoken_reply: 'Secuencia de apagado seguro enviada a tu computadora.',
      execution_scope: currentPlatform === 'WINDOWS' ? 'LOCAL' : 'REMOTE',
      target_device: 'WINDOWS',
      command_type: 'SYSTEM_POWER',
      payload: { action: 'shutdown', confirmed: true },
    };
  }

  if (lower.includes('alarma')) {
    return {
      spoken_reply: 'Programando alarma sincronizada en tu dispositivo Android.',
      execution_scope: currentPlatform === 'ANDROID' ? 'LOCAL' : 'REMOTE',
      target_device: 'ANDROID',
      command_type: 'SET_ALARM',
      payload: { hour: 7, minute: 30, label: 'JARVIS' },
    };
  }

  if (
    lower.includes('telemetría') ||
    lower.includes('telemetria') ||
    lower.includes('cpu') ||
    lower.includes('batería') ||
    lower.includes('estado del sistema')
  ) {
    return {
      spoken_reply: 'Consultando telemetría de hardware en tiempo real.',
      execution_scope: scope,
      target_device: targetDevice,
      command_type: 'GET_TELEMETRY',
      payload: {},
    };
  }

  return {
    spoken_reply:
      'Sistema en línea. Configura una clave gratuita en el panel Motor IA para razonamiento generativo completo o dicta un comando directo.',
    execution_scope: 'NONE',
    target_device: currentPlatform,
    command_type: 'SPEAK_TEXT',
    payload: { text: userPrompt },
  };
}

export async function routeJarvisPrompt(
  userPrompt: string,
  providers: ProviderConfig[],
  currentPlatform: DevicePlatform = 'WINDOWS'
): Promise<RouterCompletionResult> {
  const activeProviders = providers.filter(
    (p) => p.enabled && p.apiKey.trim().length > 8
  );

  const failoverTrail: Array<{ provider: LlmProviderId; reason: string }> = [];

  for (const provider of activeProviders) {
    try {
      const { intent, latencyMs, modelUsed } = await callSingleProvider(
        provider,
        userPrompt,
        currentPlatform
      );
      return {
        intent,
        providerUsed: provider.id,
        providerLabel: provider.name,
        modelUsed,
        latencyMs,
        failoverTrail,
      };
    } catch (err) {
      const reason = err instanceof Error ? err.message : 'Timeout / Red';
      failoverTrail.push({ provider: provider.id, reason });
      // Automatic rotation continues seamlessly to the next active provider
    }
  }

  const started = performance.now();
  const fallbackIntent = buildDeterministicLocalIntent(userPrompt, currentPlatform);
  return {
    intent: fallbackIntent,
    providerUsed: 'local-fallback',
    providerLabel: activeProviders.length > 0 ? 'Local Reflex (Failover)' : 'Local Reflex Engine',
    modelUsed: 'deterministic-intent-v1',
    latencyMs: Math.max(4, Math.round(performance.now() - started)),
    failoverTrail,
  };
}

export async function pingProviderLatency(
  provider: ProviderConfig
): Promise<{ ok: boolean; latencyMs: number; status: ProviderConfig['status']; error?: string }> {
  if (!provider.apiKey.trim()) {
    return {
      ok: false,
      latencyMs: 0,
      status: 'error',
      error: 'Ingresa una API Key válida primero.',
    };
  }

  const started = performance.now();
  try {
    const res = await callSingleProvider(
      provider,
      'Hola Jarvis, confirma conexión en formato json.',
      'WINDOWS'
    );
    return {
      ok: true,
      latencyMs: res.latencyMs,
      status: 'healthy',
    };
  } catch (err) {
    const elapsed = Math.round(performance.now() - started);
    let msg = err instanceof Error ? err.message : 'Error de red';
    if (msg.includes('402') || msg.includes('billing_no_api_budget')) {
      msg =
        'En Mistral falta activar el plan gratuito "Experiment" (0 USD) en console.mistral.ai/billing, o desactiva esta casilla.';
    }
    const isRateLimited = msg.includes('429');
    return {
      ok: false,
      latencyMs: elapsed,
      status: isRateLimited ? 'rate_limited' : 'error',
      error: msg,
    };
  }
}

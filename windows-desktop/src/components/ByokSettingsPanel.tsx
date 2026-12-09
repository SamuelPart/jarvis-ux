import React, { useState } from 'react';
import { motion } from 'framer-motion';
import {
  Activity,
  CheckCircle2,
  ExternalLink,
  Eye,
  EyeOff,
  KeyRound,
  ShieldCheck,
  Sparkles,
} from 'lucide-react';
import { LlmProviderId, ProviderConfig } from '../types/jarvis';
import { pingProviderLatency } from '../services/freeLlmRouter';

interface ByokSettingsPanelProps {
  providers: ProviderConfig[];
  onChangeProviders: (updated: ProviderConfig[]) => void;
}

export const ByokSettingsPanel: React.FC<ByokSettingsPanelProps> = ({
  providers,
  onChangeProviders,
}) => {
  const [testingId, setTestingId] = useState<LlmProviderId | null>(null);
  const [visibleKeys, setVisibleKeys] = useState<Record<string, boolean>>({});

  const updateProvider = (
    id: LlmProviderId,
    patch: Partial<ProviderConfig>
  ) => {
    const next = providers.map((p) => (p.id === id ? { ...p, ...patch } : p));
    onChangeProviders(next);
  };

  const handlePing = async (provider: ProviderConfig) => {
    setTestingId(provider.id);
    const result = await pingProviderLatency(provider);
    updateProvider(provider.id, {
      lastPingMs: result.latencyMs,
      status: result.status,
      lastError: result.error,
    });
    setTestingId(null);
  };

  return (
    <div className="space-y-3 pb-2">
      {/* Header Security Notice */}
      <div className="spatial-card rounded-2xl p-3.5 flex items-start gap-3">
        <div className="p-2 rounded-xl bg-white/[0.04] border border-white/10 text-titanium-silver shrink-0">
          <ShieldCheck className="w-4 h-4" />
        </div>
        <div className="space-y-0.5">
          <div className="flex items-center gap-2">
            <h3 className="text-xs font-semibold tracking-wide text-alabaster uppercase">
              Enrutador BYOK con Rotación Automática
            </h3>
            <span className="font-mono text-[10px] px-2 py-0.5 rounded-full bg-white/[0.05] text-titanium-silver border border-white/10">
              AES-256-GCM
            </span>
          </div>
          <p className="text-xs text-titanium leading-relaxed">
            Tus claves gratuitas se cifran localmente en este dispositivo. Si un proveedor devuelve{' '}
            <code className="font-mono text-titanium-silver">429</code> o{' '}
            <code className="font-mono text-titanium-silver">503</code>, JARVIS conmuta al siguiente motor activo sin interrumpir tu voz.
          </p>
        </div>
      </div>

      {/* Provider Cards */}
      <div className="space-y-2.5">
        {providers.map((provider, index) => {
          const isRevealed = Boolean(visibleKeys[provider.id]);
          const isTesting = testingId === provider.id;

          return (
            <motion.div
              key={provider.id}
              initial={{ opacity: 0, y: 6 }}
              animate={{ opacity: 1, y: 0 }}
              transition={{ delay: index * 0.03 }}
              className="spatial-card spatial-card-hover rounded-2xl p-3.5 space-y-2.5"
            >
              <div className="flex items-center justify-between gap-2">
                <div className="flex items-center gap-2.5 min-w-0">
                  <span className="font-mono text-[10px] w-5 h-5 rounded-md bg-white/[0.05] border border-white/10 flex items-center justify-center text-titanium-silver">
                    0{index + 1}
                  </span>
                  <div className="truncate">
                    <div className="flex items-center gap-2">
                      <span className="text-sm font-medium text-alabaster">
                        {provider.name}
                      </span>
                      <a
                        href={provider.docsUrl}
                        target="_blank"
                        rel="noreferrer"
                        className="text-titanium hover:text-alabaster transition-colors"
                        title="Obtener API Key gratuita"
                      >
                        <ExternalLink className="w-3 h-3" />
                      </a>
                    </div>
                    <p className="text-[11px] text-titanium truncate">
                      {provider.subtitle}
                    </p>
                  </div>
                </div>

                {/* Live Ping Badge & Enable Switch */}
                <div className="flex items-center gap-2 shrink-0">
                  {provider.lastPingMs != null && (
                    <span
                      className={`font-mono text-[10px] px-2 py-0.5 rounded-full border ${
                        provider.status === 'healthy'
                          ? 'border-white/15 bg-white/[0.06] text-alabaster'
                          : 'border-polestar-amber/40 bg-polestar-amber/10 text-polestar-amber'
                      }`}
                    >
                      {provider.status === 'healthy'
                        ? `${provider.lastPingMs} ms`
                        : provider.status === 'rate_limited'
                          ? '429 LIMIT'
                          : 'ERR'}
                    </span>
                  )}

                  <button
                    type="button"
                    onClick={() =>
                      updateProvider(provider.id, { enabled: !provider.enabled })
                    }
                    className={`w-9 h-5 rounded-full transition-colors p-0.5 border ${
                      provider.enabled
                        ? 'bg-alabaster/90 border-alabaster'
                        : 'bg-obsidian border-white/10'
                    }`}
                    aria-label={`Activar ${provider.name}`}
                  >
                    <div
                      className={`w-3.5 h-3.5 rounded-full transition-transform ${
                        provider.enabled
                          ? 'translate-x-4 bg-obsidian'
                          : 'translate-x-0 bg-titanium'
                      }`}
                    />
                  </button>
                </div>
              </div>

              {/* Input + Ping Button */}
              <div className="flex items-center gap-2">
                <div className="relative flex-1">
                  <KeyRound className="w-3.5 h-3.5 text-titanium absolute left-3 top-1/2 -translate-y-1/2" />
                  <input
                    type={isRevealed ? 'text' : 'password'}
                    value={provider.apiKey}
                    onChange={(e) =>
                      updateProvider(provider.id, {
                        apiKey: e.target.value,
                        status: 'untested',
                      })
                    }
                    placeholder={`API Key de ${provider.name}...`}
                    className="w-full titanium-input rounded-xl pl-8 pr-8 py-1.5 font-mono text-xs placeholder:text-titanium/55"
                  />
                  <button
                    type="button"
                    onClick={() =>
                      setVisibleKeys((prev) => ({
                        ...prev,
                        [provider.id]: !prev[provider.id],
                      }))
                    }
                    className="absolute right-2.5 top-1/2 -translate-y-1/2 text-titanium hover:text-alabaster"
                    aria-label="Mostrar u ocultar clave"
                  >
                    {isRevealed ? (
                      <EyeOff className="w-3.5 h-3.5" />
                    ) : (
                      <Eye className="w-3.5 h-3.5" />
                    )}
                  </button>
                </div>

                <button
                  type="button"
                  disabled={isTesting || !provider.apiKey.trim()}
                  onClick={() => void handlePing(provider)}
                  className="px-3 py-1.5 rounded-xl text-xs font-medium bg-white/[0.06] hover:bg-white/[0.11] disabled:opacity-40 border border-white/10 text-alabaster flex items-center gap-1.5 transition-colors shrink-0"
                >
                  {isTesting ? (
                    <Activity className="w-3.5 h-3.5 animate-pulse text-polestar-amber" />
                  ) : provider.status === 'healthy' ? (
                    <CheckCircle2 className="w-3.5 h-3.5 text-titanium-silver" />
                  ) : (
                    <Sparkles className="w-3.5 h-3.5 text-titanium" />
                  )}
                  <span>{isTesting ? 'Midiento...' : 'Probar'}</span>
                </button>
              </div>

              {provider.lastError && provider.status !== 'healthy' && (
                <p className="font-mono text-[10px] text-polestar-amber">
                  Detalle: {provider.lastError}
                </p>
              )}
            </motion.div>
          );
        })}
      </div>
    </div>
  );
};

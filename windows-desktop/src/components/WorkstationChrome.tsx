import React, { useMemo } from 'react';
import {
  Activity,
  ArrowRight,
  BellRing,
  BatteryCharging,
  Bot,
  CircuitBoard,
  Cpu,
  HardDrive,
  Layers,
  MemoryStick,
  Radio,
  RotateCcw,
  SlidersHorizontal,
  Sparkles,
  Terminal,
  Volume2,
} from 'lucide-react';
import {
  ConversationTurn,
  DeviceCommandRecord,
  JarvisCoreState,
  SystemTelemetry,
} from '../types/jarvis';

type ActiveTab = 'core' | 'ecosystem' | 'byok';

interface WorkstationRailProps {
  activeTab: ActiveTab;
  onSelect: (tab: ActiveTab) => void;
  configuredCount: number;
}

export function WorkstationRail({ activeTab, onSelect, configuredCount }: WorkstationRailProps) {
  const modes = [
    {
      id: 'core' as const,
      index: '01',
      label: 'Núcleo',
      description: 'Esfera acústica y enlace vocal',
      icon: Volume2,
    },
    {
      id: 'ecosystem' as const,
      index: '02',
      label: 'Ecosistema',
      description: 'Android ↔ PC · LAN y nube',
      icon: Layers,
    },
    {
      id: 'byok' as const,
      index: '03',
      label: `Motor IA · ${configuredCount}/5`,
      description: 'Router BYOK y failover libre',
      icon: SlidersHorizontal,
    },
  ];

  return (
    <aside className="workstation-rail" aria-label="Modos de JARVIS">
      <div className="rail-brand-lockup">
        <div className="rail-monogram" aria-hidden="true">J</div>
        <div>
          <div className="rail-wordmark">JARVIS</div>
          <div className="rail-edition">SPATIAL OS · WINDOWS</div>
        </div>
      </div>

      <div className="rail-section-label">MODOS OPERATIVOS</div>

      <nav className="rail-mode-list">
        {modes.map((mode) => {
          const Icon = mode.icon;
          const active = activeTab === mode.id;
          return (
            <button
              key={mode.id}
              type="button"
              onClick={() => onSelect(mode.id)}
              className={`rail-mode ${active ? 'is-active' : ''}`}
              aria-current={active ? 'page' : undefined}
            >
              <span className="rail-mode-index">{mode.index}</span>
              <span className="rail-mode-icon"><Icon size={17} strokeWidth={1.7} /></span>
              <span className="rail-mode-copy">
                <span className="rail-mode-label">{mode.label}</span>
                <span className="rail-mode-description">{mode.description}</span>
              </span>
              <span className="rail-mode-pip" aria-hidden="true" />
            </button>
          );
        })}
      </nav>

      <div className="rail-assurance">
        <div className="rail-assurance-kicker"><Radio size={12} /> PROTOCOLO JARVIS</div>
        <p>En segundo plano solo procesa tras escuchar “Jarvis”. Nada ambiental se envía al router.</p>
        <div className="rail-assurance-footer">
          <span>v1.0</span>
          <span>ANODIZED TITANIUM</span>
        </div>
      </div>
    </aside>
  );
}

interface TelemetryDeckProps {
  telemetry: SystemTelemetry;
  activeProviderLabel: string;
  latencyMs: number | null;
  configuredCount: number;
  coreState: JarvisCoreState;
  backgroundListening: boolean;
  windowsGuardianEnabled: boolean;
  windowsGuardianAccess: string;
  windowsGuardianQuietHours: boolean;
  windowsGuardianIntervalSeconds: number;
  windowsGuardianQuietNow: boolean;
  onToggleWindowsGuardian: () => void;
  onToggleWindowsGuardianQuietHours: () => void;
  onCycleWindowsGuardianInterval: () => void;
}

const stateLabel: Record<JarvisCoreState, string> = {
  idle: 'EN REPOSO',
  listening: 'ESCUCHANDO',
  thinking: 'RAZONANDO',
  speaking: 'RESPONDIENDO',
  remote_sync: 'SINCRONIZANDO',
};

export function TelemetryDeck({
  telemetry,
  activeProviderLabel,
  latencyMs,
  configuredCount,
  coreState,
  backgroundListening,
  windowsGuardianEnabled,
  windowsGuardianAccess,
  windowsGuardianQuietHours,
  windowsGuardianIntervalSeconds,
  windowsGuardianQuietNow,
  onToggleWindowsGuardian,
  onToggleWindowsGuardianQuietHours,
  onCycleWindowsGuardianInterval,
}: TelemetryDeckProps) {
  const uptime = formatUptime(telemetry.uptime_seconds);
  const ramPercent = Math.min(100, Math.max(0, telemetry.ram_percent));

  return (
    <aside className="telemetry-deck" aria-label="Telemetría en vivo">
      <div className="deck-heading">
        <div>
          <div className="deck-kicker">SISTEMA / UBICACIÓN</div>
          <h2>Telemetría en vivo</h2>
        </div>
        <span className="live-seal"><span />LIVE</span>
      </div>

      <section className="telemetry-hero spatial-card">
        <div className="telemetry-hero-grid">
          <div>
            <span className="micro-label">ESTADO DEL NÚCLEO</span>
            <strong>{stateLabel[coreState]}</strong>
          </div>
          <CircuitBoard size={31} strokeWidth={1.25} aria-hidden="true" />
        </div>
        <div className="telemetry-route">
          <Bot size={14} aria-hidden="true" />
          <span>{activeProviderLabel}</span>
          <b>{latencyMs != null ? `${latencyMs} ms` : '—'}</b>
        </div>
      </section>

      <section className="telemetry-section">
        <div className="telemetry-section-title">SILICIO LOCAL</div>
        <MetricRow icon={Cpu} label="CPU" value={`${telemetry.cpu_percent.toFixed(1)}%`} percent={telemetry.cpu_percent} />
        <MetricRow icon={MemoryStick} label="RAM" value={`${telemetry.ram_used_gb}/${telemetry.ram_total_gb} GB`} percent={ramPercent} />
        <MetricRow icon={BatteryCharging} label="BATERÍA" value={`${telemetry.battery_percent}%${telemetry.power_plugged ? ' · CA' : ''}`} percent={telemetry.battery_percent} />
      </section>

      <section className="telemetry-section telemetry-list">
        <div className="telemetry-section-title">ENLACES</div>
        <StatusLine label="Sidecar Windows" value={telemetry.sidecarOnline ? 'ACTIVO' : 'WEB SANDBOX'} online={telemetry.sidecarOnline} />
        <StatusLine label="Escucha “Jarvis”" value={backgroundListening ? '2º PLANO ON' : 'DESACTIVADA'} online={backgroundListening} />
        <StatusLine label="Router BYOK" value={`${configuredCount}/5 CLAVES`} online={configuredCount > 0} />
        <StatusLine label="Tiempo activo" value={uptime} online />
      </section>

      <button
        type="button"
        className={`guardian-toggle-card ${windowsGuardianEnabled ? 'is-armed' : ''}`}
        onClick={onToggleWindowsGuardian}
        aria-pressed={windowsGuardianEnabled}
      >
        <span className="guardian-toggle-sigil"><BellRing size={15} strokeWidth={1.7} /></span>
        <span className="guardian-toggle-copy">
          <b>VIGÍA WINDOWS</b>
          <small>{windowsGuardianEnabled
            ? (windowsGuardianAccess === 'authorized' ? 'Velando notificaciones y avisos nativos' : 'Activado · permiso de notificaciones pendiente')
            : 'Apagada por defecto · avisos urgentes 3× calmados'}</small>
        </span>
        <span className="guardian-toggle-switch" aria-hidden="true"><span /></span>
      </button>

      {windowsGuardianEnabled && (
        <div className="guardian-config-row" aria-label="Configuración de Vigía">
          <button
            type="button"
            className="guardian-mini-chip"
            onClick={onCycleWindowsGuardianInterval}
            title="Espacio entre los 3 avisos calmados"
          >
            cada {windowsGuardianIntervalSeconds}s
          </button>
          <button
            type="button"
            className={`guardian-mini-chip ${windowsGuardianQuietHours ? 'is-on' : ''}`}
            onClick={onToggleWindowsGuardianQuietHours}
            aria-pressed={windowsGuardianQuietHours}
            title="Sin voz ni sonido de 23:00 a 07:00"
          >
            silencio 23–07{windowsGuardianQuietHours ? ' ✓' : ''}{windowsGuardianQuietNow ? ' · ahora' : ''}
          </button>
        </div>
      )}

      <div className="deck-note">
        <Sparkles size={13} aria-hidden="true" />
        <span>Razonamiento efímero. Las claves se cifran en reposo y solo salen hacia tus proveedores.</span>
      </div>
    </aside>
  );
}

function MetricRow({
  icon: Icon,
  label,
  value,
  percent,
}: {
  icon: React.ElementType;
  label: string;
  value: string;
  percent: number;
}) {
  const safePercent = Math.min(100, Math.max(0, percent || 0));
  return (
    <div className="metric-row">
      <div className="metric-row-head">
        <span><Icon size={13} aria-hidden="true" />{label}</span>
        <b>{value}</b>
      </div>
      <div className="metric-track" aria-hidden="true">
        <span style={{ width: `${safePercent}%` }} />
      </div>
    </div>
  );
}

function StatusLine({ label, value, online }: { label: string; value: string; online: boolean }) {
  return (
    <div className="status-line">
      <span>{label}</span>
      <b className={online ? 'is-online' : 'is-muted'}>{value}</b>
    </div>
  );
}

interface HistoryDeckProps {
  turns: ConversationTurn[];
  factsCount: number;
  lastThought: string | null;
  recentCommands: DeviceCommandRecord[];
  onClearMemory: () => void;
}

export function HistoryDeck({
  turns,
  factsCount,
  lastThought,
  recentCommands,
  onClearMemory,
}: HistoryDeckProps) {
  const recentTurns = useMemo(() => turns.slice(-7), [turns]);
  const queue = useMemo(() => recentCommands.slice(0, 5), [recentCommands]);

  return (
    <div className="history-deck">
      <section className="memory-pane" aria-label="Memoria continua">
        <div className="pane-heading">
          <div className="pane-title-wrap">
            <span className="pane-icon"><Volume2 size={13} /></span>
            <div>
              <div className="micro-label">MEMORIA CONTINUA</div>
              <p>{Math.floor(turns.length / 2)} turnos · {factsCount} recuerdos</p>
            </div>
          </div>
          <div className="pane-actions">
            {lastThought && <span className="thought-chip" title={lastThought}>Razonamiento · {lastThought}</span>}
            {turns.length > 0 && (
              <button type="button" onClick={onClearMemory} className="icon-button" title="Limpiar memoria" aria-label="Limpiar memoria">
                <RotateCcw size={14} />
              </button>
            )}
          </div>
        </div>

        <div className="memory-scroll">
          {recentTurns.length === 0 ? (
            <div className="empty-state">
              <Terminal size={19} strokeWidth={1.5} />
              <p>Conversación vacía. Di “Jarvis” o escribe una orden en la consola inferior.</p>
            </div>
          ) : recentTurns.map((turn) => (
            <article key={turn.id} className={`memory-turn ${turn.role === 'user' ? 'is-user' : 'is-jarvis'}`}>
              <header>
                <span>{turn.role === 'user' ? 'TÚ' : 'JARVIS'}</span>
                {turn.actionBadge && <b>{turn.actionBadge}</b>}
              </header>
              <p>{turn.content}</p>
            </article>
          ))}
        </div>
      </section>

      <section className="swarm-pane" aria-label="Consola de dispositivos">
        <div className="pane-heading">
          <div className="pane-title-wrap">
            <span className="pane-icon"><Activity size={13} /></span>
            <div>
              <div className="micro-label">COLA DE ENJAMBRE</div>
              <p>Órdenes entre PC y Android</p>
            </div>
          </div>
          <HardDrive size={14} className="pane-end-icon" aria-hidden="true" />
        </div>

        <div className="swarm-scroll">
          {queue.length === 0 ? (
            <div className="empty-state compact">
              <ArrowRight size={18} strokeWidth={1.5} />
              <p>Sin órdenes remotas todavía. Las acciones locales y de red aparecerán aquí.</p>
            </div>
          ) : queue.map((cmd) => (
            <div key={cmd.id} className="swarm-row">
              <span className={`swarm-status ${cmd.status === 'FAILED' ? 'is-failed' : cmd.status === 'COMPLETED' ? 'is-ok' : ''}`} />
              <div className="swarm-copy">
                <div><span>{cmd.source_device}</span><ArrowRight size={11} /><span>{cmd.target_device}</span><b>{cmd.command_type}</b></div>
                <p>{cmd.provider_used ?? 'Router local/LAN'}{cmd.latency_ms != null ? ` · ${cmd.latency_ms} ms` : ''}</p>
              </div>
              <time>{formatTime(cmd.created_at)}</time>
            </div>
          ))}
        </div>
      </section>
    </div>
  );
}

function formatUptime(seconds: number) {
  if (!Number.isFinite(seconds) || seconds <= 0) return '—';
  const hours = Math.floor(seconds / 3600);
  const minutes = Math.floor((seconds % 3600) / 60);
  if (hours > 0) return `${hours}h ${minutes}m`;
  return `${minutes}m`;
}

function formatTime(iso: string) {
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return '—';
  return new Intl.DateTimeFormat('es-MX', { hour: '2-digit', minute: '2-digit' }).format(date);
}

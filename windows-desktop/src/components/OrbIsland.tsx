import React, { useEffect, useRef, useState } from 'react';
import { BellRing, Check, Maximize2, Moon, X } from 'lucide-react';
import { JarvisCoreState } from '../types/jarvis';
import { GuardianAlert } from '../services/windowsSidecarClient';

interface OrbIslandProps {
  state: JarvisCoreState;
  audioLevel: number;
  alwaysBackground: boolean;
  windowsGuardianAlert: GuardianAlert | null;
  windowsGuardianQuietNow: boolean;
  onTriggerVoice: () => void;
  onAcknowledgeAlert: () => void;
  onExitOrbMode: () => void;
}

const stateLabel: Record<JarvisCoreState, string> = {
  idle: 'EN REPOSO',
  listening: 'TE ESCUCHO',
  thinking: 'RAZONANDO',
  speaking: 'RESPONDIENDO',
  remote_sync: 'SINCRONIZANDO',
};

const isTauriRuntime = () =>
  typeof window !== 'undefined' &&
  (window.location.protocol === 'tauri:' || window.location.hostname === 'tauri.localhost');

/**
 * OrbIsland — modo orbe puro: la isla JARVIS reducida a un oráculo flotante.
 * Draggable (región de arrastre Tauri), Always-on-top, sin cromo de estación.
 * Vigía vive en el anillo: calmado en reposo, ámbar escucha, rojo pulsante ante urgencia.
 */
export const OrbIsland: React.FC<OrbIslandProps> = ({
  state,
  audioLevel,
  alwaysBackground,
  windowsGuardianAlert,
  windowsGuardianQuietNow,
  onTriggerVoice,
  onAcknowledgeAlert,
  onExitOrbMode,
}) => {
  const urgent = windowsGuardianAlert?.priority !== 'IMPORTANT' && windowsGuardianAlert != null;
  const [pulse, setPulse] = useState(0);
  const rafRef = useRef(0);

  useEffect(() => {
    if (!urgent) return undefined;
    const started = performance.now();
    const tick = (now: number) => {
      setPulse((now - started) / 1000);
      rafRef.current = window.requestAnimationFrame(tick);
    };
    rafRef.current = window.requestAnimationFrame(tick);
    return () => window.cancelAnimationFrame(rafRef.current);
  }, [urgent]);

  const ringClass = urgent
    ? 'orb-ring is-urgent'
    : state === 'listening' || state === 'speaking' || state === 'thinking'
      ? 'orb-ring is-live'
      : 'orb-ring is-calm';

  const glowScale = 1 + Math.min(1, Math.max(0, audioLevel)) * 0.18;

  return (
    <div className="orb-island-root" data-tauri-drag-region aria-label="JARVIS orbe flotante">
      <div className="orb-island-stack" data-tauri-drag-region>
        <button
          type="button"
          className={`orb-island-face no-drag ${urgent ? 'is-urgent' : ''}`}
          onClick={onTriggerVoice}
          aria-label="Tocar para hablar con JARVIS"
          style={{ transform: `scale(${glowScale})` }}
        >
          <span className={ringClass} aria-hidden="true" />
          <span className="orb-island-core" aria-hidden="true" />
          <span className="orb-island-specular" aria-hidden="true" />
          {urgent && (
            <span className="orb-island-ping" aria-hidden="true" style={{ opacity: 0.55 + 0.35 * Math.sin(pulse * 4.2) }} />
          )}
        </button>

        <div className="orb-island-hint no-drag">
          {urgent ? (
            <span className="orb-island-urgent-label">
              <BellRing size={11} strokeWidth={2} /> URGENTE
            </span>
          ) : windowsGuardianQuietNow ? (
            <span className="orb-island-quiet-label">
              <Moon size={11} strokeWidth={2} /> SILENCIO
            </span>
          ) : alwaysBackground ? (
            <span className="orb-island-state is-armed">
              <span className="orb-dot" /> EN 2º PLANO
            </span>
          ) : (
            <span className="orb-island-state">{stateLabel[state]}</span>
          )}
        </div>

        {windowsGuardianAlert && (
          <div className="orb-island-alert no-drag" role="alert" aria-live="assertive">
            <div className="orb-island-alert-source">
              <span className={`orb-alert-pip ${urgent ? 'is-urgent' : ''}`} />
              {windowsGuardianAlert.source}
            </div>
            <p>{windowsGuardianAlert.advice}</p>
            <div className="orb-island-alert-actions">
              <button type="button" onClick={onAcknowledgeAlert}>
                <Check size={12} strokeWidth={2.4} /> Ya lo vi
              </button>
              <button type="button" className="orb-island-dismiss" onClick={onAcknowledgeAlert} aria-label="Descartar aviso">
                <X size={13} strokeWidth={2} />
              </button>
            </div>
          </div>
        )}
      </div>

      <button
        type="button"
        className="orb-island-exit no-drag"
        onClick={onExitOrbMode}
        title="Volver a la estación completa"
        aria-label="Volver a la estación completa"
      >
        <Maximize2 size={13} strokeWidth={1.8} />
      </button>

      {isTauriRuntime() && <div className="orb-island-grip" aria-hidden="true" />}
    </div>
  );
};

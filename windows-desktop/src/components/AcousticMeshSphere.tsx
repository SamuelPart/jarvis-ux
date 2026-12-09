import React, { useEffect, useRef } from 'react';
import { motion } from 'framer-motion';
import { Monitor, Smartphone } from 'lucide-react';
import { JarvisCoreState } from '../types/jarvis';

interface AcousticMeshSphereProps {
  state: JarvisCoreState;
  audioLevel: number; // 0..1 normalized real-time amplitude
  activeProviderLabel?: string;
  latencyMs?: number | null;
  failoverNotice?: string | null;
  remoteDirection?: 'ANDROID_TO_WINDOWS' | 'WINDOWS_TO_ANDROID';
  onTriggerVoice: () => void;
}

/**
 * AcousticMeshSphere — Tactile 3D Liquid Titanium & Optical Glass Core (Zero Neon).
 * Renders a 60–120 FPS projected latitude/longitude acoustic mesh deformed by harmonic waves
 * and live vocal amplitude. Palette strictly uses Alabaster (#F5F5F7), Luminous Silver (#D8DEE9),
 * Titanium (#8E929B), Obsidian (#0B0C0E), and controlled Polestar Amber (#E06D3B).
 */
export const AcousticMeshSphere: React.FC<AcousticMeshSphereProps> = ({
  state,
  audioLevel,
  activeProviderLabel,
  latencyMs,
  failoverNotice,
  remoteDirection = 'ANDROID_TO_WINDOWS',
  onTriggerVoice,
}) => {
  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const smoothAmpRef = useRef<number>(0);
  const stateRef = useRef<JarvisCoreState>(state);
  const levelRef = useRef<number>(audioLevel);

  useEffect(() => {
    stateRef.current = state;
  }, [state]);

  useEffect(() => {
    levelRef.current = audioLevel;
  }, [audioLevel]);

  useEffect(() => {
    const canvas = canvasRef.current;
    if (!canvas) return;
    const ctx = canvas.getContext('2d');
    if (!ctx) return;

    let animationId = 0;
    let phase = 0;

    const render = () => {
      const dpr = window.devicePixelRatio || 1;
      const size = 264;
      if (canvas.width !== size * dpr || canvas.height !== size * dpr) {
        canvas.width = size * dpr;
        canvas.height = size * dpr;
        ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
      }

      const currentState = stateRef.current;
      const targetAmp =
        currentState === 'listening'
          ? Math.max(0.18, levelRef.current)
          : currentState === 'speaking'
            ? Math.max(0.24, levelRef.current)
            : currentState === 'thinking'
              ? 0.22
              : currentState === 'remote_sync'
                ? 0.3
                : 0.05;

      // Spring-like Critically Damped Envelope
      smoothAmpRef.current += (targetAmp - smoothAmpRef.current) * 0.14;
      const amp = smoothAmpRef.current;

      const speed =
        currentState === 'thinking'
          ? 0.036
          : currentState === 'listening'
            ? 0.028
            : currentState === 'speaking'
              ? 0.032
              : currentState === 'remote_sync'
                ? 0.04
                : 0.011;

      phase += speed;

      ctx.clearRect(0, 0, size, size);
      const cx = size / 2;
      const cy = size / 2;
      const baseRadius =
        currentState === 'thinking'
          ? 76 + Math.sin(phase * 2.1) * 3
          : 82 + amp * 11;

      // 1. Subtle Ambient Optical Glass Halo (Zero Neon — soft diffused silver/amber)
      const ambientGrad = ctx.createRadialGradient(cx, cy, baseRadius * 0.2, cx, cy, baseRadius * 1.48);
      if (currentState === 'listening' || currentState === 'remote_sync') {
        ambientGrad.addColorStop(0, 'rgba(224, 109, 59, 0.14)');
        ambientGrad.addColorStop(0.55, 'rgba(216, 222, 233, 0.05)');
        ambientGrad.addColorStop(1, 'rgba(11, 12, 14, 0)');
      } else {
        ambientGrad.addColorStop(0, 'rgba(216, 222, 233, 0.11)');
        ambientGrad.addColorStop(0.6, 'rgba(142, 146, 155, 0.04)');
        ambientGrad.addColorStop(1, 'rgba(11, 12, 14, 0)');
      }
      ctx.fillStyle = ambientGrad;
      ctx.beginPath();
      ctx.arc(cx, cy, baseRadius * 1.48, 0, Math.PI * 2);
      ctx.fill();

      // 2. Anodized Brushed Outer Ring (Listening / Speaking subtle precision ring)
      ctx.save();
      ctx.beginPath();
      ctx.arc(cx, cy, baseRadius + 18 + amp * 8, 0, Math.PI * 2);
      ctx.strokeStyle =
        currentState === 'listening'
          ? `rgba(245, 245, 247, ${0.14 + amp * 0.22})`
          : 'rgba(255, 255, 255, 0.06)';
      ctx.lineWidth = 1;
      ctx.stroke();
      ctx.restore();

      // 3. Core Optical Sphere Shading
      const coreGrad = ctx.createRadialGradient(
        cx - baseRadius * 0.28,
        cy - baseRadius * 0.32,
        baseRadius * 0.08,
        cx,
        cy,
        baseRadius * 1.08
      );
      coreGrad.addColorStop(0, 'rgba(245, 245, 247, 0.20)');
      coreGrad.addColorStop(0.45, 'rgba(32, 36, 44, 0.72)');
      coreGrad.addColorStop(1, 'rgba(11, 12, 14, 0.94)');

      ctx.beginPath();
      ctx.arc(cx, cy, baseRadius, 0, Math.PI * 2);
      ctx.fillStyle = coreGrad;
      ctx.fill();

      // 4. 3D Deformable Acoustic Latitude & Longitude Mesh
      const latRings = 11;
      const lonSegments = 52;
      const rotY = phase * 0.55;
      const rotX = 0.34 + Math.sin(phase * 0.4) * 0.12;

      const projectVertex = (theta: number, phi: number) => {
        // Organic spherical harmonics displacement driven by voice frequency & amplitude
        const harmonic1 = Math.sin(theta * 3 + phase * 2.2) * Math.cos(phi * 2 - phase * 1.6);
        const harmonic2 = Math.cos(theta * 5 - phase * 1.9) * Math.sin(phi * 4 + phase * 2.4);
        const displacement =
          1 +
          amp * (0.16 * harmonic1 + 0.09 * harmonic2) +
          0.018 * Math.sin(theta * 2 + phase);

        const r = baseRadius * displacement;
        const x0 = r * Math.sin(phi) * Math.cos(theta);
        const y0 = r * Math.cos(phi);
        const z0 = r * Math.sin(phi) * Math.sin(theta);

        // Rotate around Y then X
        const x1 = x0 * Math.cos(rotY) - z0 * Math.sin(rotY);
        const z1 = x0 * Math.sin(rotY) + z0 * Math.cos(rotY);
        const y2 = y0 * Math.cos(rotX) - z1 * Math.sin(rotX);
        const z2 = y0 * Math.sin(rotX) + z1 * Math.cos(rotX);

        const perspective = 320 / (320 - z2);
        return {
          x: cx + x1 * perspective,
          y: cy + y2 * perspective,
          z: z2,
        };
      };

      // Draw latitude ribbons
      for (let i = 1; i < latRings; i++) {
        const phi = (i / latRings) * Math.PI;
        ctx.beginPath();
        let depthSum = 0;

        for (let j = 0; j <= lonSegments; j++) {
          const theta = (j / lonSegments) * Math.PI * 2;
          const pt = projectVertex(theta, phi);
          depthSum += pt.z;
          if (j === 0) {
            ctx.moveTo(pt.x, pt.y);
          } else {
            ctx.lineTo(pt.x, pt.y);
          }
        }

        const avgZ = depthSum / (lonSegments + 1);
        const depthAlpha = Math.max(0.08, Math.min(0.58, 0.28 + avgZ / (baseRadius * 2.4)));

        if (currentState === 'listening' && i === Math.floor(latRings / 2)) {
          ctx.strokeStyle = `rgba(224, 109, 59, ${Math.min(0.75, depthAlpha + 0.2)})`;
          ctx.lineWidth = 1.25;
        } else {
          ctx.strokeStyle = `rgba(216, 222, 233, ${depthAlpha})`;
          ctx.lineWidth = 0.9;
        }
        ctx.stroke();
      }

      // Draw meridian ribs for tactile precision engineering look
      const meridians = 8;
      for (let m = 0; m < meridians; m++) {
        const theta = (m / meridians) * Math.PI * 2;
        ctx.beginPath();
        for (let s = 0; s <= 32; s++) {
          const phi = (s / 32) * Math.PI;
          const pt = projectVertex(theta, phi);
          if (s === 0) ctx.moveTo(pt.x, pt.y);
          else ctx.lineTo(pt.x, pt.y);
        }
        ctx.strokeStyle = 'rgba(245, 245, 247, 0.11)';
        ctx.lineWidth = 0.75;
        ctx.stroke();
      }

      // 5. Specular Rim Hairline
      ctx.beginPath();
      ctx.arc(cx, cy, baseRadius, -Math.PI * 0.78, -Math.PI * 0.18);
      ctx.strokeStyle = 'rgba(245, 245, 247, 0.28)';
      ctx.lineWidth = 1.1;
      ctx.stroke();

      animationId = requestAnimationFrame(render);
    };

    animationId = requestAnimationFrame(render);
    return () => cancelAnimationFrame(animationId);
  }, []);

  const stateBadgeLabel: Record<JarvisCoreState, string> = {
    idle: 'EN REPOSO · ALT + SPACE',
    listening: 'ESCUCHANDO · ENTRADA VOCAL ACTIVA',
    thinking: `PROCESANDO · ${(activeProviderLabel || 'ROUTER BYOK').toUpperCase()}`,
    speaking: 'SÍNTESIS ACÚSTICA · EDGE NEURAL',
    remote_sync: 'PUENTE EN TIEMPO REAL · SINCRONIZANDO',
  };

  return (
    <div className="relative flex flex-col items-center justify-center select-none py-2">
      {/* Interactive Core Button */}
      <motion.button
        type="button"
        onClick={onTriggerVoice}
        whileHover={{ scale: 1.02 }}
        whileTap={{ scale: 0.97 }}
        transition={{ type: 'spring', stiffness: 340, damping: 26 }}
        aria-label="Activar núcleo de voz JARVIS"
        className="relative flex items-center justify-center rounded-full focus:outline-none group cursor-pointer"
      >
        <canvas
          ref={canvasRef}
          className="w-[264px] h-[264px] pointer-events-none"
        />

        {/* Controlled Polestar Amber Indicator Dot (#E06D3B) only when active */}
        <motion.div
          initial={false}
          animate={{
            opacity: state === 'listening' || state === 'remote_sync' ? 1 : 0.25,
            scale: state === 'listening' ? [1, 1.24, 1] : 1,
          }}
          transition={{
            scale: { repeat: Infinity, duration: 1.6, ease: 'easeInOut' },
            opacity: { duration: 0.25 },
          }}
          className="absolute top-6 right-8 flex items-center gap-1.5 px-2.5 py-1 rounded-full bg-obsidian-elevated/90 border border-white/10"
        >
          <span
            className={`w-2 h-2 rounded-full ${
              state === 'listening' || state === 'remote_sync'
                ? 'bg-polestar-amber'
                : state === 'speaking'
                  ? 'bg-titanium-silver'
                  : 'bg-titanium'
            }`}
          />
          <span className="font-mono text-[10px] tracking-wider text-titanium-silver uppercase">
            {state === 'listening'
              ? 'REC'
              : state === 'thinking' && latencyMs
                ? `${latencyMs}ms`
                : '120HZ'}
          </span>
        </motion.div>
      </motion.button>

      {/* Remote Sync Spatial Flow Pill (Mobile <-> PC) */}
      {state === 'remote_sync' && (
        <motion.div
          initial={{ opacity: 0, y: 8 }}
          animate={{ opacity: 1, y: 0 }}
          exit={{ opacity: 0, y: 6 }}
          transition={{ type: 'spring', stiffness: 360, damping: 28 }}
          className="mt-1 mb-2 flex items-center gap-3 px-4 py-1.5 rounded-full spatial-card"
        >
          <Smartphone
            className={`w-3.5 h-3.5 ${
              remoteDirection === 'ANDROID_TO_WINDOWS'
                ? 'text-polestar-amber'
                : 'text-titanium-silver'
            }`}
          />
          <div className="relative w-16 h-[2px] bg-white/10 overflow-hidden rounded-full">
            <motion.div
              animate={{
                x: remoteDirection === 'ANDROID_TO_WINDOWS' ? [-24, 64] : [64, -24],
              }}
              transition={{ repeat: Infinity, duration: 0.95, ease: 'easeInOut' }}
              className="w-6 h-full bg-polestar-amber rounded-full"
            />
          </div>
          <Monitor
            className={`w-3.5 h-3.5 ${
              remoteDirection === 'WINDOWS_TO_ANDROID'
                ? 'text-polestar-amber'
                : 'text-alabaster'
            }`}
          />
        </motion.div>
      )}

      {/* Editorial Monospace Status Line */}
      <div className="flex flex-col items-center gap-1 mt-1">
        <div className="flex items-center gap-2">
          <span className="font-mono text-[11px] tracking-[0.14em] text-titanium uppercase">
            {stateBadgeLabel[state]}
          </span>
          {latencyMs != null && state !== 'idle' && (
            <span className="font-mono text-[11px] text-titanium-silver/80">
              · {latencyMs} ms
            </span>
          )}
        </div>
        {failoverNotice && (
          <motion.span
            initial={{ opacity: 0, y: 3 }}
            animate={{ opacity: 1, y: 0 }}
            className="font-mono text-[10px] text-polestar-amber/90 tracking-wide"
          >
            {failoverNotice}
          </motion.span>
        )}
      </div>
    </div>
  );
};

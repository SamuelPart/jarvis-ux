import React, { useState } from 'react';
import { motion } from 'framer-motion';
import { QRCodeSVG } from 'qrcode.react';
import {
  ArrowRight,
  Link2,
  LogOut,
  Monitor,
  QrCode,
  Radio,
  Send,
  Smartphone,
  Wifi,
} from 'lucide-react';
import {
  ConnectedDeviceRecord,
  DeviceCommandRecord,
  SystemTelemetry,
} from '../types/jarvis';

interface EcosystemPanelProps {
  supabaseUrl: string;
  supabaseAnonKey: string;
  deviceId: string;
  userEmail: string | null;
  devices: ConnectedDeviceRecord[];
  recentCommands: DeviceCommandRecord[];
  telemetry: SystemTelemetry;
  onSaveSupabaseConfig: (url: string, anonKey: string) => void;
  onSignIn: (email: string, password: string, isSignUp: boolean) => Promise<void>;
  onSignOut: () => Promise<void>;
  onSimulateIncomingAndroidCommand: (commandText: string) => void;
}

export const EcosystemPanel: React.FC<EcosystemPanelProps> = ({
  supabaseUrl,
  supabaseAnonKey,
  deviceId,
  userEmail,
  devices,
  recentCommands,
  telemetry,
  onSaveSupabaseConfig,
  onSignIn,
  onSignOut,
  onSimulateIncomingAndroidCommand,
}) => {
  const [urlInput, setUrlInput] = useState(supabaseUrl);
  const [keyInput, setKeyInput] = useState(supabaseAnonKey);
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [authError, setAuthError] = useState<string | null>(null);
  const [authBusy, setAuthBusy] = useState(false);
  const [showQr, setShowQr] = useState(false);

  const androidPeer = devices.find((d) => d.platform === 'ANDROID');

  const qrPairingPayload = JSON.stringify({
    v: 1,
    bridge: 'jarvis-supabase-realtime',
    supabaseUrl: urlInput || 'https://your-project.supabase.co',
    hostDevice: telemetry.hostname,
    deviceId,
  });

  const handleAuth = async (isSignUp: boolean) => {
    setAuthError(null);
    setAuthBusy(true);
    try {
      onSaveSupabaseConfig(urlInput, keyInput);
      await onSignIn(email, password, isSignUp);
    } catch (err) {
      setAuthError(err instanceof Error ? err.message : 'Error de autenticación');
    } finally {
      setAuthBusy(false);
    }
  };

  return (
    <div className="space-y-3 pb-2">
      {/* Connected Devices Glass Cards */}
      <div className="grid grid-cols-2 gap-2.5">
        {/* Windows Desktop Node */}
        <div className="spatial-card rounded-2xl p-3.5 space-y-2">
          <div className="flex items-center justify-between">
            <div className="p-2 rounded-xl bg-white/[0.05] border border-white/10">
              <Monitor className="w-4 h-4 text-alabaster" />
            </div>
            <span className="inline-flex items-center gap-1.5 font-mono text-[10px] px-2 py-0.5 rounded-full bg-white/[0.06] border border-white/15 text-alabaster">
              <span className="w-1.5 h-1.5 rounded-full bg-alabaster" />
              ONLINE
            </span>
          </div>
          <div>
            <p className="text-xs font-semibold text-alabaster truncate">
              {telemetry.hostname}
            </p>
            <p className="font-mono text-[10px] text-titanium">
              CPU {telemetry.cpu_percent}% · RAM {telemetry.ram_percent}%
            </p>
          </div>
        </div>

        {/* Android Companion Node */}
        <div className="spatial-card rounded-2xl p-3.5 space-y-2">
          <div className="flex items-center justify-between">
            <div className="p-2 rounded-xl bg-white/[0.05] border border-white/10">
              <Smartphone className="w-4 h-4 text-titanium-silver" />
            </div>
            <span
              className={`inline-flex items-center gap-1.5 font-mono text-[10px] px-2 py-0.5 rounded-full border ${
                androidPeer?.is_online
                  ? 'bg-polestar-amber/15 border-polestar-amber/40 text-polestar-amber'
                  : 'bg-white/[0.03] border-white/10 text-titanium'
              }`}
            >
              <span
                className={`w-1.5 h-1.5 rounded-full ${
                  androidPeer?.is_online ? 'bg-polestar-amber' : 'bg-titanium'
                }`}
              />
              {androidPeer?.is_online ? 'SYNCED' : 'STANDBY'}
            </span>
          </div>
          <div>
            <p className="text-xs font-semibold text-alabaster truncate">
              {androidPeer?.device_name ?? 'Android Companion'}
            </p>
            <p className="font-mono text-[10px] text-titanium truncate">
              {userEmail
                ? androidPeer
                  ? 'WebSocket Realtime Activo'
                  : 'Esperando inicio en Android'
                : 'Vincula vía cuenta o QR'}
            </p>
          </div>
        </div>
      </div>

      {/* Instant Cross-Device Flow Simulator (Tests Android -> Windows flow immediately) */}
      <div className="spatial-card rounded-2xl p-3.5 space-y-2.5">
        <div className="flex items-center justify-between">
          <div className="flex items-center gap-2">
            <Radio className="w-3.5 h-3.5 text-polestar-amber" />
            <span className="text-xs font-semibold text-alabaster uppercase tracking-wide">
              Prueba de Puente Remoto (Android → PC)
            </span>
          </div>
          <button
            type="button"
            onClick={() => setShowQr((v) => !v)}
            className="inline-flex items-center gap-1 font-mono text-[10px] px-2.5 py-1 rounded-lg bg-white/[0.05] hover:bg-white/[0.1] border border-white/10 text-titanium-silver transition-colors"
          >
            <QrCode className="w-3 h-3" />
            {showQr ? 'Ocultar QR' : 'Vincular QR'}
          </button>
        </div>

        {showQr && (
          <motion.div
            initial={{ opacity: 0, height: 0 }}
            animate={{ opacity: 1, height: 'auto' }}
            className="flex items-center gap-4 p-3 rounded-xl bg-obsidian/75 border border-white/10"
          >
            <div className="p-2 rounded-xl bg-alabaster shrink-0">
              <QRCodeSVG
                value={qrPairingPayload}
                size={92}
                bgColor="#F5F5F7"
                fgColor="#0B0C0E"
                level="M"
              />
            </div>
            <div className="space-y-1 text-xs">
              <p className="font-medium text-alabaster">
                Escanea desde JARVIS Android
              </p>
              <p className="text-[11px] text-titanium leading-relaxed">
                Sincroniza automáticamente el puente Supabase Realtime y el identificador{' '}
                <code className="font-mono text-titanium-silver">{deviceId}</code>.
              </p>
            </div>
          </motion.div>
        )}

        <div className="flex flex-wrap gap-1.5">
          {[
            'Jarvis, abre YouTube en mi computadora',
            'Abre Chrome en mi PC',
            'Estado de CPU y RAM en mi PC',
          ].map((sample) => (
            <button
              key={sample}
              type="button"
              onClick={() => onSimulateIncomingAndroidCommand(sample)}
              className="inline-flex items-center gap-1.5 text-[11px] px-2.5 py-1.5 rounded-xl bg-white/[0.04] hover:bg-white/[0.09] border border-white/10 text-titanium-silver hover:text-alabaster transition-colors"
            >
              <Send className="w-3 h-3 text-polestar-amber" />
              <span>{sample}</span>
            </button>
          ))}
        </div>
      </div>

      {/* Supabase Realtime Configuration & Auth */}
      <div className="spatial-card rounded-2xl p-3.5 space-y-2.5">
        <div className="flex items-center justify-between">
          <div className="flex items-center gap-2">
            <Link2 className="w-3.5 h-3.5 text-titanium-silver" />
            <span className="text-xs font-semibold text-alabaster uppercase tracking-wide">
              Puente Supabase Realtime
            </span>
          </div>
          {userEmail && (
            <button
              type="button"
              onClick={() => void onSignOut()}
              className="inline-flex items-center gap-1 font-mono text-[10px] text-titanium hover:text-alabaster"
            >
              <LogOut className="w-3 h-3" />
              Cerrar sesión
            </button>
          )}
        </div>

        <div className="grid grid-cols-1 gap-2">
          <input
            type="url"
            value={urlInput}
            onChange={(e) => setUrlInput(e.target.value)}
            placeholder="https://tu-proyecto.supabase.co"
            className="titanium-input rounded-xl px-3 py-1.5 font-mono text-xs placeholder:text-titanium/55"
          />
          <input
            type="password"
            value={keyInput}
            onChange={(e) => setKeyInput(e.target.value)}
            placeholder="Supabase Anon Public Key..."
            className="titanium-input rounded-xl px-3 py-1.5 font-mono text-xs placeholder:text-titanium/55"
          />
        </div>

        {userEmail ? (
          <div className="flex items-center justify-between px-3 py-2 rounded-xl bg-white/[0.04] border border-white/10">
            <div className="flex items-center gap-2">
              <Wifi className="w-3.5 h-3.5 text-polestar-amber" />
              <span className="font-mono text-xs text-alabaster">{userEmail}</span>
            </div>
            <span className="font-mono text-[10px] text-titanium-silver">
              RLS ACTIVO
            </span>
          </div>
        ) : (
          <div className="space-y-2 pt-1">
            <div className="grid grid-cols-2 gap-2">
              <input
                type="email"
                value={email}
                onChange={(e) => setEmail(e.target.value)}
                placeholder="correo@dominio.com"
                className="titanium-input rounded-xl px-3 py-1.5 text-xs placeholder:text-titanium/55"
              />
              <input
                type="password"
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                placeholder="Contraseña"
                className="titanium-input rounded-xl px-3 py-1.5 text-xs placeholder:text-titanium/55"
              />
            </div>

            <div className="flex items-center gap-2">
              <button
                type="button"
                disabled={authBusy}
                onClick={() => void handleAuth(false)}
                className="flex-1 py-1.5 rounded-xl text-xs font-medium bg-alabaster text-obsidian hover:bg-white transition-colors disabled:opacity-50"
              >
                {authBusy ? 'Conectando...' : 'Conectar Ecosistema'}
              </button>
              <button
                type="button"
                disabled={authBusy}
                onClick={() => void handleAuth(true)}
                className="px-3 py-1.5 rounded-xl text-xs font-medium bg-white/[0.06] hover:bg-white/[0.11] border border-white/10 text-alabaster transition-colors"
              >
                Crear cuenta
              </button>
            </div>

            <div className="space-y-1.5 pt-1">
              {authError && (
                <p className="font-mono text-[10px] text-polestar-amber">
                  {authError}
                </p>
              )}
              <button
                type="button"
                onClick={() => onSaveSupabaseConfig(urlInput, keyInput)}
                className="w-full py-1.5 rounded-xl text-[11px] font-mono bg-white/[0.04] hover:bg-white/[0.08] border border-white/10 text-titanium-silver transition-colors"
              >
                Guardar credenciales de puente localmente
              </button>
            </div>
          </div>
        )}
      </div>

      {/* Recent Cross-Device Command Ledger */}
      {recentCommands.length > 0 && (
        <div className="spatial-card rounded-2xl p-3 space-y-1.5">
          <p className="font-mono text-[10px] uppercase tracking-wider text-titanium">
            Registro Realtime (`device_commands`)
          </p>
          <div className="space-y-1.5 max-h-28 overflow-y-auto pr-1">
            {recentCommands.map((cmd) => (
              <div
                key={cmd.id}
                className="flex items-center justify-between text-[11px] px-2.5 py-1.5 rounded-xl bg-obsidian/60 border border-white/[0.06]"
              >
                <div className="flex items-center gap-1.5 font-mono text-titanium-silver truncate">
                  <span>{cmd.source_device}</span>
                  <ArrowRight className="w-3 h-3 text-polestar-amber shrink-0" />
                  <span>{cmd.target_device}</span>
                  <span className="text-alabaster">· {cmd.command_type}</span>
                </div>
                <span className="font-mono text-[10px] text-titanium shrink-0 ml-2">
                  {cmd.status}
                </span>
              </div>
            ))}
          </div>
        </div>
      )}
    </div>
  );
};

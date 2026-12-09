import React, { useState } from 'react';
import { motion } from 'framer-motion';
import { QRCodeSVG } from 'qrcode.react';
import {
  ArrowRight,
  ChevronDown,
  ChevronUp,
  Cloud,
  LogOut,
  Monitor,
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
  const [showCloudAdvanced, setShowCloudAdvanced] = useState(false);
  const [urlInput, setUrlInput] = useState(supabaseUrl);
  const [keyInput, setKeyInput] = useState(supabaseAnonKey);
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [authError, setAuthError] = useState<string | null>(null);
  const [authBusy, setAuthBusy] = useState(false);

  const lanBridge = telemetry.lanBridge;
  const cloudAndroid = devices.find((d) => d.platform === 'ANDROID');
  const isAndroidOnline = Boolean(
    lanBridge?.android_connected || cloudAndroid?.is_online
  );
  const androidDisplayName = lanBridge?.android_connected
    ? lanBridge.android_device_name
    : cloudAndroid?.device_name ?? 'Tu Celular Android';

  const qrValue =
    lanBridge?.qr_payload ||
    JSON.stringify({
      v: 2,
      mode: 'jarvis-lan-direct',
      ip: '192.168.1.10',
      port: 8765,
      pin: '000000',
      host: telemetry.hostname,
      deviceId,
    });

  const formattedPin = lanBridge?.pin
    ? `${lanBridge.pin.slice(0, 3)} ${lanBridge.pin.slice(3)}`
    : '--- ---';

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
      {/* 1. Status Cards: PC + Android */}
      <div className="grid grid-cols-2 gap-2.5">
        <div className="spatial-card rounded-2xl p-3.5 space-y-2">
          <div className="flex items-center justify-between">
            <div className="p-2 rounded-xl bg-white/[0.05] border border-white/10">
              <Monitor className="w-4 h-4 text-alabaster" />
            </div>
            <span className="inline-flex items-center gap-1.5 font-mono text-[10px] px-2 py-0.5 rounded-full bg-white/[0.06] border border-white/15 text-alabaster">
              <span className="w-1.5 h-1.5 rounded-full bg-alabaster" />
              ESTA PC
            </span>
          </div>
          <div>
            <p className="text-xs font-semibold text-alabaster truncate">
              {telemetry.hostname}
            </p>
            <p className="font-mono text-[10px] text-titanium">
              {lanBridge?.lan_ip && lanBridge.lan_ip !== '127.0.0.1'
                ? `Wi-Fi · ${lanBridge.lan_ip}`
                : `CPU ${telemetry.cpu_percent}% · RAM ${telemetry.ram_percent}%`}
            </p>
          </div>
        </div>

        <div className="spatial-card rounded-2xl p-3.5 space-y-2">
          <div className="flex items-center justify-between">
            <div className="p-2 rounded-xl bg-white/[0.05] border border-white/10">
              <Smartphone className="w-4 h-4 text-titanium-silver" />
            </div>
            <span
              className={`inline-flex items-center gap-1.5 font-mono text-[10px] px-2 py-0.5 rounded-full border ${
                isAndroidOnline
                  ? 'bg-polestar-amber/15 border-polestar-amber/40 text-polestar-amber'
                  : 'bg-white/[0.03] border-white/10 text-titanium'
              }`}
            >
              <span
                className={`w-1.5 h-1.5 rounded-full ${
                  isAndroidOnline ? 'bg-polestar-amber' : 'bg-titanium'
                }`}
              />
              {isAndroidOnline ? 'CONECTADO' : 'SIN VINCULAR'}
            </span>
          </div>
          <div>
            <p className="text-xs font-semibold text-alabaster truncate">
              {androidDisplayName}
            </p>
            <p className="font-mono text-[10px] text-titanium truncate">
              {isAndroidOnline
                ? 'Listo para recibir y enviar órdenes'
                : 'Usa el código rápido de abajo'}
            </p>
          </div>
        </div>
      </div>

      {/* 2. Ultra-Simple Zero-Config Pairing Card (Smart-TV / WhatsApp Style — Zero Accounts!) */}
      <div className="spatial-card rounded-2xl p-4 space-y-3">
        <div className="flex items-center justify-between">
          <div className="flex items-center gap-2">
            <Wifi className="w-4 h-4 text-polestar-amber" />
            <h3 className="text-xs font-semibold tracking-wide text-alabaster uppercase">
              Conexión Rápida en 1 Paso (Sin cuentas ni claves)
            </h3>
          </div>
        </div>

        <div className="flex items-center gap-4 p-3 rounded-2xl bg-obsidian/80 border border-white/10">
          <div className="p-2 rounded-xl bg-alabaster shrink-0">
            <QRCodeSVG
              value={qrValue}
              size={96}
              bgColor="#F5F5F7"
              fgColor="#0B0C0E"
              level="M"
            />
          </div>

          <div className="space-y-1.5 min-w-0 flex-1">
            <p className="text-[11px] text-titanium leading-snug">
              Abre <strong className="text-alabaster">JARVIS → Ecosistema</strong> en tu celular (conectado al mismo Wi‑Fi) e ingresa estos 2 datos:
            </p>

            <div className="grid grid-cols-2 gap-2 pt-0.5">
              <div className="px-2.5 py-1.5 rounded-xl bg-white/[0.04] border border-white/10">
                <span className="block font-mono text-[9px] text-titanium uppercase">
                  IP de tu PC
                </span>
                <span className="font-mono text-xs font-semibold text-alabaster select-all">
                  {lanBridge?.lan_ip ?? 'Cargando...'}
                </span>
              </div>

              <div className="px-2.5 py-1.5 rounded-xl bg-polestar-amber/10 border border-polestar-amber/35">
                <span className="block font-mono text-[9px] text-polestar-amber uppercase">
                  Código PIN
                </span>
                <span className="font-mono text-sm font-bold tracking-wider text-alabaster select-all">
                  {formattedPin}
                </span>
              </div>
            </div>
          </div>
        </div>

        {/* One-tap test buttons */}
        <div className="flex flex-wrap gap-1.5 pt-0.5">
          {[
            'Jarvis, abre YouTube en mi computadora',
            'Estado de CPU y RAM en mi PC',
          ].map((sample) => (
            <button
              key={sample}
              type="button"
              onClick={() => onSimulateIncomingAndroidCommand(sample)}
              className="inline-flex items-center gap-1.5 text-[11px] px-2.5 py-1.5 rounded-xl bg-white/[0.04] hover:bg-white/[0.09] border border-white/10 text-titanium-silver hover:text-alabaster transition-colors"
            >
              <Send className="w-3 h-3 text-polestar-amber" />
              <span>Probar: “{sample}”</span>
            </button>
          ))}
        </div>
      </div>

      {/* 3. Collapsible Advanced Cloud Mode (Only for outside-home 4G/5G via Supabase) */}
      <div className="spatial-card rounded-2xl overflow-hidden">
        <button
          type="button"
          onClick={() => setShowCloudAdvanced((v) => !v)}
          className="w-full px-4 py-3 flex items-center justify-between text-left hover:bg-white/[0.03] transition-colors"
        >
          <div className="flex items-center gap-2">
            <Cloud className="w-3.5 h-3.5 text-titanium-silver" />
            <div>
              <span className="text-xs font-medium text-titanium-silver block">
                Modo Nube Fuera de Casa (Opcional · Avanzado)
              </span>
              <span className="text-[10px] text-titanium block">
                Solo si quieres controlar tu PC con datos móviles 4G/5G lejos de tu Wi‑Fi
              </span>
            </div>
          </div>
          {showCloudAdvanced ? (
            <ChevronUp className="w-4 h-4 text-titanium" />
          ) : (
            <ChevronDown className="w-4 h-4 text-titanium" />
          )}
        </button>

        {showCloudAdvanced && (
          <motion.div
            initial={{ opacity: 0 }}
            animate={{ opacity: 1 }}
            className="px-4 pb-4 pt-1 space-y-2.5 border-t border-white/[0.06]"
          >
            {userEmail && (
              <div className="flex justify-end">
                <button
                  type="button"
                  onClick={() => void onSignOut()}
                  className="inline-flex items-center gap-1 font-mono text-[10px] text-titanium hover:text-alabaster"
                >
                  <LogOut className="w-3 h-3" />
                  Cerrar sesión nube
                </button>
              </div>
            )}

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
                <span className="font-mono text-xs text-alabaster">{userEmail}</span>
                <span className="font-mono text-[10px] text-polestar-amber">NUBE ACTIVA</span>
              </div>
            ) : (
              <div className="space-y-2">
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
                    {authBusy ? 'Conectando...' : 'Iniciar sesión'}
                  </button>
                  <button
                    type="button"
                    disabled={authBusy}
                    onClick={() => void handleAuth(true)}
                    className="px-3 py-1.5 rounded-xl text-xs font-medium bg-white/[0.06] border border-white/10 text-alabaster"
                  >
                    Crear cuenta
                  </button>
                </div>
                {authError && (
                  <p className="font-mono text-[10px] text-polestar-amber">{authError}</p>
                )}
              </div>
            )}
          </motion.div>
        )}
      </div>

      {recentCommands.length > 0 && (
        <div className="spatial-card rounded-2xl p-3 space-y-1.5">
          <p className="font-mono text-[10px] uppercase tracking-wider text-titanium">
            Actividad Reciente Entre Dispositivos
          </p>
          <div className="space-y-1.5 max-h-24 overflow-y-auto pr-1">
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

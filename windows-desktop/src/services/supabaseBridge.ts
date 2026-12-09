/**
 * SupabaseRealtimeBridge — Connects Windows 11 Island & Android Phone as one unified real-time ecosystem.
 * Subscribes to `device_commands` where `target_device = 'WINDOWS'` and updates execution status instantaneously.
 */

import { createClient, RealtimeChannel, SupabaseClient, User } from '@supabase/supabase-js';
import {
  ConnectedDeviceRecord,
  DeviceCommandRecord,
  DevicePlatform,
  JarvisCommandType,
} from '../types/jarvis';

export class SupabaseRealtimeBridge {
  private client: SupabaseClient | null = null;
  private commandChannel: RealtimeChannel | null = null;
  private deviceKey: string;

  constructor(url: string, anonKey: string, deviceKey: string) {
    this.deviceKey = deviceKey;
    if (url.startsWith('https://') && anonKey.length > 20) {
      this.client = createClient(url, anonKey, {
        auth: {
          persistSession: true,
          autoRefreshToken: true,
        },
      });
    }
  }

  public isConfigured(): boolean {
    return this.client !== null;
  }

  public async getSessionUser(): Promise<User | null> {
    if (!this.client) return null;
    const { data } = await this.client.auth.getUser();
    return data.user ?? null;
  }

  public async signInWithEmail(email: string, password: string): Promise<User> {
    if (!this.client) {
      throw new Error('Configura primero la URL y Anon Key de Supabase.');
    }
    const { data, error } = await this.client.auth.signInWithPassword({
      email: email.trim(),
      password,
    });
    if (error || !data.user) {
      throw new Error(error?.message ?? 'No se pudo iniciar sesión.');
    }
    return data.user;
  }

  public async signUpWithEmail(email: string, password: string): Promise<User | null> {
    if (!this.client) {
      throw new Error('Configura primero la URL y Anon Key de Supabase.');
    }
    const { data, error } = await this.client.auth.signUp({
      email: email.trim(),
      password,
    });
    if (error) {
      throw new Error(error.message);
    }
    return data.user ?? null;
  }

  public async signOut(): Promise<void> {
    if (!this.client) return;
    await this.unsubscribe();
    await this.client.auth.signOut();
  }

  public async upsertWindowsDevicePresence(
    userId: string,
    deviceName: string,
    telemetry: Record<string, unknown>
  ): Promise<void> {
    if (!this.client) return;
    await this.client.from('user_devices').upsert(
      {
        user_id: userId,
        device_key: this.deviceKey,
        device_name: deviceName,
        platform: 'WINDOWS',
        is_online: true,
        app_version: '1.0.0',
        telemetry_json: telemetry,
        last_seen_at: new Date().toISOString(),
      },
      { onConflict: 'user_id,device_key' }
    );
  }

  public async listEcosystemDevices(): Promise<ConnectedDeviceRecord[]> {
    if (!this.client) return [];
    const { data } = await this.client
      .from('user_devices')
      .select('*')
      .order('last_seen_at', { ascending: false });
    return (data as ConnectedDeviceRecord[]) ?? [];
  }

  public async listRecentCommands(limit = 8): Promise<DeviceCommandRecord[]> {
    if (!this.client) return [];
    const { data } = await this.client
      .from('device_commands')
      .select('*')
      .order('created_at', { ascending: false })
      .limit(limit);
    return (data as DeviceCommandRecord[]) ?? [];
  }

  public async dispatchRemoteCommand(params: {
    userId: string;
    sourceDevice: DevicePlatform;
    targetDevice: DevicePlatform;
    commandType: JarvisCommandType;
    payload: Record<string, unknown>;
    providerUsed?: string;
    latencyMs?: number;
  }): Promise<DeviceCommandRecord | null> {
    if (!this.client) return null;

    const { data, error } = await this.client
      .from('device_commands')
      .insert({
        user_id: params.userId,
        source_device: params.sourceDevice,
        target_device: params.targetDevice,
        command_type: params.commandType,
        payload_json: params.payload,
        status: 'PENDING',
        provider_used: params.providerUsed ?? null,
        latency_ms: params.latencyMs ?? null,
      })
      .select('*')
      .single();

    if (error) {
      throw new Error(error.message);
    }

    return data as DeviceCommandRecord;
  }

  public async markCommandResult(
    commandId: string,
    status: 'EXECUTING' | 'COMPLETED' | 'FAILED',
    responseText: string
  ): Promise<void> {
    if (!this.client) return;
    await this.client
      .from('device_commands')
      .update({
        status,
        response_text: responseText,
      })
      .eq('id', commandId);
  }

  public subscribeToRealtimeEcosystem(
    userId: string,
    onIncomingWindowsCommand: (cmd: DeviceCommandRecord) => void,
    onCommandStatusChanged: (cmd: DeviceCommandRecord) => void,
    onDeviceChanged: () => void
  ): void {
    if (!this.client) return;

    void this.unsubscribe();

    this.commandChannel = this.client
      .channel(`jarvis-bridge-${userId}`)
      .on(
        'postgres_changes',
        {
          event: 'INSERT',
          schema: 'public',
          table: 'device_commands',
          filter: `user_id=eq.${userId}`,
        },
        (payload) => {
          const cmd = payload.new as DeviceCommandRecord;
          if (cmd.target_device === 'WINDOWS' && cmd.status === 'PENDING') {
            onIncomingWindowsCommand(cmd);
          } else {
            onCommandStatusChanged(cmd);
          }
        }
      )
      .on(
        'postgres_changes',
        {
          event: 'UPDATE',
          schema: 'public',
          table: 'device_commands',
          filter: `user_id=eq.${userId}`,
        },
        (payload) => {
          const cmd = payload.new as DeviceCommandRecord;
          onCommandStatusChanged(cmd);
        }
      )
      .on(
        'postgres_changes',
        {
          event: '*',
          schema: 'public',
          table: 'user_devices',
          filter: `user_id=eq.${userId}`,
        },
        () => {
          onDeviceChanged();
        }
      )
      .subscribe();
  }

  public async unsubscribe(): Promise<void> {
    if (this.client && this.commandChannel) {
      await this.client.removeChannel(this.commandChannel);
      this.commandChannel = null;
    }
  }
}

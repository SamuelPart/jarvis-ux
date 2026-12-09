/**
 * JarvisMemoryStore — Persistent Conversational & Long-Term User Facts Engine.
 * Gives JARVIS durable episodic context across restarts so it remembers user preferences,
 * prior requests, follow-up pronouns ("ábrelo", "escribe eso", "busca sobre lo que dijimos"),
 * and personal details.
 */

import { ConversationTurn } from '../types/jarvis';

const HISTORY_STORAGE_KEY = 'jarvis.memory.history.v1';
const FACTS_STORAGE_KEY = 'jarvis.memory.facts.v1';
const MAX_STORED_TURNS = 40;
const MAX_STORED_FACTS = 30;

export function loadConversationHistory(): ConversationTurn[] {
  try {
    const raw = localStorage.getItem(HISTORY_STORAGE_KEY);
    if (!raw) return [];
    const parsed = JSON.parse(raw) as ConversationTurn[];
    return Array.isArray(parsed) ? parsed.slice(-MAX_STORED_TURNS) : [];
  } catch {
    return [];
  }
}

export function saveConversationHistory(turns: ConversationTurn[]): void {
  try {
    localStorage.setItem(
      HISTORY_STORAGE_KEY,
      JSON.stringify(turns.slice(-MAX_STORED_TURNS))
    );
  } catch {
    // Ignore storage quota errors
  }
}

export function loadUserFacts(): string[] {
  try {
    const raw = localStorage.getItem(FACTS_STORAGE_KEY);
    if (!raw) return [];
    const parsed = JSON.parse(raw) as string[];
    return Array.isArray(parsed) ? parsed.slice(-MAX_STORED_FACTS) : [];
  } catch {
    return [];
  }
}

export function appendUserFact(fact: string | null | undefined): string[] {
  const current = loadUserFacts();
  const clean = (fact ?? '').trim();
  if (!clean || clean.length < 4) return current;

  const normalized = clean.toLowerCase();
  if (current.some((f) => f.toLowerCase() === normalized)) {
    return current;
  }

  const next = [...current, clean].slice(-MAX_STORED_FACTS);
  try {
    localStorage.setItem(FACTS_STORAGE_KEY, JSON.stringify(next));
  } catch {
    // Ignore
  }
  return next;
}

export function clearJarvisMemory(): void {
  localStorage.removeItem(HISTORY_STORAGE_KEY);
  localStorage.removeItem(FACTS_STORAGE_KEY);
}

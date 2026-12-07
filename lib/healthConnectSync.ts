// @ts-nocheck
/**
 * Schreibt den Beginn jedes Fastens als "letzte Mahlzeit" nach Health Connect.
 * OmniHealth liest diese Einträge (nur von dieser App) und nutzt sie für den Abstand
 * zwischen letzter Mahlzeit und Zubettgehen.
 *
 * - Ein Eintrag pro KALENDERTAG des Fastenbeginns: clientRecordId = "fasten_meal_d_<YYYY-MM-DD>".
 *   Wird die Startzeit nachträglich geändert (16:30 -> 18:00), überschreibt der neue Wert
 *   denselben Eintrag per Upsert — ohne Löschen. clientRecordVersion = Zeitpunkt des Schreibens,
 *   damit die neuere Fassung immer gewinnt.
 * - Löschen ist nur noch für Tage nötig, an denen gar kein Fasten mehr beginnt (gelöscht oder
 *   über Mitternacht verschoben). Es läuft NACH dem Schreiben und darf scheitern
 *   (deleteRecordsByUuids hängt in der Bibliothek teils, Issue #161) — offene Löschungen werden
 *   gemerkt und beim nächsten Abgleich erneut versucht.
 * - Nur die letzten 35 Tage werden abgeglichen; ältere Einträge bleiben unangetastet.
 *
 * Dez 2026 — zusätzlich FASTENENDE und JOKER-Tage (gleicher Upsert-Mechanismus, eigene IDs):
 *   "fasten_end_d_<Tag>"   name "Fastenende" zum Zeitpunkt des Fastenendes (erste Mahlzeit)
 *   "fasten_joker_d_<Tag>" name "Joker", 12:00 Uhr des Tages
 * OmniHealth unterscheidet die Einträge über `name` und berechnet daraus Fastendauer und
 * Essfenster. WICHTIG: OmniHealth ab Dez 2026 zuerst aktualisieren — ältere Versionen lesen
 * jeden FastenTracker-Eintrag als "letzte Mahlzeit".
 */
import { Platform } from 'react-native';
import AsyncStorage from '@react-native-async-storage/async-storage';
import {
  initialize, getSdkStatus, SdkAvailabilityStatus, getGrantedPermissions,
  requestPermission, insertRecords, deleteRecordsByUuids,
} from 'react-native-health-connect';

const KEY_WRITTEN  = 'hcMealDays_v2';      // { clientRecordId: startMs } zuletzt geschrieben
const KEY_PENDING  = 'hcMealPendingDel_v2'; // clientRecordIds, deren Löschung noch aussteht
const KEY_OLD      = 'hcMealIds_v1';        // Einträge der ersten Version (ID je Startzeit)
const KEY_ASKED    = 'hcMealAsked_v1';
const WINDOW_DAYS  = 35;
const PREFIX       = 'fasten_meal_d_';
const PREFIX_END   = 'fasten_end_d_';
const PREFIX_JOKER = 'fasten_joker_d_';
const NAME_OF      = { [PREFIX]: 'Fastenstart', [PREFIX_END]: 'Fastenende', [PREFIX_JOKER]: 'Joker' };
const prefixOf     = (id) => [PREFIX_END, PREFIX_JOKER, PREFIX].find(p => id.startsWith(p)) || PREFIX;
const PERM         = { accessType: 'write', recordType: 'Nutrition' };

const withTimeout = (p, ms = 10000) =>
  Promise.race([p, new Promise((_, rej) => setTimeout(() => rej(new Error('timeout')), ms))]);

const hasWrite = (granted) =>
  (granted || []).some(p => p.recordType === 'Nutrition' && p.accessType === 'write');

const localDay = (ms) => {
  const d = new Date(ms);
  const p = (n) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`;
};

const readJson = async (key, fallback) => {
  try { return JSON.parse((await AsyncStorage.getItem(key)) || '') ?? fallback; } catch { return fallback; }
};

let running = false;
// Kommt ein Aufruf, während noch ein Abgleich läuft (z. B. hängendes Löschen, bis 10 s), wird er
// NICHT verworfen, sondern danach mit dem neuesten Stand nachgeholt. Vorher ging eine Startzeit-
// Änderung in diesem Fenster verloren und Health Connect behielt den alten Wert.
let queued = null;

export async function syncLastMeals(history, isFasting, startTime, opts = {}) {
  if (Platform.OS !== 'android') return;
  if (running) { queued = [history, isFasting, startTime, opts]; return; }
  const { askPermission = false } = opts;
  running = true;
  try {
    const status = await getSdkStatus();
    if (status !== SdkAvailabilityStatus.SDK_AVAILABLE) return;
    if (!(await initialize())) return;

    if (!hasWrite(await getGrantedPermissions())) {
      // Nur einmal von selbst fragen; danach nur noch auf ausdrücklichen Wunsch
      if ((await AsyncStorage.getItem(KEY_ASKED)) && !askPermission) return;
      await AsyncStorage.setItem(KEY_ASKED, '1');
      if (!hasWrite(await requestPermission([PERM]))) return;
    }

    const now = Date.now();
    const cutoff = now - WINDOW_DAYS * 86400000;

    // Gewünschter Stand: je Kalendertag der späteste Fastenbeginn, das späteste Fastenende
    // und ein Joker-Marker. Felder laut index.tsx (abgeglichen 2.12.2026):
    //   Fasten: { type: 'fast', start, end, ... }  — das laufende Fasten steht NICHT in der
    //           History, sondern kommt über isFasting/startTime
    //   Joker:  { type: 'joker', start = end = Einlösezeitpunkt } — Tag = lokales Datum von end
    //           (wie im Duplicate-Guard in index.tsx)
    // Urlaubstage (type 'vacation') werden bewusst NICHT geschrieben: OmniHealth erkennt Urlaub
    // selbst, und ein Urlaubstag sagt nichts über das Essverhalten.
    const starts = [], ends = [], jokers = [];
    for (const e of history || []) {
      if (e.type === 'fast' && e.start) starts.push(new Date(e.start).getTime());
      if (e.type === 'fast' && e.end)   ends.push(new Date(e.end).getTime());
      if (e.type === 'joker') {
        const t = e.end || e.start;
        if (t) jokers.push(new Date(`${localDay(new Date(t).getTime())}T12:00:00`).getTime());
      }
    }
    if (isFasting && startTime) starts.push(new Date(startTime).getTime());
    const desired = {};
    const add = (prefix, raw) => {
      const ms = Math.floor(raw / 60000) * 60000;
      if (ms < cutoff || ms > now) return;
      const id = prefix + localDay(ms);
      if (!desired[id] || ms > desired[id]) desired[id] = ms;
    };
    starts.forEach(ms => add(PREFIX, ms));
    ends.forEach(ms => add(PREFIX_END, ms));
    jokers.forEach(ms => add(PREFIX_JOKER, ms));

    const prev = await readJson(KEY_WRITTEN, {});
    let pending = await readJson(KEY_PENDING, []);

    // Einmalig: Einträge der ersten Version zum Löschen vormerken
    const old = await readJson(KEY_OLD, null);
    if (Array.isArray(old)) {
      pending = [...new Set([...pending, ...old])];
      await AsyncStorage.setItem(KEY_PENDING, JSON.stringify(pending));
      await AsyncStorage.removeItem(KEY_OLD);
    }

    // 1) Schreiben (Upsert) — neue oder geänderte Tage
    const changed = Object.keys(desired).filter(id => prev[id] !== desired[id]);
    if (changed.length) {
      await withTimeout(insertRecords(changed.map(id => ({
        recordType: 'Nutrition',
        startTime: new Date(desired[id] - 60000).toISOString(),
        endTime: new Date(desired[id]).toISOString(),
        name: NAME_OF[prefixOf(id)],
        mealType: 0, // unbekannt
        metadata: { clientRecordId: id, clientRecordVersion: now },
      }))));
    }
    // Stand sichern, BEVOR gelöscht wird — ein hängendes Löschen kostet so keinen Schreibvorgang
    await AsyncStorage.setItem(KEY_WRITTEN, JSON.stringify(desired));

    // 2) Löschen — Tage ohne Fastenbeginn mehr (nur im Fenster) plus offene Altlasten
    const dayOf = (id) => new Date(`${id.slice(prefixOf(id).length)}T12:00:00`).getTime();
    const vanished = Object.keys(prev).filter(id => !desired[id] && dayOf(id) >= cutoff);
    pending = [...new Set([...pending, ...vanished])].filter(id => !desired[id]);
    if (pending.length) {
      await AsyncStorage.setItem(KEY_PENDING, JSON.stringify(pending));
      await withTimeout(deleteRecordsByUuids('Nutrition', [], pending));
      await AsyncStorage.setItem(KEY_PENDING, '[]');
    }
  } catch (e) {
    console.warn('HC-Sync Mahlzeiten:', e?.message);
  } finally {
    running = false;
    if (queued) {
      const args = queued;
      queued = null;
      syncLastMeals(...args);
    }
  }
}
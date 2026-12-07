// @ts-nocheck
import React, { useState, useEffect, useRef, useCallback, useMemo } from 'react';
import { StyleSheet, Text, View, TouchableOpacity, Pressable, Animated, ScrollView, FlatList, TextInput, KeyboardAvoidingView, AppState, Image, StatusBar, Alert, Platform, Switch, BackHandler, ToastAndroid, Modal } from 'react-native';
import { SafeAreaView, useSafeAreaInsets } from 'react-native-safe-area-context';
import AsyncStorage from '@react-native-async-storage/async-storage';
import Svg, { Circle } from 'react-native-svg';
import { Play, Square, Clock, History, Trash2, Flame, Ticket, Plus, Minus, Edit2, X, Save, Settings, Plane, Bell, Lock, Check, ChevronUp, ChevronDown, ChevronLeft, ChevronRight, ClipboardList, ShieldCheck, Activity, Zap, Info, TrendingUp, UtensilsCrossed, BarChart2 } from 'lucide-react-native';
import { useFocusEffect, useNavigation } from 'expo-router';
import * as Notifications from 'expo-notifications';
import * as Haptics from 'expo-haptics';
import * as Sharing from 'expo-sharing';
import * as FileSystem from 'expo-file-system/legacy';
import * as DocumentPicker from 'expo-document-picker';
import Constants from 'expo-constants';
import * as Application from 'expo-application';
import DeviceInfo from 'react-native-device-info';
import * as SplashScreen from 'expo-splash-screen';
import * as Localization from 'expo-localization';
import { I18n } from 'i18n-js';
import i18n, { t, currentLang } from './translations';
const LOCALE = currentLang === 'de' ? 'de-DE' : 'en-GB';
import { syncLastMeals } from '../../lib/healthConnectSync';

// --- CONFIG ---
Notifications.setNotificationHandler({
  handleNotification: async () => ({ shouldShowBanner: true, shouldShowList: true, shouldPlaySound: true, shouldSetBadge: false }),
});

const isExpoGo = Constants.executionEnvironment === 'storeClient';
const ANDROID_CHANNEL_ID = 'fasten-tracker-reminders';

// --- DYNAMISCHE VERSIONIERUNG (Android Studio / Bare Workflow) ---
let appVer = '3.1.0';
let buildNum = '1';

try {
  // 1. Hole die Werte von DeviceInfo (absoluter Bare Workflow Standard)
  const diVer = typeof DeviceInfo !== 'undefined' && DeviceInfo.getVersion ? DeviceInfo.getVersion() : null;
  const diBuild = typeof DeviceInfo !== 'undefined' && DeviceInfo.getBuildNumber ? DeviceInfo.getBuildNumber() : null;
  
  // 2. Fallback auf Expo Application
  const appVerNative = typeof Application !== 'undefined' ? Application.nativeApplicationVersion : null;
  const appBuildNative = typeof Application !== 'undefined' ? Application.nativeBuildVersion : null;

  // Bevorzuge DeviceInfo, dann Application, dann Constants
  const rawAppVer = diVer || appVerNative || Constants?.nativeAppVersion || '3.1.0';
  const rawBuildNum = diBuild || appBuildNative || Constants?.nativeBuildVersion || '1';

  appVer = String(rawAppVer);
  buildNum = String(rawBuildNum);

  // Falls die nativeApplicationVersion den Unterstrich enthält (z.B. "1.2.0_20240526_1430")
  if (appVer.includes('_')) {
    const parts = appVer.split('_');
    appVer = parts[0];
    
    // EXTRA-SCHUTZ: Wenn die buildNum versagt hat (und auf "1" steht),
    // schnappen wir uns das Datum direkt aus deinem Gradle versionName!
    if (parts.length > 1 && parts[1].length >= 8 && buildNum === '1') {
      buildNum = parts[1]; // yyyyMMdd
    }
  }
} catch (error) {
  // Stiller Fallback, falls die Native Brücke fehlt
  console.log("Could not read native version", error);
}

// Die finale Variable im gewünschten Format: "vx.x.x Build yyyyMMdd"
const APP_VERSION = `v${appVer} Build ${buildNum}`;
const SCHEMA_VERSION = 2; // v2: jokers no longer persisted (derived from batches+import)

// --- WHEEL PICKER ---
// Robust gegen Android-Eigenheiten:
//  · ScrollView statt FlatList (max. 60 Einträge, keine Virtualisierung nötig)
//  · Übernahme erst, wenn das Scrollen 150 ms lang ruht (Debounce) – onMomentumScrollEnd feuert
//    auf Android nicht zuverlässig; früher blieb das Rad dann im "scrollt noch"-Zustand hängen
//  · kein erneutes Animieren, wenn bereits exakt eingerastet (verhindert Endlos-Korrekturen)
const WHEEL_ITEM_H = 44;
const WHEEL_VISIBLE = 5;

const WheelColumn = React.memo(({ values, selected, onChange, label, width = 56 }) => {
  const scrollRef = useRef(null);
  const [isEditing, setIsEditing] = useState(false);
  const [draft, setDraft] = useState('');
  const interacting = useRef(false);
  const settleTimer = useRef(null);
  const lastOffset = useRef(0);
  const committed = useRef(selected);
  const onChangeRef = useRef(onChange);
  onChangeRef.current = onChange;

  const clampIdx = (idx) => Math.max(0, Math.min(values.length - 1, idx));
  const selectedIndex = Math.max(0, values.indexOf(selected));

  const scrollToIndex = (idx, animated) => {
    const y = clampIdx(idx) * WHEEL_ITEM_H;
    lastOffset.current = y;
    scrollRef.current?.scrollTo({ y, animated });
  };

  // Externe Änderungen (z. B. "Jetzt", Tag-Korrektur bei Monatswechsel) übernehmen – aber nie während der Nutzer dreht
  useEffect(() => {
    committed.current = selected;
    if (!interacting.current) scrollToIndex(selectedIndex, false);
  }, [selected, values.length]);

  useEffect(() => () => clearTimeout(settleTimer.current), []);

  const commit = () => {
    clearTimeout(settleTimer.current);
    interacting.current = false;
    const idx = clampIdx(Math.round(lastOffset.current / WHEEL_ITEM_H));
    if (Math.abs(lastOffset.current - idx * WHEEL_ITEM_H) > 1) scrollToIndex(idx, true);
    const v = values[idx];
    if (v !== committed.current) {
      committed.current = v;
      onChangeRef.current(v);
    }
  };
  const scheduleCommit = () => {
    clearTimeout(settleTimer.current);
    settleTimer.current = setTimeout(commit, 150);
  };
  const startInteraction = () => { interacting.current = true; clearTimeout(settleTimer.current); };

  const handleEditConfirm = (value) => {
    const v = (value ?? draft).toString().trim();
    const padded = v.padStart(2, '0');
    const match = values.includes(padded) ? padded : values.includes(v) ? v : null;
    if (match) {
      committed.current = match;
      onChangeRef.current(match);
      setTimeout(() => scrollToIndex(values.indexOf(match), true), 50);
    }
    setIsEditing(false);
    setDraft('');
  };

  return (
    <View style={{ alignItems: 'center', width }}>
      {label && <Text style={{ color: '#64748B', fontSize: 10, fontWeight: '600', marginBottom: 4 }}>{label}</Text>}
      <View style={{ height: WHEEL_ITEM_H * WHEEL_VISIBLE, overflow: 'hidden', position: 'relative' }}>
        {/* highlight bar */}
        <View pointerEvents="none" style={{ position: 'absolute', top: WHEEL_ITEM_H * 2, height: WHEEL_ITEM_H, left: 0, right: 0, backgroundColor: 'rgba(249,115,22,0.12)', borderRadius: 8, borderTopWidth: 1, borderBottomWidth: 1, borderColor: '#FF6D00', zIndex: 3 }} />

        {/* inline text input */}
        {isEditing && (
          <View pointerEvents="box-none" style={{ position: 'absolute', top: WHEEL_ITEM_H * 2, height: WHEEL_ITEM_H, left: 0, right: 0, zIndex: 4, justifyContent: 'center', alignItems: 'center', backgroundColor: '#1E293B', borderRadius: 8 }}>
            <TextInput
              style={{ color: '#FF6D00', fontSize: 22, fontWeight: 'bold', textAlign: 'center', width: '100%', height: WHEEL_ITEM_H }}
              value={draft}
              onChangeText={setDraft}
              onSubmitEditing={() => handleEditConfirm(draft)}
              onEndEditing={() => handleEditConfirm(draft)}
              keyboardType="numeric"
              autoFocus
              selectTextOnFocus
              maxLength={4}
              returnKeyType="done"
              blurOnSubmit
            />
          </View>
        )}

        <ScrollView
          ref={scrollRef}
          showsVerticalScrollIndicator={false}
          snapToInterval={WHEEL_ITEM_H}
          decelerationRate="normal"
          contentContainerStyle={{ paddingVertical: WHEEL_ITEM_H * 2 }}
          contentOffset={{ x: 0, y: selectedIndex * WHEEL_ITEM_H }}
          onLayout={() => scrollToIndex(selectedIndex, false)}
          scrollEnabled={!isEditing}
          scrollEventThrottle={16}
          nestedScrollEnabled
          overScrollMode="never"
          onScrollBeginDrag={startInteraction}
          onMomentumScrollBegin={startInteraction}
          onScroll={e => {
            lastOffset.current = e.nativeEvent.contentOffset.y;
            if (interacting.current) scheduleCommit();
          }}
          onScrollEndDrag={e => { lastOffset.current = e.nativeEvent.contentOffset.y; scheduleCommit(); }}
          onMomentumScrollEnd={e => { lastOffset.current = e.nativeEvent.contentOffset.y; commit(); }}
        >
          {values.map((item, idx) => {
            const isSelected = item === selected;
            return (
              <TouchableOpacity
                key={item}
                activeOpacity={0.7}
                onPress={() => {
                  if (isSelected) { setDraft(item); setIsEditing(true); }
                  else { scrollToIndex(idx, true); committed.current = item; onChangeRef.current(item); }
                }}
                style={{ height: WHEEL_ITEM_H, justifyContent: 'center', alignItems: 'center', width }}
              >
                <Text style={{
                  color: isSelected ? 'white' : '#64748B',
                  fontSize: isSelected ? 22 : 17,
                  fontWeight: isSelected ? 'bold' : 'normal',
                }}>{item}</Text>
              </TouchableOpacity>
            );
          })}
        </ScrollView>
      </View>
    </View>
  );
});

const pad = (n) => n.toString().padStart(2, '0');
const range = (from, to, fmt = (n) => pad(n)) => Array.from({ length: to - from + 1 }, (_, i) => fmt(from + i));
const daysInMonth = (y, m) => new Date(y, m + 1, 0).getDate();
const PICKER_MONTHS = range(1, 12);
const PICKER_YEARS  = range(2020, 2035, (n) => n.toString());
const PICKER_HOURS  = range(0, 23);
const PICKER_MINS   = range(0, 59);

// React.memo: die App rendert wegen der Timer jede Sekunde neu – der Picker nur, wenn sich sein Datum ändert.
const DateTimePicker = React.memo(({ date, setDate, mode = 'datetime' }) => {
  const y = date.getFullYear(); const m = date.getMonth();
  const days = useMemo(() => range(1, daysInMonth(y, m)), [y, m]);

  // Funktionales Update: zwei schnell nacheinander gedrehte Räder überschreiben sich nicht mehr gegenseitig.
  // Tag wird bei Monats-/Jahreswechsel begrenzt (31.01. → Februar = 28./29.02. statt 03.03.).
  const set = useCallback((field, val) => {
    const n = parseInt(val, 10);
    setDate(prev => {
      const d = new Date(prev);
      if (field === 'date') d.setDate(Math.min(n, daysInMonth(d.getFullYear(), d.getMonth())));
      if (field === 'month' || field === 'year') {
        const day = d.getDate();
        d.setDate(1);
        if (field === 'month') d.setMonth(n - 1); else d.setFullYear(n);
        d.setDate(Math.min(day, daysInMonth(d.getFullYear(), d.getMonth())));
      }
      if (field === 'hour') d.setHours(n);
      if (field === 'minute') d.setMinutes(n);
      d.setSeconds(0, 0);
      return d;
    });
  }, [setDate]);

  const setNow = () => { const now = new Date(); now.setSeconds(0, 0); setDate(now); };
  const sep = (c) => <Text style={{ color: '#64748B', fontSize: 18, marginBottom: 22, fontWeight: 'bold' }}>{c}</Text>;

  return (
    <View style={{ alignItems: 'center' }}>
      <View style={{ flexDirection: 'row', alignItems: 'flex-end', justifyContent: 'center', gap: 2 }}>
        {mode === 'datetime' && (<>
          <WheelColumn values={days}          selected={pad(date.getDate())}      onChange={v => set('date', v)}  label={t("wheelDay")} />
          {sep('.')}
          <WheelColumn values={PICKER_MONTHS} selected={pad(m + 1)}               onChange={v => set('month', v)} label={t("wheelMonth")} />
          {sep('.')}
          <WheelColumn values={PICKER_YEARS}  selected={y.toString()}             onChange={v => set('year', v)}  label={t("wheelYear")} width={68} />
          <View style={{ width: 12 }} />
        </>)}
        <WheelColumn values={PICKER_HOURS} selected={pad(date.getHours())}   onChange={v => set('hour', v)}   label={t("wheelHour")} />
        {sep(':')}
        <WheelColumn values={PICKER_MINS}  selected={pad(date.getMinutes())} onChange={v => set('minute', v)} label={t("wheelMinute")} />
      </View>
      <TouchableOpacity onPress={setNow} activeOpacity={0.7}
        style={{ marginTop: 10, paddingVertical: 6, paddingHorizontal: 18, borderRadius: 16, borderWidth: 1, borderColor: '#FF6D00', backgroundColor: 'rgba(255,109,0,0.10)' }}>
        <Text style={{ color: '#FF6D00', fontWeight: 'bold', fontSize: 13 }}>{mode === 'time' ? t("pickerNowTime") : t("pickerNow")}</Text>
      </TouchableOpacity>
    </View>
  );
});

// --- ZIEL-TOLERANZ & GNADENFRIST (feste Minuten statt Prozent) ---
// · bis 10 Min. unter dem Ziel  → zählt als voll erreicht (verbraucht nichts)
// · bis 60 Min. unter dem Ziel  → Gnadenfrist (max. 1× pro Woche)
const FULL_TOLERANCE_MIN = 10;
const GRACE_WINDOW_MIN = 60;
const classifyFast = (durationMs, targetHours) => {
  const shortMin = targetHours * 60 - durationMs / 60000;
  const reached = shortMin <= FULL_TOLERANCE_MIN;
  const nearMiss = !reached && shortMin <= GRACE_WINDOW_MIN;
  return { reached, nearMiss };
};

// --- NAVIGATION BAR ITEM (an Material 3 Expressive angelehnt) ---
// Aktiver Tab: tonale Pille hinter dem Icon, die per Feder-Animation aus der Mitte aufzieht;
// Icon wird gefüllt, Label fett. Ripple (State-Layer) beim Tippen.
const NAV_INDICATOR_BG = '#4A2C17';   // tonaler Container zu #FF6D00 (deckend statt halbtransparent)
const NAV_ON_INDICATOR = '#FFDCC7';   // Icon-Farbe auf dem Indikator
const NavBarItem = ({ active, label, Icon, onPress }) => {
  const anim = useRef(new Animated.Value(active ? 1 : 0)).current;
  useEffect(() => {
    Animated.spring(anim, { toValue: active ? 1 : 0, useNativeDriver: true, damping: 14, stiffness: 220, mass: 0.8 }).start();
  }, [active]);
  return (
    <Pressable
      onPress={onPress}
      accessibilityRole="tab"
      accessibilityState={{ selected: active }}
      android_ripple={{ color: 'rgba(255,220,199,0.12)', borderless: true, radius: 36 }}
      style={{ flex: 1, alignItems: 'center', paddingTop: 12, paddingBottom: 4, minHeight: 64 }}
    >
      <View style={{ width: 64, height: 32, alignItems: 'center', justifyContent: 'center' }}>
        <Animated.View style={{
          position: 'absolute', top: 0, left: 0, width: 64, height: 32, borderRadius: 16,
          backgroundColor: NAV_INDICATOR_BG,
          opacity: anim,
          transform: [{ scaleX: anim.interpolate({ inputRange: [0, 1], outputRange: [0.4, 1] }) }],
        }} />
        <Icon size={24} color={active ? NAV_ON_INDICATOR : '#94A3B8'} fill={active ? NAV_ON_INDICATOR : 'none'} strokeWidth={active ? 2.2 : 1.8} />
      </View>
      <Text style={{ marginTop: 4, fontSize: 12, letterSpacing: 0.3, color: active ? '#F1F5F9' : '#94A3B8', fontWeight: active ? '700' : '500' }}>{label}</Text>
    </Pressable>
  );
};

// --- PURE JOKER HELPERS (module-level, no React state) ---
// Cosine decay for import jokers: f(t) = N * 0.5 * (1 + cos(π*t/365))
// Interpretation: decayFactor is applied to the *remaining* (orig - spent) pool, not as a hard ceiling.
// This avoids the situation where decay rounds below the spent count and silently wipes earned reserves.
// Import-Restbestand zu einem beliebigen Zeitpunkt (Kosinus-Zerfall über 365 Tage)
const calcImportRemainingAt = (origAmount, importDate, spentFromImport, ts) => {
  if (!origAmount || !importDate) return 0;
  const t = (ts - new Date(importDate).getTime()) / 86400000;
  if (t < 0) return Math.max(0, origAmount - (spentFromImport || 0));
  if (t >= 365) return 0;
  const remainingBeforeDecay = Math.max(0, origAmount - (spentFromImport || 0));
  const decayFactor = 0.5 * (1 + Math.cos(Math.PI * t / 365));
  return Math.max(0, Math.round(remainingBeforeDecay * decayFactor));
};
const calcImportRemaining = (origAmount, importDate, spentFromImport) =>
  calcImportRemainingAt(origAmount, importDate, spentFromImport, Date.now());

// --- VARIANTE B: dynamisches Expiry-Window ---
// Effektives Window = max(originalWindow, windowDaysFromCurrentStreak)
// null (ewig) wird wie unendlich behandelt.
// Damit verlängert ein hoher aktueller Streak auch alte Batches, und ein Streak-Bruch
// entwertet keine bereits verdienten Batches (Schutz nach unten).
const getExpiryWindowDaysForStreak = (currentStreak) => {
  if (currentStreak < 60) return null;   // no expiry
  if (currentStreak < 120) return 30;
  if (currentStreak < 184) return 90;
  if (currentStreak < 365) return 180;
  return 274;
};

const effectiveWindowDays = (batch, currentStreak) => {
  const original = (batch.windowDays === undefined) ? null : batch.windowDays;
  const fromCurrent = getExpiryWindowDaysForStreak(currentStreak);
  // null = ewig = "unendlich". Max mit unendlich = unendlich.
  if (original === null || fromCurrent === null) return null;
  return Math.max(original, fromCurrent);
};

const isBatchActive = (batch, nowMs = Date.now(), currentStreak = 0) => {
  if (!batch || batch.amount <= 0) return false;
  const win = effectiveWindowDays(batch, currentStreak);
  if (win === null) return true; // ewig
  const age = (nowMs - new Date(batch.earnedDate).getTime()) / 86400000;
  return age < win;
};

const calcEarnedActive = (batches, nowMs = Date.now(), currentStreak = 0) =>
  (batches || []).reduce((sum, b) => isBatchActive(b, nowMs, currentStreak) ? sum + b.amount : sum, 0);

const calcTotalJokers = (batches, origImport, importDate, spentImport, currentStreak = 0) =>
  calcEarnedActive(batches, Date.now(), currentStreak) + calcImportRemaining(origImport, importDate, spentImport);

// Pure deduction: returns new state, does NOT mutate. Oldest active batch first, then import pool.
// Pure deduction: returns new state, does NOT mutate.
// REIHENFOLGE: zuerst den zerfallenden IMPORT-Pool ausgeben (use-it-or-lose-it),
// danach den ältesten aktiven verdienten Batch. Sonst würden verdiente Joker
// sofort wieder verbraucht und könnten sich nie ansammeln.
const deductOneJokerPure = (batches, importSpent, currentStreak = 0, importOrig = 0, importDate = null) => {
  const nowMs = Date.now();
  // 1) Import-Pool zuerst (nur wenn nach Zerfall real noch etwas übrig ist)
  const importRemaining = calcImportRemaining(importOrig, importDate, importSpent);
  if (importRemaining > 0) {
    return { batches, importSpent: (importSpent || 0) + 1, from: 'import' };
  }
  // 2) Import leer → ältesten aktiven verdienten Batch belasten
  const activeSorted = (batches || [])
    .filter(b => isBatchActive(b, nowMs, currentStreak))
    .sort((a, b) => new Date(a.earnedDate).getTime() - new Date(b.earnedDate).getTime());
  if (activeSorted.length > 0) {
    const targetId = activeSorted[0].id;
    const newBatches = batches
      .map(b => b.id === targetId ? { ...b, amount: b.amount - 1 } : b)
      .filter(b => b.amount > 0);
    return { batches: newBatches, importSpent, from: 'earned' };
  }
  // 3) Nichts vorhanden → unverändert
  return { batches, importSpent, from: 'none' };
};

// Pure expiry: drops expired batches (uses dynamic effective window)
const expireBatchesPure = (batches, currentStreak = 0) => {
  const nowMs = Date.now();
  return (batches || []).filter(b => isBatchActive(b, nowMs, currentStreak));
};

// Robust day-difference using calendar dates (DST-safe)
const daysBetween = (dateA, dateB) => {
  const a = new Date(dateA); const b = new Date(dateB);
  const ua = Date.UTC(a.getFullYear(), a.getMonth(), a.getDate());
  const ub = Date.UTC(b.getFullYear(), b.getMonth(), b.getDate());
  return Math.round((ua - ub) / 86400000);
};

// Stable id generator (avoids Date.now() collisions in the same ms)
let __idCounter = 0;
const nextId = () => `${Date.now().toString(36)}-${(__idCounter++).toString(36)}`;

// --- HELPER FUNKTIONEN ---
const getLocalYYYYMMDD = (date) => {
  const d = new Date(date.getTime() - date.getTimezoneOffset() * 60000);
  return d.toISOString().split('T')[0];
};

const getTodayString = () => getLocalYYYYMMDD(new Date());

const performVacationSync = (p) => {
  if (!p.vacationMode || !p.vacationStartDate) return p;

  const vStart = new Date(p.vacationStartDate);
  vStart.setHours(0,0,0,0);
  const vEnd = p.vacationEndDate ? new Date(p.vacationEndDate) : new Date(2099,0,1);
  vEnd.setHours(23,59,59,999);

  const today = new Date();
  today.setHours(0,0,0,0);

  let lsd = p.lastSuccessDate ? new Date(p.lastSuccessDate) : null;
  if (!lsd) return p;
  lsd.setHours(0,0,0,0);

  let syncTarget = new Date(Math.min(today.getTime(), vEnd.getTime()));
  syncTarget.setHours(0,0,0,0);

  let cursor = new Date(lsd);
  cursor.setDate(cursor.getDate() + 1);

  // Lücke vor dem Urlaub? Wir syncen nur ab Urlaubsbeginn
  if (cursor < vStart) cursor = new Date(vStart);

  let syncedAny = false;
  let currentStreak = p.streak || 0;
  let currentLSD = p.lastSuccessDate;
  let newHistory = p.history || [];

  while (cursor <= syncTarget) {
    const cursorStr = getLocalYYYYMMDD(cursor);
    // Prüfen ob Tag schon erfolgreich ist
    const alreadyHas = newHistory.some(e => getLocalYYYYMMDD(new Date(e.end)) === cursorStr && (e.type === 'vacation' || e.targetReached || e.type === 'joker'));

    if (!alreadyHas) {
      const ts = new Date(cursor);
      ts.setHours(12, 0, 0, 0); // Mittagszeit für den Log
      const tsISO = ts.toISOString();
      newHistory.unshift({
        id: `vac-${cursorStr}-${Date.now().toString(36)}`,
        start: tsISO,
        end: tsISO,
        duration: 0,
        targetReached: true,
        type: 'vacation'
      });
      currentStreak++;
      syncedAny = true;
    }
    currentLSD = cursorStr;
    cursor.setDate(cursor.getDate() + 1);
  }

  if (syncedAny) {
    newHistory.sort((a, b) => new Date(b.end).getTime() - new Date(a.end).getTime());
    p.history = newHistory;
    p.streak = currentStreak;
    p.lastSuccessDate = currentLSD;
    if (currentStreak > (p.longestStreak || 0)) p.longestStreak = currentStreak;
  }
  return p;
};

// Verhindert, dass der Splash-Screen verschwindet, bevor wir bereit sind
SplashScreen.preventAutoHideAsync().catch(() => {});

// Prüft, ob seit dem zuletzt vergebenen Jahrestag ein App-Jahrestag überschritten wurde
// (deckt auch ab: App war über den Jahrestag geschlossen ODER Jahrestag fiel auf Urlaubstag).
// Gibt das Jahr zurück, für das ein +10-Bonus fällig ist, sonst null.
const checkMissedAnniversary = (history, lastAnniversaryYear) => {
  const fasts = (history || []).filter(e => e.type === 'fast');
  if (fasts.length === 0) return null;
  const first = new Date([...fasts].sort((a, b) => new Date(a.start) - new Date(b.start))[0].start);
  const now = new Date();
  const isLeapYear = (y) => (y % 4 === 0 && y % 100 !== 0) || y % 400 === 0;
  const isLeapDayOrigin = first.getMonth() === 1 && first.getDate() === 29;

  // Jahrestag dieses Jahres bestimmen
  let annivMonth = first.getMonth();
  let annivDay = first.getDate();
  if (isLeapDayOrigin && !isLeapYear(now.getFullYear())) { annivMonth = 2; annivDay = 1; }
  const anniversaryThisYear = new Date(now.getFullYear(), annivMonth, annivDay);

  // Fällig, wenn: Jahrestag dieses Jahres erreicht/überschritten, Jahr > Erststart-Jahr,
  // und noch nicht für dieses Jahr vergeben.
  if (now >= anniversaryThisYear &&
      now.getFullYear() > first.getFullYear() &&
      lastAnniversaryYear !== now.getFullYear()) {
    return now.getFullYear();
  }
  return null;
};

export default function App() {
  const insets = useSafeAreaInsets();
  const navigation = useNavigation();

  // --- STATE ---
  const [isLoaded, setIsLoaded] = useState(false);
  const [isFasting, setIsFasting] = useState(false);
  const [startTime, setStartTime] = useState(null);
  const [elapsed, setElapsed] = useState(0);
  const [fastingHistory, setFastingHistory] = useState([]);
  const [view, setView] = useState('timer');
  const [reportWeekOffset, setReportWeekOffset] = useState(1); // 0 = laufende Woche, 1 = letzte abgeschlossene Woche

  // Eating timer
  const [isEating, setIsEating] = useState(false);
  const [eatingStartTime, setEatingStartTime] = useState(null);
  const [eatingElapsed, setEatingElapsed] = useState(0);

  // Settings
  const [targetHours, setTargetHours] = useState(16);
  const [windowStart, setWindowStart] = useState(new Date().setHours(20, 0, 0, 0));
  const [windowEnd, setWindowEnd] = useState(new Date().setHours(12, 0, 0, 0));
  const [useFixedWindow, setUseFixedWindow] = useState(true);
  const [notifyPre60, setNotifyPre60] = useState(true);
  const [notifyPre30, setNotifyPre30] = useState(true);
  const [notifyExact, setNotifyExact] = useState(true);
  const [migrationDone, setMigrationDone] = useState(false);
  const [fastingOriginDate, setFastingOriginDate] = useState(null); // Beginn des Intervallfastens (YYYY-MM-DD), Basis für Streak-Korrektur
  const [hcSyncEnabled, setHcSyncEnabled] = useState(false); // Fastenbeginn als letzte Mahlzeit nach Health Connect schreiben

  // Gamification
  const [streak, setStreak] = useState(0);
  const [longestStreak, setLongestStreak] = useState(0);
  const [longestFastMs, setLongestFastMs] = useState(0);
  const [pendingComeback, setPendingComeback] = useState(false);
  const [jokers, setJokers] = useState(0);
  const [lastSuccessDate, setLastSuccessDate] = useState(null);
  const [weeksClean, setWeeksClean] = useState(0);
  const [lastGraceDate, setLastGraceDate] = useState(null);
  const [pendingJokerDate, setPendingJokerDate] = useState(null);
  const [cleanRunMarker, setCleanRunMarker] = useState(undefined); // Letzter Tag, an dem ein 7-Tage-Lauf belohnt wurde ('' = noch keiner, undefined = nicht initialisiert)
  const [lastBonusWeek, setLastBonusWeek] = useState(null); // Marker für zuletzt bewertete Kalenderwoche (Wochen-Boni)
  const [lastAnniversaryYear, setLastAnniversaryYear] = useState(null); // Jahr des zuletzt vergebenen Jahrestags-Bonus
  const [jokerLog, setJokerLog] = useState([]); // Ereignis-Protokoll: {id, date, delta, reason}
  const [showBonusModal, setShowBonusModal] = useState(false);
  const [selectedJokerBar, setSelectedJokerBar] = useState(null); // Index des per Long-Press gewählten Balkens
  // Joker batch system
  const [jokerBatches, setJokerBatches] = useState([]); // [{id, amount, earnedDate, windowDays}]
  const [importedJokers, setImportedJokers] = useState(0);       // original import N
  const [importedJokersDate, setImportedJokersDate] = useState(null); // ISO date of import
  const [importedJokersSpent, setImportedJokersSpent] = useState(0); // spent from import pool

  // Collapsible sections state (persisted)
  const [collapsed, setCollapsed] = useState({
    stats: false,
    statsAdvanced: true,
    fastenstatistik: false,
    weekProgress: false,
    jokerLog: true,
    history: false,
  });

  // Vacation
  const [vacationMode, setVacationMode] = useState(false);
  const [vacationStartDate, setVacationStartDate] = useState(null);
  const [vacationEndDate, setVacationEndDate] = useState(null);
  const [vacationsUsedThisYear, setVacationsUsedThisYear] = useState([]);

  // UI
  const [isEditingStart, setIsEditingStart] = useState(false);
  const [tempStartTime, setTempStartTime] = useState(new Date());
  const lastBackPress = useRef(0);
  // Lock gegen doppeltes Einlösen eines pending Jokers innerhalb derselben Session
  // (Race zwischen loadData und Resume-Handler nach Cold-Start)
  const jokerRedeemLock = useRef(null);
  const anniversaryLock = useRef(null); // Sofort-Lock gegen Doppelvergabe innerhalb einer Session
  const jokerChartScrolled = useRef(false); // Chart nur einmal initial auf "heute" scrollen

  // Modals
  const [showModal, setShowModal] = useState(false);
  const [showVacationModal, setShowVacationModal] = useState(false);
  const [showMigrationModal, setShowMigrationModal] = useState(false);
  const [showOnboardingModal, setShowOnboardingModal] = useState(false);
  const [showBackupModal, setShowBackupModal] = useState(false);
  const [showJokerInfoModal, setShowJokerInfoModal] = useState(false);
  const [showSerieInfoModal, setShowSerieInfoModal] = useState(false);
  const [showStreakCorrectionModal, setShowStreakCorrectionModal] = useState(false);
  const [streakCorrectionValue, setStreakCorrectionValue] = useState('');
  const [chartPeriod, setChartPeriod] = useState('week'); // 'week' | 'month' | 'year' | 'all'

  // Backup-Erinnerung (früher Auto-CSV-Export)
  const [autoExportEnabled, setAutoExportEnabled] = useState(false);
  const [autoExportDay, setAutoExportDay] = useState(0); // 0=So, 1=Mo … 6=Sa
  const [autoExportHour, setAutoExportHour] = useState(19);
  const [autoExportMinute, setAutoExportMinute] = useState(0);
  const [showSettingsTimePicker, setShowSettingsTimePicker] = useState(false);
  const [settingsTimeTarget, setSettingsTimeTarget] = useState(null);
  const [tempSettingsTime, setTempSettingsTime] = useState(new Date());
  const [modalMode, setModalMode] = useState('add');
  const [editingId, setEditingId] = useState(null);
  const [manualStart, setManualStart] = useState(new Date());
  const [manualEnd, setManualEnd] = useState(new Date());
  const [tempVacationStart, setTempVacationStart] = useState(new Date());
  const [tempVacationEnd, setTempVacationEnd] = useState(new Date());

  // --- INIT ---
  useEffect(() => {
    navigation.setOptions({ tabBarStyle: { display: 'none' }, headerShown: false });
    loadData();
    registerForPushNotificationsAsync();
  }, []);

  // --- VACATION AUTO-END ---
  useEffect(() => {
    if (isLoaded && vacationMode && vacationEndDate) {
      if (new Date() > new Date(vacationEndDate)) {
        setVacationMode(false);
        Alert.alert(t("alertVacationEndedTitle"), t("alertVacationEndedMsg"));
      }
    }
  }, [vacationMode, vacationEndDate, isLoaded]);

  // --- EATING TIMER: notify when eating window is over, no autostart ---
  useEffect(() => {
    if (isEating && eatingStartTime) {
      const eatingTargetMs = (24 - targetHours) * 3600000;
      const elapsed = new Date() - new Date(eatingStartTime);
      if (elapsed >= eatingTargetMs) {
        setIsEating(false);
        Alert.alert(t("alertEatingOverTitle"), t("alertEatingOverMsg"));
      }
    }
  }, [isEating, eatingStartTime, eatingElapsed]);

  // --- SPLASH SCREEN AUSBLENDEN ---
  useEffect(() => {
    if (isLoaded) {
      // Wenn alles geladen ist, blenden wir den Splash-Screen sanft aus
      SplashScreen.hideAsync().catch(() => {});
    }
  }, [isLoaded]);

  // --- NOTIFICATIONS SETUP ---
  async function registerForPushNotificationsAsync() {
    try {
      if (Platform.OS === 'android') {
        await Notifications.setNotificationChannelAsync(ANDROID_CHANNEL_ID, {
          name: t("notifChannelName"),
          importance: Notifications.AndroidImportance.HIGH,
          vibrationPattern: [0, 500, 200, 500],
          lightColor: '#FF6D00',
          sound: true,
          lockscreenVisibility: Notifications.AndroidNotificationVisibility.PUBLIC,
        });
      }
      const { status } = await Notifications.getPermissionsAsync();
      if (status !== 'granted') await Notifications.requestPermissionsAsync();
    } catch (e) {}
  }

  const makeNotifContent = (title, body) => ({
    title,
    body,
    sound: true,
    channelId: Platform.OS === 'android' ? ANDROID_CHANNEL_ID : undefined,
    ...(Platform.OS === 'android' && { largeIcon: 'ic_launcher' }),
  });

  const sendTestNotification = async () => {
    try {
      await Notifications.scheduleNotificationAsync({
        content: makeNotifContent(t("notifTestTitle"), t("notifTestBody")),
        trigger: null,
      });
      Alert.alert(t("alertSentTitle"), t("alertSentMsg"));
    } catch (e) { Alert.alert(t("alertErrorTitle"), e.message); }
  };

  // --- NOTIFICATIONS ---
  useEffect(() => {
    if (isLoaded && !(isExpoGo && Platform.OS === 'android')) updateNotifications();
  }, [notifyPre60, notifyPre30, notifyExact, useFixedWindow, windowStart, windowEnd, isFasting, startTime, targetHours, isEating, eatingStartTime, vacationMode, vacationStartDate, vacationEndDate, isLoaded]);

  const updateNotifications = async () => {
    try {
      const scheduled = await Notifications.getAllScheduledNotificationsAsync();
      for (const n of scheduled) {
        if (n.content.data?.type !== 'auto_csv_export') {
          await Notifications.cancelScheduledNotificationAsync(n.identifier);
        }
      }
    } catch (e) { return; }

    // Wochenbericht: montags 10:00 für die nächsten 4 Wochen (wird bei jedem App-Start/Änderung neu geplant).
    // Übersprungen, wenn die gesamte berichtete Vorwoche im Urlaub lag.
    try {
      const now = new Date();
      let monday = getStartOfWeek(now); monday.setHours(10, 0, 0, 0);
      if (monday <= now) monday.setDate(monday.getDate() + 7);
      for (let i = 0; i < 4; i++) {
        const trigger = new Date(monday); trigger.setDate(monday.getDate() + i * 7);
        const reportedStart = new Date(trigger); reportedStart.setDate(trigger.getDate() - 7); reportedStart.setHours(12, 0, 0, 0);
        let allVacation = true;
        for (let d = 0; d < 7; d++) {
          const day = new Date(reportedStart); day.setDate(reportedStart.getDate() + d);
          if (!isInVacationWindow(day)) { allVacation = false; break; }
        }
        if (allVacation) continue;
        const secondsUntil = Math.floor((trigger.getTime() - Date.now()) / 1000);
        if (secondsUntil <= 0) continue;
        await Notifications.scheduleNotificationAsync({
          content: {
            ...makeNotifContent(t("reportNotifTitle"), t("reportNotifBody", { week: getIsoWeek(reportedStart) })),
            data: { type: 'weekly_report' },
          },
          trigger: { type: Notifications.SchedulableTriggerInputTypes.TIME_INTERVAL, seconds: secondsUntil, repeats: false },
        });
      }
    } catch (e) { console.log('Weekly report notification error:', e.message); }

    const scheduleOneOff = async (triggerDate, title, body) => {
      const secondsUntil = Math.floor((triggerDate.getTime() - Date.now()) / 1000);
      if (secondsUntil <= 0) return;
      if (isInVacationWindow(triggerDate)) return; // im Urlaub keine Fasten-Erinnerungen
      try {
        await Notifications.scheduleNotificationAsync({
          content: makeNotifContent(title, body),
          trigger: { type: Notifications.SchedulableTriggerInputTypes.TIME_INTERVAL, seconds: secondsUntil, repeats: false },
        });
      } catch (e) { console.log('Notification error:', e.message); }
    };

    // Fixed window notifications
    if (useFixedWindow) {
      const scheduleBatch = async (timeVal, offsetMinutes, title, body) => {
        if (!timeVal) return;
        const ref = new Date(timeVal);
        const now = new Date();
        for (let i = 0; i < 14; i++) {
          const t = new Date(now);
          t.setDate(now.getDate() + i);
          t.setHours(ref.getHours(), ref.getMinutes(), 0, 0);
          t.setTime(t.getTime() - offsetMinutes * 60000);
          await scheduleOneOff(t, title, body);
        }
      };
      if (notifyPre60) {
        await scheduleBatch(windowStart, 60, t("notifEatEndSoonTitle"), t("notifEatEnd60"));
        await scheduleBatch(windowEnd, 60, t("notifFastEndSoonTitle"), t("notifFastEnd60"));
      }
      if (notifyPre30) {
        await scheduleBatch(windowStart, 30, t("notifEatEndSoonTitle"), t("notifEatEnd30"));
        await scheduleBatch(windowEnd, 30, t("notifFastEndSoonTitle"), t("notifFastEnd30"));
      }
      if (notifyExact) {
        await scheduleBatch(windowStart, 0, t("notifFastStartTitle"), t("notifFastStartBody"));
        await scheduleBatch(windowEnd, 0, t("notifEatStartTitle"), t("notifEatStartBody"));
      }
    }

    // Active fasting timer notifications
    if (isFasting && startTime) {
      const endDate = new Date(new Date(startTime).getTime() + targetHours * 3600000);
      if (notifyPre60) await scheduleOneOff(new Date(endDate.getTime() - 60 * 60000), t("notifSprintTitle"), t("notifSprint60", { hours: targetHours }));
      if (notifyPre30) await scheduleOneOff(new Date(endDate.getTime() - 30 * 60000), t("notifSprintTitle"), t("notifSprint30", { hours: targetHours }));
      if (notifyExact) await scheduleOneOff(endDate, t("notifGoalTitle"), t("notifGoalBody", { hours: targetHours }));
    }

    // Active eating timer notifications
    if (isEating && eatingStartTime) {
      const eatingTargetMs = (24 - targetHours) * 3600000;
      const eatingEndDate = new Date(new Date(eatingStartTime).getTime() + eatingTargetMs);
      if (notifyPre60) await scheduleOneOff(new Date(eatingEndDate.getTime() - 60 * 60000), t("notifEatEndSoonTitle"), t("notifEatEnd60"));
      if (notifyPre30) await scheduleOneOff(new Date(eatingEndDate.getTime() - 30 * 60000), t("notifEatEndSoonTitle"), t("notifEatEnd30"));
      if (notifyExact) await scheduleOneOff(eatingEndDate, t("notifFastTimeTitle"), t("notifFastTimeBody", { hours: 24 - targetHours }));
    }
  };

  // --- BACKUP / RESTORE ---
  const handleExportData = async () => {
    try {
      const keys = await AsyncStorage.getAllKeys();
      const result = await AsyncStorage.multiGet(keys);
      const backupObj = {};
      result.forEach(([key, value]) => { backupObj[key] = value; });
      const json = JSON.stringify(backupObj, null, 2);
      const date = new Date().toISOString().slice(0, 10);
      const filename = `fastentracker_backup_${date}.json`;
      const path = `${FileSystem.cacheDirectory}${filename}`;
      await FileSystem.writeAsStringAsync(path, json, { encoding: 'utf8' });
      await Sharing.shareAsync(path, { mimeType: 'application/json', dialogTitle: t("backupDialogTitle") });
    } catch (e) {
      Alert.alert(t("alertErrorTitle"), t("backupExportFailed", { msg: e.message }));
    }
  };


  // Schedule weekly auto-export notification
  // Strategie: Primär WEEKLY-Trigger (robuster auf Android 12+, kein exakter Alarm nötig).
  // Falls WEEKLY auf der Plattform nicht unterstützt wird, Fallback auf TIME_INTERVAL
  // mit nur den nächsten 2 Wochen (kürzer = zuverlässiger unter Doze/Alarm-Drosselung).
  const scheduleAutoExport = async (enabled, day, hour, minute) => {
    // Alle bestehenden Auto-Export-Notifications löschen
    try {
      const scheduled = await Notifications.getAllScheduledNotificationsAsync();
      for (const n of scheduled) {
        if (n.content.data?.type === 'auto_csv_export') {
          await Notifications.cancelScheduledNotificationAsync(n.identifier);
        }
      }
    } catch (e) { console.log('Cancel auto-export error:', e.message); }
    if (!enabled) return;

    const exportContent = {
      ...makeNotifContent(t("backupNotifTitle"), t("backupNotifBody")),
      data: { type: 'auto_csv_export' },
    };

    // Expo weekday: 1=Sonntag, 2=Montag, ..., 7=Samstag
    // JS Date.getDay(): 0=Sonntag, 1=Montag, ..., 6=Samstag
    // → Expo weekday = JS day + 1
    const expoWeekday = day + 1;

    // Versuch 1: WEEKLY-Trigger (wiederholt sich automatisch, robust gegen Doze)
    try {
      await Notifications.scheduleNotificationAsync({
        content: exportContent,
        trigger: {
          type: Notifications.SchedulableTriggerInputTypes.WEEKLY,
          weekday: expoWeekday,
          hour,
          minute,
        },
      });
      return; // Erfolg → fertig
    } catch (e) {
      console.log('WEEKLY trigger not supported, falling back to TIME_INTERVAL:', e.message);
    }

    // Fallback: TIME_INTERVAL für die nächsten 2 Wochen (kürzere Intervalle = robuster)
    const now = new Date();
    for (let i = 0; i < 2; i++) {
      const targetDate = new Date(now);
      targetDate.setHours(hour, minute, 0, 0);
      let diff = day - targetDate.getDay();
      if (diff < 0 || (diff === 0 && targetDate.getTime() <= now.getTime())) diff += 7;
      targetDate.setDate(targetDate.getDate() + diff + (i * 7));

      const secondsUntil = Math.floor((targetDate.getTime() - Date.now()) / 1000);
      if (secondsUntil > 0) {
        try {
          await Notifications.scheduleNotificationAsync({
            content: exportContent,
            trigger: {
              type: Notifications.SchedulableTriggerInputTypes.TIME_INTERVAL,
              seconds: secondsUntil,
              repeats: false,
            },
          });
        } catch (e) { console.log('Auto-export TIME_INTERVAL fallback error:', e.message); }
      }
    }
  };

  const handleImportData = async () => {
    try {
      const result = await DocumentPicker.getDocumentAsync({ type: 'application/json', copyToCacheDirectory: true });
      if (result.canceled || !result.assets?.[0]) return;
      const content = await FileSystem.readAsStringAsync(result.assets[0].uri, { encoding: 'utf8' });
      const parsed = JSON.parse(content);
      // Nur echte FastenTracker-Backups zulassen – sonst würde AsyncStorage.clear() alles löschen und Unsinn einspielen
      if (!parsed || typeof parsed !== 'object' || typeof parsed['fastingState_apk_v1'] !== 'string') {
        Alert.alert(t("alertErrorTitle"), t("restoreInvalidFile"));
        return;
      }
      Alert.alert(
        t("restoreConfirmTitle"),
        t("restoreConfirmMsg"),
        [
          { text: t("btnCancel"), style: 'cancel' },
          { text: t("restoreBtn"), style: 'destructive', onPress: async () => {
            try {
              await AsyncStorage.clear();
              const pairs = Object.entries(parsed).filter(([, v]) => v !== null && v !== undefined).map(([k, v]) => [k, String(v)]);
              await AsyncStorage.multiSet(pairs);
              setShowBackupModal(false);
              await loadData();
              Alert.alert(t("restoreSuccessTitle"), t("restoreSuccessMsg"));
            } catch (e) {
              Alert.alert(t("alertErrorTitle"), t("restoreFailed", { msg: e.message }));
            }
          }},
        ]
      );
    } catch (e) {
      Alert.alert(t("alertErrorTitle"), t("restoreFailed", { msg: e.message }));
    }
  };

  const checkNotificationStatus = async () => {
    await updateNotifications();
    const settings = await Notifications.getPermissionsAsync();
    const scheduled = await Notifications.getAllScheduledNotificationsAsync();
    const exportNotifs = scheduled.filter(n => n.content.data?.type === 'auto_csv_export');
    const otherNotifs = scheduled.filter(n => n.content.data?.type !== 'auto_csv_export');
    const yn = (v) => v ? t("diagYes") : t("diagNo");
    let msg = t("diagHeader", {
      perm: settings.status, channel: ANDROID_CHANNEL_ID, fixed: yn(useFixedWindow),
      fasting: yn(isFasting), eating: yn(isEating),
      total: scheduled.length, exp: exportNotifs.length, other: otherNotifs.length,
    }) + '\n\n';

    const formatTrigger = (n) => {
      const tr = n.trigger;
      if (!tr) return t("diagImmediate");
      if (tr.type === 'weekly') {
        const days = t("weekdaysShort").split(',');
        return t("diagWeekly", { day: days[(tr.weekday || 1) - 1] || '?', time: `${String(tr.hour).padStart(2,'0')}:${String(tr.minute).padStart(2,'0')}` });
      }
      if (tr.seconds) return new Date(Date.now() + tr.seconds * 1000).toLocaleString(LOCALE, { weekday: 'short', hour: '2-digit', minute: '2-digit' });
      return t("diagUnknown");
    };

    if (exportNotifs.length > 0) {
      msg += t("diagAutoExport") + '\n';
      exportNotifs.forEach((n, i) => { msg += `  ${i+1}. ${formatTrigger(n)}\n`; });
      msg += '\n';
    }

    if (otherNotifs.length > 0) {
      otherNotifs.sort((a, b) => (a.trigger?.seconds || 0) - (b.trigger?.seconds || 0));
      msg += t("diagNextTimers") + '\n';
      otherNotifs.slice(0, 4).forEach((n, i) => {
        msg += `  ${i+1}. ${n.content.title}\n     ➜ ${formatTrigger(n)}\n`;
      });
    }

    if (scheduled.length === 0) msg += t("diagNone");
    Alert.alert(t("alertDiagTitle"), msg);
  };

  // --- PERSISTENCE ---
  const loadData = async () => {
    try {
      // Auto-Export-Einstellungen außerhalb des Block-Scopes merken (werden unten noch gebraucht)
      let autoExportCfg = null;
      const savedState = await AsyncStorage.getItem('fastingState_apk_v1');
      if (savedState) {
        let p = JSON.parse(savedState);
        p = performVacationSync(p); // Urlaubstage live nachziehen!

        // --- SCHEMA MIGRATION ---
        // When SCHEMA_VERSION increases, add migration steps here before reading fields.
        // Example for a future v2:
        //   if (!p.schemaVersion || p.schemaVersion < 2) {
        //     p.newField = p.oldField ?? defaultValue;
        //   }
        // The migrated data is then saved back below automatically via persistState.
        const detectedVersion = p.schemaVersion || 1;
        if (detectedVersion < SCHEMA_VERSION) {
          console.log(`Migrating state from v${detectedVersion} to v${SCHEMA_VERSION}`);
          // future migration steps go here
        }
        setIsFasting(p.isFasting);
        setStartTime(p.startTime ? new Date(p.startTime) : null);
        setIsEating(p.isEating || false);
        setEatingStartTime(p.eatingStartTime ? new Date(p.eatingStartTime) : null);
        setFastingHistory((p.history || []).map(h => ({ ...h, start: new Date(h.start), end: new Date(h.end) })));
        setTargetHours(p.targetHours || 16);

        let loadedStreak = p.streak || 0;
        const loadedLastDate = p.lastSuccessDate || null;
        const pendingToday = p.pendingJokerDate === getTodayString();
        if (loadedLastDate && !pendingToday) {
          const today = getTodayString();
          if (today !== loadedLastDate) {
            const d1 = new Date(today); const d2 = new Date(loadedLastDate);
            const diffDays = Math.abs(daysBetween(d1, d2));
            const vacationActuallyActive = p.vacationMode && p.vacationStartDate &&
              (() => { const vs = new Date(p.vacationStartDate); vs.setHours(0,0,0,0); return d1 >= vs; })();
            if (diffDays > 1 && !vacationActuallyActive) {
              let isBridged = false;
              if (p.vacationEndDate) {
                const vEnd = new Date(p.vacationEndDate);
                if (d2 <= vEnd && daysBetween(d1, vEnd) <= 1) isBridged = true;
              }
              if (!isBridged) loadedStreak = 0;
            }
          }
        }

        setStreak(loadedStreak);
        setLongestStreak(p.longestStreak || loadedStreak);
        setLongestFastMs(p.longestFastMs || 0);
        setPendingComeback(p.pendingComeback || false);
        setLastSuccessDate(loadedLastDate);
        setWeeksClean(p.weeksClean || 0);
        setVacationMode(p.vacationMode || false);

        // --- JOKER BATCH SYSTEM ---
        const savedBatches = p.jokerBatches || [];
        const savedImport = p.importedJokers;
        const savedImportDate = p.importedJokersDate || null;
        const savedImportSpent = p.importedJokersSpent || 0;

        if (savedImport === undefined) {
          // First time with new system: treat current jokers as import
          const currentJokers = p.jokers || 0;
          const todayStr = new Date().toISOString();
          setImportedJokers(currentJokers);
          setImportedJokersDate(todayStr);
          setImportedJokersSpent(0);
          setJokerBatches([]);
          setJokers(currentJokers);
        } else {
          setImportedJokers(savedImport);
          setImportedJokersDate(savedImportDate);
          setImportedJokersSpent(savedImportSpent);
          setJokerBatches(savedBatches);
          // Verwende pure helper mit explizitem loadedStreak (nicht den Closure-State, der noch 0 ist)
          const total = calcTotalJokers(savedBatches, savedImport, savedImportDate, savedImportSpent, loadedStreak);
          setJokers(total);
        }
        setVacationMode(p.vacationMode || false);
        setVacationStartDate(p.vacationStartDate || null);
        setVacationEndDate(p.vacationEndDate || null);
        setVacationsUsedThisYear(p.vacationsUsedThisYear || []);
        setWindowStart(p.windowStart ? new Date(p.windowStart).getTime() : new Date().setHours(20, 0, 0, 0));
        setWindowEnd(p.windowEnd ? new Date(p.windowEnd).getTime() : new Date().setHours(12, 0, 0, 0));
        setUseFixedWindow(p.useFixedWindow !== undefined ? p.useFixedWindow : true);
        setNotifyPre60(p.notifyPre60 !== undefined ? p.notifyPre60 : (p.notifyPre !== undefined ? p.notifyPre : true));
        setNotifyPre30(p.notifyPre30 !== undefined ? p.notifyPre30 : (p.notifyPre !== undefined ? p.notifyPre : true));
        setAutoExportEnabled(p.autoExportEnabled || false);
        setAutoExportDay(p.autoExportDay !== undefined ? p.autoExportDay : 0);
        setAutoExportHour(p.autoExportHour !== undefined ? p.autoExportHour : 19);
        setAutoExportMinute(p.autoExportMinute !== undefined ? p.autoExportMinute : 0);
        if (p.autoExportEnabled) {
          autoExportCfg = {
            day: p.autoExportDay ?? 0,
            hour: p.autoExportHour ?? 19,
            minute: p.autoExportMinute ?? 0,
          };
        }
        setNotifyExact(p.notifyExact !== undefined ? p.notifyExact : true);
        setMigrationDone(p.migrationDone || false);
        // Ältere Datenstände: Fastenbeginn aus laufendem Streak ableiten (einmalig, wird dann gespeichert)
        if (p.fastingOriginDate) setFastingOriginDate(p.fastingOriginDate);
        else if ((p.streak || 0) > 0) { const o = new Date(); o.setDate(o.getDate() - p.streak); setFastingOriginDate(getLocalYYYYMMDD(o)); }
        // Bestehende Installationen behalten den Health-Connect-Abgleich, neue starten ohne
        setHcSyncEnabled(p.hcSyncEnabled ?? true);
        setLastGraceDate(p.lastGraceDate || null);
        setLastBonusWeek(p.lastBonusWeek || null);
        setCleanRunMarker(p.cleanRunMarker);
        setLastAnniversaryYear(p.lastAnniversaryYear || null);
        setJokerLog(Array.isArray(p.jokerLog) ? p.jokerLog : []);

        // --- Vorgemerkten Joker auflösen (heute / abgelaufen / behalten) ---
        const resolution = resolvePendingJoker(p);
        applyPendingJokerResolution(resolution);
        if (resolution.action === 'redeem') return;

        // --- Verpassten Jahrestags-Bonus nachtragen (App geschlossen / Urlaubstag) ---
        const missedYear = checkMissedAnniversary(p.history, p.lastAnniversaryYear || null);
        if (missedYear && anniversaryLock.current !== missedYear) {
          anniversaryLock.current = missedYear;
          const windowDays = getExpiryWindowDays(p.streak || 0);
          const annivBatch = { id: nextId(), amount: 10, earnedDate: getLocalYYYYMMDD(new Date()), windowDays, reason: 'anniversary' };
          const mergedBatches = [...(p.jokerBatches || []), annivBatch];
          setJokerBatches(mergedBatches);
          appendJokerLog({ delta: 10, reason: 'anniversary' });
          setLastAnniversaryYear(missedYear);
          setJokers(calcTotalJokers(mergedBatches, p.importedJokers || 0, p.importedJokersDate || null, p.importedJokersSpent || 0, p.streak || 0));
          const yrs = missedYear - new Date([...(p.history || [])].filter(e => e.type === 'fast').sort((a, b) => new Date(a.start) - new Date(b.start))[0].start).getFullYear();
          setTimeout(() => Alert.alert(t("annualBonusTitle"), t("annualBonusMsg", { years: yrs, yearWord: yrs > 1 ? t("yearPlural") : t("yearSingular") })), 900);
        }
      } else {
        // First launch – show onboarding, then migration
        setTimeout(() => setShowOnboardingModal(true), 800);
      }
      // Load collapsed sections separately
      const savedCollapsed = await AsyncStorage.getItem('collapsedSections');
      if (savedCollapsed) setCollapsed(JSON.parse(savedCollapsed));
      // Reschedule auto-export in case notifications were cleared (e.g. reinstall)
      if (autoExportCfg) {
        scheduleAutoExport(true, autoExportCfg.day, autoExportCfg.hour, autoExportCfg.minute);
      }
    } catch (e) { console.error(e); }
    finally { setIsLoaded(true); }
  };

  const persistState = async (overrides = {}) => {
    if (!isLoaded) return;
    try {
      await AsyncStorage.setItem('fastingState_apk_v1', JSON.stringify({
        schemaVersion: SCHEMA_VERSION,
        isFasting, startTime, isEating, eatingStartTime,
        history: fastingHistory, targetHours,
        streak, longestStreak, longestFastMs, pendingComeback,
        lastSuccessDate, weeksClean,
        jokerBatches, importedJokers, importedJokersDate, importedJokersSpent,
        vacationMode, vacationStartDate, vacationEndDate, vacationsUsedThisYear,
        windowStart, windowEnd, useFixedWindow, notifyPre60, notifyPre30, notifyExact,
        autoExportEnabled, autoExportDay, autoExportHour, autoExportMinute,
        migrationDone, lastGraceDate, pendingJokerDate, lastBonusWeek, cleanRunMarker, lastAnniversaryYear, jokerLog, fastingOriginDate, hcSyncEnabled, ...overrides
      }));
    } catch (e) {}
  };

  useEffect(() => {
    persistState();
  }, [isFasting, startTime, isEating, eatingStartTime, targetHours,
    streak, longestStreak, longestFastMs, pendingComeback,
    lastSuccessDate, weeksClean, jokerBatches, importedJokers, importedJokersDate, importedJokersSpent,
    vacationMode, vacationStartDate, vacationEndDate, vacationsUsedThisYear,
    windowStart, windowEnd, useFixedWindow, notifyPre60, notifyPre30, notifyExact,
    autoExportEnabled, autoExportDay, autoExportHour, autoExportMinute,
    migrationDone, lastGraceDate, fastingHistory, pendingJokerDate, lastBonusWeek, cleanRunMarker, lastAnniversaryYear, jokerLog, fastingOriginDate, hcSyncEnabled, isLoaded]);

  // Fastenbeginn als "letzte Mahlzeit" nach Health Connect (für OmniHealth).
  // 5 s entprellt, damit Bearbeitungen in mehreren Schritten nur einen Abgleich auslösen.
  useEffect(() => {
    if (!isLoaded || !hcSyncEnabled) return;
    const timer = setTimeout(() => { syncLastMeals(fastingHistory, isFasting, startTime); }, 5000);
    return () => clearTimeout(timer);
  }, [fastingHistory, isFasting, startTime, isLoaded, hcSyncEnabled]);

  // Fasting timer tick
  useEffect(() => {
    let interval;
    if (isFasting && startTime) interval = setInterval(() => setElapsed(new Date() - new Date(startTime)), 1000);
    else setElapsed(0);
    return () => clearInterval(interval);
  }, [isFasting, startTime]);

  // Eating timer tick
  useEffect(() => {
    let interval;
    if (isEating && eatingStartTime) interval = setInterval(() => setEatingElapsed(new Date() - new Date(eatingStartTime)), 1000);
    else setEatingElapsed(0);
    return () => clearInterval(interval);
  }, [isEating, eatingStartTime]);

  // --- APPSTATE: Streak-Prüfung beim Zurückkehren aus dem Hintergrund ---
  useEffect(() => {
    if (!isLoaded) return;

    const checkStreakOnResume = async () => {
      try {
        const raw = await AsyncStorage.getItem('fastingState_apk_v1');
        if (!raw) return;
        let p = JSON.parse(raw);

        // Zuerst Urlaub syncen, bevor wir nach Lücken suchen!
        const pSynced = performVacationSync(JSON.parse(JSON.stringify(p))); 
        if (pSynced.streak !== p.streak || pSynced.history?.length !== p.history?.length) {
           await AsyncStorage.setItem('fastingState_apk_v1', JSON.stringify(pSynced));
           setStreak(pSynced.streak);
           setLastSuccessDate(pSynced.lastSuccessDate);
           setLongestStreak(pSynced.longestStreak);
           setFastingHistory((pSynced.history || []).map(h => ({ ...h, start: new Date(h.start), end: new Date(h.end) })));
           p = pSynced;
        }

        // --- Pending Joker: auch im Resume-Pfad auflösen (Cold-Start ist nicht garantiert) ---
        const resolution = resolvePendingJoker(p);
        const redeemed = applyPendingJokerResolution(resolution);
        if (redeemed) return; // Joker hat heute den Streak gerettet, keine Reset-Prüfung nötig

        // Wenn der Lock für heute gesetzt ist, hat loadData (oder ein vorheriger Resume) heute
        // bereits einen Joker eingelöst. Der Storage kann zu diesem Zeitpunkt aber noch alte Werte
        // enthalten (persistState ist async). Wir dürfen dann KEINEN Streak-Reset auf Basis der
        // alten lastSuccessDate machen.
        const todayStr = new Date().toLocaleDateString('sv-SE');
        if (jokerRedeemLock.current === todayStr) return;

        const lsd = p.lastSuccessDate;
        if (!lsd) return;

        // Wenn ein pendingJoker für heute existiert, darf kein Reset passieren
        if (p.pendingJokerDate === todayStr) return;

        // Urlaub aktiv oder noch innerhalb der Brückenperiode → kein Reset
        if (p.vacationMode && p.vacationStartDate) {
          const vStart = new Date(p.vacationStartDate); vStart.setHours(0,0,0,0);
          const todayD = new Date(); todayD.setHours(0,0,0,0);
          if (todayD >= vStart) return; // Urlaub ist aktiv
        }
        if (p.vacationEndDate) {
          const vEnd = new Date(p.vacationEndDate);
          if (daysBetween(new Date(), vEnd) <= 1) return;
        }

        // DST-safer day diff über Kalenderdaten
        const diffDays = daysBetween(new Date(), new Date(lsd));

        if (diffDays > 1 && (p.streak || 0) > 0) {
          setStreak(0);
          setLastSuccessDate(lsd); // behalten damit Comeback-Badge später funktioniert
          setPendingComeback(true);
        }
      } catch (e) { /* silent */ }
    };

    const subscription = AppState.addEventListener('change', (nextState) => {
      if (nextState === 'active') {
        checkStreakOnResume();
        // Recompute jokers (expiry + import decay) — über Ref, damit stets aktuelle Batches genutzt werden
        applyJokerExpiryRef.current?.();
      }
    });

    // KEIN checkStreakOnResume() beim Cold-Start — loadData() erledigt das bereits.

    return () => subscription.remove();
  }, [isLoaded]);

  // --- JOKER EXPIRY: recompute on load and daily ---
  // Ref hält stets die aktuellste Version (verhindert veraltete Closures im AppState-Listener)
  const applyJokerExpiryRef = useRef(null);
  useEffect(() => {
    applyJokerExpiryRef.current = () =>
      applyJokerExpiry(jokerBatches, importedJokers, importedJokersDate, importedJokersSpent);
  });

  useEffect(() => {
    if (!isLoaded) return;
    applyJokerExpiry(jokerBatches, importedJokers, importedJokersDate, importedJokersSpent);
  }, [isLoaded]);

  // --- FIX: Kugelsicherer Listener ohne Dependencies ---
  // Ref-basierter Listener: hält immer die aktuelle Version von handleExportData
  // (Typ 'auto_csv_export' bleibt als interner Bezeichner, damit bereits geplante Erinnerungen weiter funktionieren)
  const handleExportDataRef = useRef(handleExportData);
  useEffect(() => {
    handleExportDataRef.current = handleExportData;
  });

  useEffect(() => {
    // Jede Antwort nur einmal verarbeiten: getLastNotificationResponseAsync liefert die letzte Antwort
    // auch bei späteren Kaltstarts erneut (sonst z. B. erneuter CSV-Export bei jedem App-Start).
    const handleResponse = async (response, delay) => {
      if (!response) return;
      const type = response.notification.request.content.data?.type;
      if (type !== 'auto_csv_export' && type !== 'weekly_report') return;
      const key = `${response.notification.request.identifier}|${response.notification.date}`;
      try {
        const last = await AsyncStorage.getItem('lastHandledNotifResponse');
        if (last === key) return;
        await AsyncStorage.setItem('lastHandledNotifResponse', key);
      } catch (e) {}
      if (type === 'auto_csv_export') {
        setTimeout(() => handleExportDataRef.current?.(), delay);
      } else {
        setReportWeekOffset(1);
        setCollapsed(prev => ({ ...prev, report: false }));
        setView('stats');
      }
    };

    // Fall 1: App war offen oder im Hintergrund → Tap auf Notification
    const sub = Notifications.addNotificationResponseReceivedListener(response => { handleResponse(response, 1000); });

    // Fall 2: App war geschlossen (Kaltstart durch Notification-Tap)
    Notifications.getLastNotificationResponseAsync().then(response => { handleResponse(response, 1500); });

    return () => sub.remove();
  }, []);
  
  // --- BACKHANDLER ---
  useFocusEffect(
    useCallback(() => {
      const onBackPress = () => {
        if (showModal) { setShowModal(false); return true; }
        if (isEditingStart) { setIsEditingStart(false); return true; }
        if (showBackupModal) { setShowBackupModal(false); return true; }
        if (showJokerInfoModal) { setShowJokerInfoModal(false); return true; }
        if (showBonusModal) { setShowBonusModal(false); return true; }
        if (showSerieInfoModal) { setShowSerieInfoModal(false); return true; }
        if (showStreakCorrectionModal) { setShowStreakCorrectionModal(false); return true; }
        if (showVacationModal) { setShowVacationModal(false); return true; }
        if (showSettingsTimePicker) { setShowSettingsTimePicker(false); return true; }
        if (showMigrationModal) return true;
        if (view !== 'timer') { setView('timer'); return true; }
        const now = Date.now();
        if (lastBackPress.current && now - lastBackPress.current < 2000) return false;
        lastBackPress.current = now;
        if (Platform.OS === 'android') ToastAndroid.show(t("toastBackAgain"), ToastAndroid.SHORT);
        return true;
      };
      const sub = BackHandler.addEventListener('hardwareBackPress', onBackPress);
      return () => sub.remove();
    }, [view, showModal, isEditingStart, showBackupModal, showMigrationModal, showVacationModal, showSettingsTimePicker, showJokerInfoModal, showSerieInfoModal, showStreakCorrectionModal, showBonusModal])
  );

  const getFastingPhase = (ms) => {
    const h = ms / 3600000;
    if (h < 4)  return t("phaseDigestion"); // 0-4h
    if (h < 10) return t("phaseBloodSugar"); // 4-10h
    if (h < 13) return t("phaseGlycogen"); // 10-13h
    if (h < 15) return t("phaseFatBurn"); // 13-15h
    if (h < 18) return t("phaseKetosis"); // 15-18h
    if (h < 24) return t("phaseDeepKetosis"); // 18-24h
    return t("phaseAutophagy"); // >24h
  };

  // Returns the correct timestamp for a joker entry:
  // If today has no successful fast yet but yesterday does NOT either (i.e. yesterday was the missed day),
  // assign the joker to yesterday so the weekday chart shows it on the right day.
  const getJokerTimestamp = () => {
    const now = new Date();
    const todayStr = getLocalYYYYMMDD(now);
    const yesterday = new Date(now); yesterday.setDate(yesterday.getDate() - 1);
    const yesterdayStr = getLocalYYYYMMDD(yesterday);
    
    // Zählt jetzt konsequent nach END-Datum
    const todayHasSuccess = fastingHistory.some(e =>
      (e.type === 'fast' || e.type === 'joker') && e.targetReached && getLocalYYYYMMDD(new Date(e.end)) === todayStr
    );
    const yesterdayHasSuccess = fastingHistory.some(e =>
      (e.type === 'fast' || e.type === 'joker') && e.targetReached && getLocalYYYYMMDD(new Date(e.end)) === yesterdayStr
    );
    
    if (!todayHasSuccess && !yesterdayHasSuccess) {
      const ts = new Date(yesterday); ts.setHours(23, 59, 0, 0); return ts;
    }
    return now;
  };

  // --- JOKER BATCH SYSTEM (wrappers around pure helpers) ---
  // Variante B: Effektives Window wird dynamisch zur Laufzeit berechnet als max von
  // ursprünglichem windowDays (eingefroren beim Verdienen) und windowDays aus aktuellem Streak.
  // → Hoher aktueller Streak verlängert auch alte Batches; Streak-Bruch entwertet nichts.
  const getExpiryWindowDays = (currentStreak) => getExpiryWindowDaysForStreak(currentStreak);

  // Thin wrappers — keep old names so call sites stay readable
  const getImportJokersRemaining = (origAmount, importDate, spentFromImport) =>
    calcImportRemaining(origAmount, importDate, spentFromImport);

  const computeTotalJokers = (batches, origImport, importDate, spentImport) =>
    calcTotalJokers(batches, origImport, importDate, spentImport, streak);

  // Deduct one joker (pure) and write the result to state. Returns the new values.
  const deductOneJokerFromBatches = (currentBatches, currentImportSpent) => {
    const result = deductOneJokerPure(currentBatches, currentImportSpent, streak, importedJokers, importedJokersDate);
    appendJokerLog({ delta: -1, reason: result.from === 'import' ? 'spentImport' : 'spent' });
    setJokerBatches(result.batches);
    if (result.importSpent !== currentImportSpent) setImportedJokersSpent(result.importSpent);
    return result;
  };

  // Apply expiry: drop expired batches and recompute total
  // Fügt Einträge ins Joker-Ereignis-Protokoll ein (neueste zuerst, max. 500 Einträge).
  // delta > 0 = verdient, delta < 0 = verbraucht/verfallen.
  const appendJokerLog = (entries) => {
    const list = Array.isArray(entries) ? entries : [entries];
    if (list.length === 0) return;
    const stamped = list.map((e, i) => ({
      id: `${Date.now().toString(36)}-${i}-${Math.random().toString(36).slice(2, 6)}`,
      date: e.date || new Date().toISOString(),
      delta: e.delta,
      reason: e.reason,
    }));
    setJokerLog(prev => [...stamped, ...(prev || [])].slice(0, 500));
  };

  const applyJokerExpiry = (batches, origImport, importDate, spentImport) => {
    const activeBatches = expireBatchesPure(batches, streak);
    const expiredCount = (batches || []).reduce((sum, b) => sum + b.amount, 0)
                       - activeBatches.reduce((sum, b) => sum + b.amount, 0);
    const newTotal = calcTotalJokers(activeBatches, origImport, importDate, spentImport, streak);
    setJokerBatches(activeBatches);
    setJokers(newTotal);
    if (expiredCount > 0) {
      appendJokerLog({ delta: -expiredCount, reason: 'expired' });
      setTimeout(() => Alert.alert(
        t("alertJokerExpiredTitle"),
        t("alertJokerExpiredMsg", { count: expiredCount, total: newTotal })
      ), 500);
    }
    return { batches: activeBatches, total: newTotal };
  };

  // --- PENDING JOKER REDEMPTION ---
  // Pure resolver: given persisted state `p`, decide what should happen with pendingJokerDate.
  // Returns { action: 'redeem' | 'expire' | 'keep' | 'none', ...payload }
  const resolvePendingJoker = (p) => {
    const pending = p?.pendingJokerDate || null;
    if (!pending) return { action: 'none' };
    const today = new Date().toLocaleDateString('sv-SE');
    if (pending === today) {
      const currentStreak = p.streak || 0;
      const newStreak = currentStreak > 0 ? currentStreak + 1 : 1;
      const rawBatches = p.jokerBatches || [];
      const rawImportSpent = p.importedJokersSpent || 0;
      const { batches: newBatches, importSpent: newImportSpent, from: dedFrom } =
        deductOneJokerPure(rawBatches, rawImportSpent, currentStreak, p.importedJokers || 0, p.importedJokersDate || null);
      const newTotal = calcTotalJokers(
        newBatches, p.importedJokers || 0, p.importedJokersDate || null, newImportSpent, newStreak
      );
      /* return {
        action: 'redeem',
        today, newStreak, newBatches, newImportSpent, newTotal,
        prevLongest: p.longestStreak || 0,
        targetHours: p.targetHours || 15, // <-- WICHTIG: Sichert den Zyklus
      }; */
      return {
        action: 'redeem',
        today, newStreak, newBatches, newImportSpent, newTotal,
        prevLongest: p.longestStreak || 0,
        targetHours: p.targetHours || 15,
        useFixedWindow: p.useFixedWindow !== undefined ? p.useFixedWindow : true,
        windowEnd: p.windowEnd || null,
        history: p.history || [],
        dedFrom
      };
    }
    if (pending < today) return { action: 'expire' };
    return { action: 'keep', pending };
  };

  // Apply a resolved pending-joker action to state. Safe to call from loadData OR resume.
  // Idempotent: nutzt jokerRedeemLock.current als Lock pro Session+Datum,
  // und schreibt pendingJokerDate=null direkt nach Storage, damit jeder spätere Aufruf
  // (auch aus paralleler Race Condition) "nichts zu tun" sieht.
  const applyPendingJokerResolution = (resolution) => {
    if (!resolution || resolution.action === 'none') return false;
    if (resolution.action === 'expire') {
      setPendingJokerDate(null);
      return false;
    }
    if (resolution.action === 'keep') {
      setPendingJokerDate(resolution.pending);
      return false;
    }
    if (resolution.action === 'redeem') {
      // Doppelaufruf-Schutz: nur einmal pro Session + Datum redeemen
      if (jokerRedeemLock.current === resolution.today) return true;
      jokerRedeemLock.current = resolution.today;

      const r = resolution;
      // Log-Eintrag für den Einsatz vorbereiten (wird unten MIT in den Storage-Write gegeben)
      const spendLogEntry = {
        id: `${Date.now().toString(36)}-pj-${Math.random().toString(36).slice(2, 6)}`,
        date: new Date().toISOString(),
        delta: -1,
        reason: r.dedFrom === 'import' ? 'spentImport' : 'spent',
      };
      setJokerLog(prev => [spendLogEntry, ...(prev || [])].slice(0, 500));

      setStreak(r.newStreak);
      setLongestStreak(prev => Math.max(prev, r.newStreak));
      setLastSuccessDate(r.today);
      setJokerBatches(r.newBatches);
      setImportedJokersSpent(r.newImportSpent);
      setJokers(r.newTotal);
      setIsFasting(false); setStartTime(null); setElapsed(0);

    /*   // Essenstimer mit korrekter Startzeit:
      // Bei festem Fenster → windowEnd (= reguläres Fastenende)
      // Ohne festes Fenster → Ø Fastenendzeit aus History (circular mean)
      // Fallback → jetzt
      const eatingStart = (() => {
        const now = new Date();
        if (useFixedWindow && windowEnd) {
          const ref = new Date(windowEnd);
          const t = new Date();
          t.setHours(ref.getHours(), ref.getMinutes(), 0, 0);
          // Wenn die Uhrzeit noch nicht erreicht ist (Joker morgens eingelöst vor windowEnd),
          // nehmen wir jetzt als Startzeit — der Timer läuft ab sofort
          return t <= now ? t : now;
        }
        const successful = fastingHistory.filter(e => e.targetReached && e.type === 'fast');
        if (successful.length >= 3) {
          const endMinutes = successful.map(e => {
            const d = new Date(e.end);
            return d.getHours() * 60 + d.getMinutes();
          });
          const radians = endMinutes.map(m => (m / (24 * 60)) * 2 * Math.PI);
          const sinMean = radians.reduce((s, r) => s + Math.sin(r), 0) / radians.length;
          const cosMean = radians.reduce((s, r) => s + Math.cos(r), 0) / radians.length;
          let angle = Math.atan2(sinMean, cosMean);
          if (angle < 0) angle += 2 * Math.PI;
          const avgMin = Math.round((angle / (2 * Math.PI)) * 24 * 60) % (24 * 60);
          const t = new Date();
          t.setHours(Math.floor(avgMin / 60), avgMin % 60, 0, 0);
          return t <= now ? t : now;
        }
        return now;
      })(); */ // falsche Logik im vorangengangen Block??
      // --- DUAL-LOGIK FÜR JOKER-ESSENSFENSTER ---
      // Wir nutzen die Werte aus "r" (resolution), da die React-States 
      // beim Kaltstart der App noch leer sein könnten (Stale State).
      const currentTargetHours = r.targetHours || targetHours;
      const eatingTargetMs = (24 - currentTargetHours) * 3600000;
      const now = new Date();

      // 1. Bestimme den regulären/durchschnittlichen Essensstart für heute
      const regularStart = (() => {
        if (r.useFixedWindow && r.windowEnd) {
          const ref = new Date(r.windowEnd);
          const t = new Date();
          t.setHours(ref.getHours(), ref.getMinutes(), 0, 0);
          return t;
        }
        const successful = (r.history || fastingHistory).filter(e => e.targetReached && e.type === 'fast');
        if (successful.length >= 3) {
          const endMinutes = successful.map(e => {
            const d = new Date(e.end);
            return d.getHours() * 60 + d.getMinutes();
          });
          const radians = endMinutes.map(m => (m / (24 * 60)) * 2 * Math.PI);
          const sinMean = radians.reduce((s, r) => s + Math.sin(r), 0) / radians.length;
          const cosMean = radians.reduce((s, r) => s + Math.cos(r), 0) / radians.length;
          let angle = Math.atan2(sinMean, cosMean);
          if (angle < 0) angle += 2 * Math.PI;
          const avgMin = Math.round((angle / (2 * Math.PI)) * 24 * 60) % (24 * 60);
          const t = new Date();
          t.setHours(Math.floor(avgMin / 60), avgMin % 60, 0, 0);
          return t;
        }
        const fallback = new Date();
        fallback.setHours(12, 0, 0, 0);
        return fallback;
      })();

      // 2. Berechne Zustand basierend auf der App-Öffnungszeit
      let finalEatingStart = now;
      let shouldEat = true;

      if (now >= regularStart) {
        // Fall A: App wird SPÄTER geöffnet -> Fenster lief virtuell schon ab regularStart
        finalEatingStart = regularStart;
        if (now.getTime() >= regularStart.getTime() + eatingTargetMs) {
          // Essensfenster ist für heute laut Zyklus bereits komplett abgelaufen
          shouldEat = false;
        }
      } else {
        // Fall B: App wird MORGENS (vor der Zeit) geöffnet -> Fenster startet ab JETZT
        finalEatingStart = now;
      }

      setIsEating(shouldEat);
      setEatingStartTime(shouldEat ? finalEatingStart : null);
      setPendingJokerDate(null);
      // History-Eintrag mit Duplicate-Guard
      setFastingHistory(prev => {
        const todayStr = r.today;
        const alreadyHas = prev.some(e => e.type === 'joker' &&
          new Date(e.end).toLocaleDateString('sv-SE') === todayStr);
        if (alreadyHas) return prev;
        return [{
          id: nextId(), start: new Date(), end: new Date(),
          duration: 0, targetReached: true, type: 'joker'
        }, ...prev];
      });

      // Storage-Idempotenz: ALLE relevanten Felder sofort schreiben — inklusive
      // Essenszeit und Joker-Log, sonst überschreibt dieser Write später
      // das reguläre persistState und der Einsatz/Timer geht verloren.
      AsyncStorage.getItem('fastingState_apk_v1').then(raw => {
        if (!raw) return;
        try {
          const parsed = JSON.parse(raw);
          parsed.pendingJokerDate = null;
          parsed.streak = r.newStreak;
          parsed.lastSuccessDate = r.today;
          parsed.jokerBatches = r.newBatches;
          parsed.importedJokersSpent = r.newImportSpent;
          parsed.jokers = r.newTotal;
          // Fasten beendet, Essenszeit gemäß berechnetem Zustand
          parsed.isFasting = false;
          parsed.startTime = null;
          parsed.isEating = shouldEat;
          parsed.eatingStartTime = shouldEat ? finalEatingStart.toISOString() : null;
          // Joker-Log mit dem Einsatz-Eintrag
          const prevLog = Array.isArray(parsed.jokerLog) ? parsed.jokerLog : [];
          if (!prevLog.some(e => e.id === spendLogEntry.id)) {
            parsed.jokerLog = [spendLogEntry, ...prevLog].slice(0, 500);
          }
          const hist = parsed.history || [];
          const alreadyHas = hist.some(e => e.type === 'joker' &&
            new Date(e.start).toLocaleDateString('sv-SE') === r.today);
          if (!alreadyHas) {
            const now2 = new Date().toISOString();
            hist.unshift({ id: nextId(), start: now2, end: now2, duration: 0, targetReached: true, type: 'joker' });
            parsed.history = hist;
          }
          if (r.newStreak > (parsed.longestStreak || 0)) parsed.longestStreak = r.newStreak;
          return AsyncStorage.setItem('fastingState_apk_v1', JSON.stringify(parsed));
        } catch {}
      }).catch(() => {});

      setTimeout(() => Alert.alert(
        t("alertJokerRedeemedTitle"),
        t("alertJokerUsedStreak", { streak: r.newStreak })
      ), 800);
      return true;
    }
    return false;
  };
  const formatDate = (d) => d ? new Date(d).toLocaleDateString(LOCALE, { weekday: 'short', day: '2-digit', month: '2-digit' }) : '';
  const formatDuration = (ms) => {
    if (ms < 0) ms = 0;
    const h = Math.floor(ms / 3600000); const m = Math.floor((ms % 3600000) / 60000); const s = Math.floor((ms % 60000) / 1000);
    return `${h.toString().padStart(2, '0')}:${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')}`;
  };
  const formatHoursMinutes = (ms) => {
    const h = Math.floor(ms / 3600000); const m = Math.floor((ms % 3600000) / 60000);
    return `${h}h ${m}m`;
  };
  const formatTimeOnly = (d) => {
    if (!d) return "00:00";
    const date = new Date(d);
    return `${date.getHours().toString().padStart(2, '0')}:${date.getMinutes().toString().padStart(2, '0')}`;
  };
  const getStartOfWeek = (date = new Date()) => {
    const d = new Date(date); const day = d.getDay();
    d.setDate(d.getDate() - day + (day === 0 ? -6 : 1)); d.setHours(0, 0, 0, 0); return d;
  };
  const getIsoWeek = (date) => {
    const d = new Date(Date.UTC(date.getFullYear(), date.getMonth(), date.getDate()));
    const dayNum = d.getUTCDay() || 7;
    d.setUTCDate(d.getUTCDate() + 4 - dayNum);
    const yearStart = new Date(Date.UTC(d.getUTCFullYear(), 0, 1));
    return Math.ceil(((d - yearStart) / 86400000 + 1) / 7);
  };

  // --- WOCHENBERICHT ---
  // Alles wird aus History und Joker-Protokoll abgeleitet – nichts gespeichert, daher auch rückwirkend und nach Edits korrekt.
  const minutesOfDay = (d) => { const x = new Date(d); return x.getHours() * 60 + x.getMinutes(); };
  const circularMeanMin = (arr) => {
    if (!arr.length) return null;
    let sn = 0, cs = 0;
    arr.forEach(m => { const a = (m / 1440) * 2 * Math.PI; sn += Math.sin(a); cs += Math.cos(a); });
    let a = Math.atan2(sn / arr.length, cs / arr.length);
    if (a < 0) a += 2 * Math.PI;
    return Math.round((a / (2 * Math.PI)) * 1440) % 1440;
  };
  const circularDiffMin = (a, b) => { let d = a - b; if (d > 720) d -= 1440; if (d < -720) d += 1440; return d; };
  const minToHHMM = (m) => m === null ? '–' : `${String(Math.floor(m / 60)).padStart(2, '0')}:${String(m % 60).padStart(2, '0')}`;

  const computeWeekBasics = (ws) => {
    const we = new Date(ws); we.setDate(we.getDate() + 7);
    const now = new Date();
    const inWeek = (dt) => { const d = new Date(dt); return d >= ws && d < we; };
    const fasts = fastingHistory.filter(e => e.type === 'fast' && inWeek(e.end));
    const jokerEntries = fastingHistory.filter(e => e.type === 'joker' && inWeek(e.end));
    const dayKey = (dt) => getLocalYYYYMMDD(new Date(dt));
    const successDays = new Set(fasts.filter(e => e.targetReached).map(e => dayKey(e.end)));
    const vacDays = new Set(fastingHistory.filter(e => e.type === 'vacation' && inWeek(e.end)).map(e => dayKey(e.end)));

    // Bewertbare Tage: vergangene Tage der Woche (laufende Woche inkl. heute), ohne reine Urlaubstage
    const todayEnd = new Date(now.getFullYear(), now.getMonth(), now.getDate() + 1);
    const lastDay = we < todayEnd ? we : todayEnd;
    let totalDays = 0;
    for (let d = new Date(ws); d < lastDay; d.setDate(d.getDate() + 1)) {
      const k = getLocalYYYYMMDD(d);
      if (!vacDays.has(k) || successDays.has(k)) totalDays++;
    }

    const avgMs = fasts.length ? fasts.reduce((s, e) => s + e.duration, 0) / fasts.length : null;
    const startMins = fasts.map(e => minutesOfDay(e.start));
    const endMins = fasts.map(e => minutesOfDay(e.end));
    const avgStart = circularMeanMin(startMins);
    const avgEnd = circularMeanMin(endMins);
    const spread = (fasts.length >= 3 && avgStart !== null)
      ? Math.round(startMins.reduce((s, m) => s + Math.abs(circularDiffMin(m, avgStart)), 0) / startMins.length)
      : null;

    // Essensfenster: Lücke zwischen Ende eines Fastens und Beginn des nächsten (zugeordnet nach Fastenende)
    const allFasts = fastingHistory.filter(e => e.type === 'fast').sort((a, b) => new Date(a.start) - new Date(b.start));
    const eatGaps = [];
    for (let i = 1; i < allFasts.length; i++) {
      const prev = allFasts[i - 1];
      if (!inWeek(prev.end)) continue;
      const gap = new Date(allFasts[i].start) - new Date(prev.end);
      if (gap > 0 && gap < 20 * 3600000) eatGaps.push(gap);
    }
    const avgEatMs = eatGaps.length ? eatGaps.reduce((s, g) => s + g, 0) / eatGaps.length : null;

    // Joker-Bewegungen laut Protokoll
    const logInWeek = (jokerLog || []).filter(e => inWeek(e.date));
    const jokersEarned = logInWeek.filter(e => e.delta > 0 && e.reason !== 'refund').reduce((s, e) => s + e.delta, 0);
    const jokersExpired = logInWeek.filter(e => e.reason === 'expired').reduce((s, e) => s - e.delta, 0)
      + getImportDecayEvents().filter(e => inWeek(new Date(new Date(e.date).getTime() - 3 * 3600000))).reduce((s, e) => s - e.amount, 0);

    const graceCount = fasts.filter(e => e.usedGrace).length;
    const totalHrs = fasts.reduce((s, e) => s + e.duration / 3600000, 0);
    const overtimeReached = fasts.length >= 6 && totalHrs >= fasts.length * (targetHours + 1);

    const sortedByDur = [...fasts].sort((a, b) => b.duration - a.duration);
    return {
      ws, we, fasts, fastCount: fasts.length, avgMs, avgStart, avgEnd, spread, avgEatMs,
      successCount: successDays.size, totalDays, graceCount,
      jokersUsed: jokerEntries.length, jokersEarned, jokersExpired: Math.round(jokersExpired),
      overtimeReached, avgHrs: fasts.length ? totalHrs / fasts.length : null,
      best: sortedByDur[0] || null, worst: sortedByDur.length > 1 ? sortedByDur[sortedByDur.length - 1] : null,
    };
  };

  const getWeeklyReport = (offset) => {
    const thisMonday = getStartOfWeek(new Date());
    const ws = new Date(thisMonday); ws.setDate(ws.getDate() - offset * 7);
    const pws = new Date(ws); pws.setDate(pws.getDate() - 7);
    const cur = computeWeekBasics(ws);
    const prev = computeWeekBasics(pws);

    // Joker-Bestand jeweils zum Wochenende (laufende Woche: jetzt)
    const series = getJokerBalanceSeries(offset + 1, 0);
    const balCur = series[1] && series[1].hasData ? Math.round(series[1].total) : null;
    const balPrev = series[0] && series[0].hasData ? Math.round(series[0].total) : null;

    // Bester Ø der letzten 8 Wochen?
    let best8 = false;
    if (cur.fastCount >= 4 && cur.avgMs !== null) {
      best8 = true;
      for (let i = 1; i <= 7; i++) {
        const w = new Date(ws); w.setDate(w.getDate() - i * 7);
        const b = computeWeekBasics(w);
        if (b.fastCount >= 4 && b.avgMs >= cur.avgMs) { best8 = false; break; }
      }
    }

    // Erkenntnisse (regelbasiert, nach Priorität)
    const ins = [];
    const hasPrev = prev.fastCount > 0;
    if (cur.fastCount > 0) {
      const goalDiff = cur.successCount - prev.successCount;
      if (cur.totalDays > 0 && cur.successCount === cur.totalDays && offset > 0) ins.push({ p: 9, text: t("reportInsPerfect") });
      if (best8) ins.push({ p: 8, text: t("reportInsBest8") });
      if (cur.jokersUsed >= 2 && cur.jokersUsed > cur.jokersEarned) ins.push({ p: 8, text: t("reportInsJokerHeavy", { n: cur.jokersUsed, earned: cur.jokersEarned }) });
      if (hasPrev && cur.avgStart !== null && prev.avgStart !== null) {
        const shift = circularDiffMin(cur.avgStart, prev.avgStart);
        if (shift >= 30 && goalDiff < 0) ins.push({ p: 7, text: t("reportInsStartLaterWorse", { min: shift }) });
        else if (Math.abs(shift) >= 30) ins.push({ p: 4, text: t("reportInsStartShift", { min: Math.abs(shift), dir: shift > 0 ? t("reportLater") : t("reportEarlier") }) });
      }
      if (hasPrev && goalDiff >= 1) ins.push({ p: 6, text: t("reportInsGoalUp", { n: goalDiff }) });
      if (hasPrev && goalDiff <= -1) ins.push({ p: 6, text: t("reportInsGoalDown", { n: -goalDiff }) });
      if (hasPrev && cur.avgMs !== null && prev.avgMs !== null) {
        const dMin = Math.round((cur.avgMs - prev.avgMs) / 60000);
        if (dMin >= 20) ins.push({ p: 5, text: t("reportInsDurUp", { min: dMin }) });
        if (dMin <= -20) ins.push({ p: 5, text: t("reportInsDurDown", { min: -dMin }) });
      }
      const eatTarget = 24 - targetHours;
      if (cur.avgEatMs !== null && cur.avgEatMs / 3600000 > eatTarget + 0.5) ins.push({ p: 5, text: t("reportInsEatLong", { h: (cur.avgEatMs / 3600000).toFixed(1), target: eatTarget }) });
      if (cur.spread !== null && cur.spread >= 45) ins.push({ p: 4, text: t("reportInsIrregular", { min: cur.spread }) });
      if (cur.spread !== null && cur.spread <= 15) ins.push({ p: 3, text: t("reportInsRegular", { min: cur.spread }) });
      if (cur.jokersUsed === 0 && cur.graceCount === 0 && cur.fastCount >= 5) ins.push({ p: 2, text: t("reportInsJokerNone") });
    }
    ins.sort((a, b) => b.p - a.p);
    const insights = ins.slice(0, 3).map(i => i.text);
    if (cur.fastCount > 0 && insights.length === 0) insights.push(t("reportInsNothing"));

    return { offset, cur, prev, balCur, balPrev, insights, weekNo: getIsoWeek(ws) };
  };

  const getReportMaxOffset = () => {
    const firstEnd = fastingHistory.reduce((min, e) => { const ts = new Date(e.end).getTime(); return ts < min ? ts : min; }, Infinity);
    if (!isFinite(firstEnd)) return 1;
    const diff = getStartOfWeek(new Date()) - getStartOfWeek(new Date(firstEnd));
    return Math.max(1, Math.round(diff / (7 * 86400000)));
  };

  const getDaysFastedThisWeek = () => {
    const start = getStartOfWeek();
    // Zählt jetzt nach END-Datum
    return fastingHistory.filter(e => e.targetReached && new Date(e.end) >= start && new Date(e.end) <= new Date()).length;
  };

  // Wöchentliche Joker-Bilanz: Vergangenheit (aus Protokoll rekonstruiert) + Prognose.
  // Liefert Wochen-Buckets mit { weekStart, earned, imported, total, isFuture, hasData }.
  const getJokerBalanceSeries = (weeksBack = 12, weeksAhead = 12) => {
    const now = new Date();
    const nowTs = now.getTime();
    const thisMonday = getStartOfWeek(now);
    const log = [...(jokerLog || [])].map(e => ({ ...e, ts: new Date(e.date).getTime() }));
    const logStartTs = log.length > 0 ? Math.min(...log.map(e => e.ts)) : Infinity;

    // Anker: aktueller Stand
    const earnedNow = (jokerBatches || [])
      .filter(b => isBatchActive(b, nowTs, streak))
      .reduce((s, b) => s + b.amount, 0);
    const importSpentNow = importedJokersSpent || 0;
    // Wie viele Altbestands-Joker waren zu einem Zeitpunkt bereits eingesetzt?
    const importSpentAt = (ts) => ts >= nowTs
      ? importSpentNow
      : Math.max(0, importSpentNow - log.filter(e => e.reason === 'spentImport' && e.ts > ts).length);

    const buckets = [];
    for (let i = -weeksBack; i <= weeksAhead; i++) {
      const wStart = new Date(thisMonday);
      wStart.setDate(wStart.getDate() + i * 7);
      const wEndTs = wStart.getTime() + 7 * 86400000 - 1;
      const isCurrent = i === 0;
      const isFuture = i > 0;
      // Bewertungszeitpunkt: vergangene/zukünftige Wochen am Wochenende, aktuelle Woche = jetzt
      const evalTs = isCurrent ? nowTs : wEndTs;

      let earned;
      if (isCurrent) {
        earned = earnedNow;
      } else if (isFuture) {
        // Prognose: bekannte Verfallsdaten, keine neuen Verdienste
        earned = (jokerBatches || [])
          .filter(b => isBatchActive(b, evalTs, streak))
          .reduce((s, b) => s + b.amount, 0);
      } else {
        // Vergangenheit: Log-Bewegungen nach dem Zeitpunkt rückgängig machen
        const earnedDelta = log
          .filter(e => e.ts > evalTs && e.reason !== 'spentImport')
          .reduce((s, e) => s + e.delta, 0);
        earned = Math.max(0, earnedNow - earnedDelta);
      }
      const imported = calcImportRemainingAt(importedJokers, importedJokersDate, importSpentAt(evalTs), evalTs);
      const hasData = isCurrent || isFuture || evalTs >= logStartTs;
      buckets.push({ weekStart: wStart, earned, imported, total: earned + imported, isFuture, isCurrent, hasData });
    }
    return buckets;
  };

  // Wöchentlicher Zerfall des Altbestands als abgeleitete Verlaufs-Einträge.
  // Nicht gespeichert, sondern deterministisch berechnet – deshalb auch rückwirkend vollständig.
  const getImportDecayEvents = () => {
    if (!importedJokers || !importedJokersDate) return [];
    const nowTs = Date.now();
    const importTs = new Date(importedJokersDate).getTime();
    const log = (jokerLog || []).map(e => ({ ...e, ts: new Date(e.date).getTime() }));
    const spentAt = (ts) => Math.max(0, (importedJokersSpent || 0) - log.filter(e => e.reason === 'spentImport' && e.ts > ts).length);
    const events = [];
    let wStart = getStartOfWeek(new Date(importTs)).getTime();
    while (wStart < nowTs) {
      const a = Math.max(wStart, importTs);
      const b = Math.min(wStart + 7 * 86400000, nowTs);
      // Einsatz-Stand konstant halten, damit nur der Zerfall gemessen wird
      const spent = spentAt(b);
      const decay = calcImportRemainingAt(importedJokers, importedJokersDate, spent, a)
                  - calcImportRemainingAt(importedJokers, importedJokersDate, spent, b);
      if (decay >= 1) events.push({ key: `d-${wStart}`, date: new Date(b), amount: -decay, reason: 'importDecay' });
      wStart += 7 * 86400000;
    }
    return events;
  };

  // Berechnet den aktuellen Stand aller Joker-Verdienstmöglichkeiten für das Übersichts-Popup.
  const getBonusProgress = () => {
    const now = new Date();
    const weekStart = getStartOfWeek();

    // 1) Basis: +1 pro 7 gefastete Tage
    const baseDone = weeksClean % 7;
    const baseLeft = 7 - baseDone;

    // 2) Durchhalte: +2 alle 90 gefastete Tage
    const streakDone = weeksClean % 90;
    const streakLeft = 90 - streakDone;

    // 3) Jahrestag: +10 am App-Jahrestag (erster Fasten-Eintrag)
    const firstFast = [...fastingHistory].filter(e => e.type === 'fast').sort((a, b) => new Date(a.start) - new Date(b.start))[0];
    let anniversaryDaysLeft = null;
    if (firstFast) {
      const first = new Date(firstFast.start);
      let next = new Date(now.getFullYear(), first.getMonth(), first.getDate());
      if (next < new Date(now.getFullYear(), now.getMonth(), now.getDate())) {
        next = new Date(now.getFullYear() + 1, first.getMonth(), first.getDate());
      }
      anniversaryDaysLeft = Math.max(0, Math.round((next - new Date(now.getFullYear(), now.getMonth(), now.getDate())) / 86400000));
    }

    // 4) Überstunden: Bonus verlangt Wochen-Schnitt ≥ Ziel+1h (bei ≥6 Fasten).
    // Balken misst, wie nah der bisherige Wochen-SCHNITT an der Schwelle (Ziel+1) liegt.
    const fastsThisWeek = fastingHistory.filter(e => e.type === 'fast' && new Date(e.end) >= weekStart && new Date(e.end) <= now);
    const hoursThisWeek = fastsThisWeek.reduce((s, e) => s + e.duration / 3600000, 0);
    const avgThisWeek = fastsThisWeek.length > 0 ? hoursThisWeek / fastsThisWeek.length : 0;
    const overtimeThresholdAvg = targetHours + 1; // Ø-Schwelle pro Tag
    const overtimeDelta = avgThisWeek - targetHours; // wie viel über Ziel im Schnitt (für Text)
    const overtimeThreshold = fastsThisWeek.length * (targetHours + 1); // skaliert mit Anzahl Fasten
    const overtimeReached = fastsThisWeek.length >= 6 && hoursThisWeek >= overtimeThreshold;
    // Balken: kombiniert Schnitt-über-Ziel UND Fasten-Fortschritt (beide Bedingungen nötig).
    // avgFactor: 0 bei Ziel, 1 bei Ziel+1. countFactor: Anteil der nötigen 6 Fasten.
    const avgFactor = fastsThisWeek.length === 0 ? 0 : Math.max(0, Math.min(1, (avgThisWeek - targetHours) / 1));
    const countFactor = Math.min(1, fastsThisWeek.length / 6);
    const overtimePct = overtimeReached ? 1 : avgFactor * countFactor;

    // 5) 7-Tage-Lauf ohne Joker: saubere Tage seit letztem Bonus bzw. letztem Bruch
    const cleanRunDone = cleanRunMarker === undefined ? 0 : computeCleanRunDays(fastingHistory, cleanRunMarker || null).length % 7;

    // 6) Rekord: aktueller PR
    const prMs = longestFastMs;

    return {
      base: { done: baseDone, left: baseLeft, pct: baseDone / 7 },
      streak: { done: streakDone, left: streakLeft, pct: streakDone / 90 },
      anniversary: { daysLeft: anniversaryDaysLeft, pct: anniversaryDaysLeft !== null ? (365 - anniversaryDaysLeft) / 365 : 0 },
      overtime: { delta: overtimeDelta, reached: overtimeReached, avgThisWeek, fastsCount: fastsThisWeek.length, pct: overtimePct },
      cleanRun: { done: cleanRunDone, left: 7 - cleanRunDone, pct: cleanRunDone / 7 },
      record: { prMs },
    };
  };

  // --- STATS ---
  const getStats = () => {
    const successful = fastingHistory.filter(e => e.targetReached && e.type === 'fast');
    const allFasts = fastingHistory.filter(e => e.type === 'fast');
    const totalMs = successful.reduce((sum, e) => sum + e.duration, 0);
    const totalHours = Math.floor(totalMs / 3600000);

    // Avg last 30 days
    const thirtyDaysAgo = new Date(); thirtyDaysAgo.setDate(thirtyDaysAgo.getDate() - 30);
    const recentSuccess = successful.filter(e => new Date(e.end) >= thirtyDaysAgo);
    const avgHours = recentSuccess.length > 0
      ? (recentSuccess.reduce((sum, e) => sum + e.duration, 0) / recentSuccess.length / 3600000).toFixed(1) : '0';

    // Success rate
    const successRate = allFasts.length > 0 ? Math.round((successful.length / allFasts.length) * 100) : 0;

    // Median duration (of successful fasts)
    let medianHours = '–';
    if (successful.length > 0) {
      const sorted = [...successful].sort((a, b) => a.duration - b.duration);
      const mid = Math.floor(sorted.length / 2);
      const medianMs = sorted.length % 2 !== 0 ? sorted[mid].duration : (sorted[mid - 1].duration + sorted[mid].duration) / 2;
      medianHours = (medianMs / 3600000).toFixed(1);
    }

    // Konsistenz-Score: standard deviation of start hours → lower = more consistent → score 0-100
    let consistencyScore = '–';
    if (allFasts.length >= 3) {
      const startHours = allFasts.map(e => new Date(e.start).getHours() + new Date(e.start).getMinutes() / 60);
      const mean = startHours.reduce((a, b) => a + b, 0) / startHours.length;
      const variance = startHours.reduce((sum, h) => sum + Math.pow(h - mean, 2), 0) / startHours.length;
      const stdDev = Math.sqrt(variance);
      // stdDev of 0 = 100, stdDev of 3h or more = 0
      consistencyScore = Math.max(0, Math.round(100 - (stdDev / 3) * 100));
    }

    // Best week (most successful days in a single calendar week)
    let bestWeekCount = 0;
    if (successful.length > 0) {
      const weekMap = {};
      successful.forEach(e => {
        const d = new Date(e.end);
        const day = d.getDay();
        const monday = new Date(d);
        monday.setDate(d.getDate() - (day === 0 ? 6 : day - 1));
        monday.setHours(0, 0, 0, 0);
        const key = monday.toISOString().split('T')[0];
        weekMap[key] = (weekMap[key] || 0) + 1;
      });
      bestWeekCount = Math.max(...Object.values(weekMap));
    }

    // Favourite start hour → exakte Durchschnitts-Startzeit
    let favouriteStart = '–';
    if (allFasts.length >= 3) {
      const startMinutes = allFasts.map(e => {
        const d = new Date(e.start);
        return d.getHours() * 60 + d.getMinutes();
      });
      const radians = startMinutes.map(m => (m / (24 * 60)) * 2 * Math.PI);
      const sinMean = radians.reduce((s, r) => s + Math.sin(r), 0) / radians.length;
      const cosMean = radians.reduce((s, r) => s + Math.cos(r), 0) / radians.length;
      let angle = Math.atan2(sinMean, cosMean);
      if (angle < 0) angle += 2 * Math.PI;
      const avgMin = Math.round((angle / (2 * Math.PI)) * 24 * 60) % (24 * 60);
      favouriteStart = `${Math.floor(avgMin / 60).toString().padStart(2, '0')}:${(avgMin % 60).toString().padStart(2, '0')}${t("timeSuffix")}`;
    }

    // Average eating start time (= end of fast), midnight-safe
    let avgEatingStart = '–';
    if (successful.length >= 3) {
      // Convert all end times to minutes since midnight, then average
      // To handle midnight wraparound (e.g. 23:30 and 00:30 should avg to 00:00, not 12:00),
      // anchor all times relative to the first entry and unwrap from there.
      const endMinutes = successful.map(e => {
        const d = new Date(e.end);
        return d.getHours() * 60 + d.getMinutes();
      });
      // Use circular mean: convert to unit vectors, average, convert back
      const radians = endMinutes.map(m => (m / (24 * 60)) * 2 * Math.PI);
      const sinMean = radians.reduce((s, r) => s + Math.sin(r), 0) / radians.length;
      const cosMean = radians.reduce((s, r) => s + Math.cos(r), 0) / radians.length;
      let angle = Math.atan2(sinMean, cosMean);
      if (angle < 0) angle += 2 * Math.PI;
      const avgMin = Math.round((angle / (2 * Math.PI)) * 24 * 60) % (24 * 60);
      avgEatingStart = `${Math.floor(avgMin / 60).toString().padStart(2, '0')}:${(avgMin % 60).toString().padStart(2, '0')}${t("timeSuffix")}`;
    }

    return { totalHours, avgHours, successRate, successCount: successful.length, medianHours, consistencyScore, bestWeekCount, favouriteStart, avgEatingStart, allFastsCount: allFasts.length,
      // Joker stats
      jokerTotal: fastingHistory.filter(e => e.type === 'joker').length,
      jokerAvgPerMonth: (() => {
        const jokerEntries = fastingHistory.filter(e => e.type === 'joker');
        if (jokerEntries.length === 0) return '0';
        const oldest = new Date(Math.min(...jokerEntries.map(e => new Date(e.end).getTime())));
        const monthsSpan = Math.max(1, (new Date() - oldest) / (1000 * 60 * 60 * 24 * 30));
        return (jokerEntries.length / monthsSpan).toFixed(1);
      })(),

      // Wochentag-Analyse: Erfolgsrate & Ø Dauer pro Wochentag
      weekdayStats: (() => {
        const ws = t("weekdaysShort").split(','); const days = [...ws.slice(1), ws[0]];
        return days.map((label, i) => {
          const dayIndex = i === 6 ? 0 : i + 1;
          const fastsOnDay = allFasts.filter(e => new Date(e.end).getDay() === dayIndex);
          const jokersOnDay = fastingHistory.filter(e => e.type === 'joker' && new Date(e.end).getDay() === dayIndex);
          const allOnDay = [...fastsOnDay, ...jokersOnDay];
          const successOnDay = allOnDay.filter(e => e.targetReached || e.usedGrace);
          const rate = allOnDay.length > 0 ? Math.round((successOnDay.length / allOnDay.length) * 100) : null;
          const successFasts = fastsOnDay.filter(e => e.targetReached || e.usedGrace);
          const avgDur = successFasts.length > 0
            ? successFasts.reduce((s, e) => s + e.duration, 0) / successFasts.length / 3600000 : 0;
          return { label, rate, count: allOnDay.length, avgDur: avgDur.toFixed(1) };
        });
      })(),

      // Fastenqualität-Score 0–100
      qualityScore: (() => {
        if (allFasts.length < 3) return null;
        const recentFasts = allFasts.slice(0, Math.min(allFasts.length, 14));
        const successRate30 = recentFasts.filter(e => e.targetReached).length / recentFasts.length;
        const graceRate = recentFasts.filter(e => e.usedGrace).length / recentFasts.length;
        const jokerRate = fastingHistory.filter(e => e.type === 'joker' &&
          new Date(e.start) >= new Date(Date.now() - 14 * 86400000)).length / Math.max(recentFasts.length, 1);
        const abortRate = recentFasts.filter(e => !e.targetReached && !e.usedGrace).length / recentFasts.length;
        const score = Math.round(
          successRate30 * 60 +
          (1 - graceRate) * 15 +
          (1 - jokerRate) * 15 +
          (1 - abortRate) * 10
        );
        const trend = (() => {
          if (allFasts.length < 6) return null;
          const old = allFasts.slice(Math.min(7, allFasts.length), Math.min(14, allFasts.length));
          const rec = allFasts.slice(0, Math.min(7, allFasts.length));
          if (old.length < 2) return null;
          const oldScore = old.filter(e => e.targetReached).length / old.length;
          const recScore = rec.filter(e => e.targetReached).length / rec.length;
          return recScore - oldScore;
        })();
        return { score, trend };
      })(),

      // Optimale Startzeit: Vergleich zwischen Kurzzeit-Trend (30 Tage) und Langzeit-Historie
      optimalStart: (() => {
        // Hilfsfunktion: Berechnet das gleitende 30-Minuten-Fenster für ein beliebiges Array an Fasten-Starts
        const calculateWindow = (fastsArray) => {
          const mappedFasts = fastsArray.map(e => {
            const d = new Date(e.start);
            return { m: d.getHours() * 60 + d.getMinutes(), success: e.targetReached };
          });

          let bestScore = -1;
          let bestWindowFasts = [];

          for (let i = 0; i < 1440; i++) {
            let currentFasts = [];
            let success = 0;
            mappedFasts.forEach(f => {
              let inWindow = (i + 30 < 1440) ? (f.m >= i && f.m <= i + 30) : (f.m >= i || f.m <= (i + 30) % 1440);
              if (inWindow) {
                currentFasts.push(f);
                if (f.success) success++;
              }
            });

            const total = currentFasts.length;
            if (total >= 3) {
              const score = (success / total) * Math.sqrt(total);
              if (score > bestScore) {
                bestScore = score;
                bestWindowFasts = currentFasts; 
              }
            }
          }

          if (bestWindowFasts.length === 0) return null;

          // Schwerpunkt (Center of Mass)
          const radians = bestWindowFasts.map(f => (f.m / 1440) * 2 * Math.PI);
          const sinMean = radians.reduce((s, r) => s + Math.sin(r), 0) / radians.length;
          const cosMean = radians.reduce((s, r) => s + Math.cos(r), 0) / radians.length;
          let angle = Math.atan2(sinMean, cosMean);
          if (angle < 0) angle += 2 * Math.PI;
          const avgMin = Math.round((angle / (2 * Math.PI)) * 1440) % 1440;

          // Finale Formatierung +/- 15 Minuten
          const finalStartMin = (avgMin - 15 + 1440) % 1440;
          const finalEndMin = (avgMin + 15) % 1440;

          const sh = Math.floor(finalStartMin / 60); const sm = finalStartMin % 60;
          const eh = Math.floor(finalEndMin / 60); const em = finalEndMin % 60;
          const label = `${sh.toString().padStart(2,'0')}:${sm.toString().padStart(2,'0')}–${eh.toString().padStart(2,'0')}:${em.toString().padStart(2,'0')}`;
          
          const totalWins = bestWindowFasts.filter(f => f.success).length;
          const rate = Math.round((totalWins / bestWindowFasts.length) * 100);
          
          return { label, rate, total: bestWindowFasts.length, avgMin };
        };

        // 1. Daten aufteilen in "Letzte 30 Tage" und "Historie davor"
        const cutoffDate = new Date();
        cutoffDate.setDate(cutoffDate.getDate() - 30);
        
        let recentFasts = allFasts.filter(e => new Date(e.start) >= cutoffDate);
        let historicFasts = allFasts.filter(e => new Date(e.start) < cutoffDate);

        // Fallback, falls die letzten 30 Tage zu wenig Daten haben
        if (recentFasts.length < 3) recentFasts = allFasts;
        
        const shortTerm = calculateWindow(recentFasts);
        const longTerm = historicFasts.length >= 3 ? calculateWindow(historicFasts) : null;

        // Falls Fallback aktiv war (also Historie = Aktuell), vergleichen wir nicht mit sich selbst
        if (shortTerm && longTerm && recentFasts.length === allFasts.length) {
            return { shortTerm, longTerm: null };
        }

        return { shortTerm, longTerm };
      })(),

      // Monatlicher Trend: Erfolgsquote der letzten 6 Monate
      monthlyTrend: (() => {
        const now = new Date();
        return Array.from({ length: 6 }, (_, i) => {
          const d = new Date(now.getFullYear(), now.getMonth() - i, 1);
          const start = new Date(d.getFullYear(), d.getMonth(), 1);
          const end = new Date(d.getFullYear(), d.getMonth() + 1, 0, 23, 59, 59);
          const monthFasts = allFasts.filter(e => new Date(e.end) >= start && new Date(e.end) <= end);
          const rate = monthFasts.length > 0 ? Math.round((monthFasts.filter(e => e.targetReached).length / monthFasts.length) * 100) : null;
          const label = d.toLocaleDateString(LOCALE, { month: 'short' });
          return { label, rate, count: monthFasts.length };
        }).reverse();
      })(),

      // Persönlicher Rekord mit Datum
      prDate: (() => {
        if (longestFastMs === 0) return null;
        const pr = successful.find(e => e.duration === longestFastMs);
        if (!pr) return null;
        return new Date(pr.end).toLocaleDateString(LOCALE, { day: '2-digit', month: '2-digit', year: '2-digit' });
      })(),
      longestStreakRange: (() => {
        if (successful.length === 0) return null;
        const sorted = [...successful].sort((a, b) => new Date(a.end) - new Date(b.end));
        let best = { start: sorted[0].end, end: sorted[0].end, len: 1 };
        let cur = { start: sorted[0].end, end: sorted[0].end, len: 1 };
        for (let i = 1; i < sorted.length; i++) {
          const prev = new Date(sorted[i - 1].end); const curr = new Date(sorted[i].end);
          const diff = Math.round((curr - prev) / 86400000);
          if (diff === 1) { cur.end = sorted[i].end; cur.len++; }
          else { cur = { start: sorted[i].end, end: sorted[i].end, len: 1 }; }
          if (cur.len > best.len) best = { ...cur };
        }
        const fmt = d => new Date(d).toLocaleDateString(LOCALE, { day: '2-digit', month: '2-digit' });
        return { len: best.len, label: `${fmt(best.start)} – ${fmt(best.end)}` };
      })(),

      // Aktuelle Monatsübersicht
      monthOverview: (() => {
        const now = new Date();
        const startOfMonth = new Date(now.getFullYear(), now.getMonth(), 1);
        const daysInMonth = new Date(now.getFullYear(), now.getMonth() + 1, 0).getDate();
        const daysSoFar = now.getDate();
        const successThisMonth = successful.filter(e => new Date(e.end) >= startOfMonth).length;
        const failThisMonth = fastingHistory.filter(e => e.type === 'fast' && !e.targetReached && !e.usedGrace && new Date(e.end) >= startOfMonth).length;
        const entriesThisMonth = fastingHistory.filter(e => new Date(e.end) >= startOfMonth);
        const firstEntryDate = entriesThisMonth.length > 0
          ? new Date(Math.min(...entriesThisMonth.map(e => new Date(e.end).getTime())))
          : now;
        const trackingStartDay = Math.max(firstEntryDate.getDate(), 1);
        const trackableDays = daysSoFar - trackingStartDay + 1;
        const tracked = successThisMonth + failThisMonth;
        return { success: successThisMonth, fail: failThisMonth, tracked, daysInMonth, daysSoFar: trackableDays };
      })(),

      // 4-Wochen-Trend (erfolgreiche Tage je Woche)
      weekTrend: (() => {
        const now = new Date();
        return Array.from({ length: 4 }, (_, i) => {
          const weekStart = new Date(now);
          weekStart.setDate(now.getDate() - now.getDay() + (now.getDay() === 0 ? -6 : 1) - i * 7);
          weekStart.setHours(0, 0, 0, 0);
          const weekEnd = new Date(weekStart); weekEnd.setDate(weekStart.getDate() + 7);
          const count = successful.filter(e => new Date(e.end) >= weekStart && new Date(e.end) < weekEnd).length;
          const label = i === 0 ? 'Diese W.' : i === 1 ? 'Vor 1W' : i === 2 ? 'Vor 2W' : 'Vor 3W';
          return { label, count };
        }).reverse();
      })(),

      // Github-Style Heatmap (Letzte 28 Tage)
      heatmap: (() => {
        const days = [];
        const now = new Date();
        for (let i = 27; i >= 0; i--) {
          const d = new Date(now);
          d.setDate(d.getDate() - i);
          const dStr = d.toLocaleDateString('sv-SE');
          
          // JETZT: Prüft auf Start ODER Ende, damit "Start-Tage" ohne Ende nicht grau werden!
          const entriesForDay = fastingHistory.filter(e => {
            return getLocalYYYYMMDD(new Date(e.start)) === dStr || 
                   getLocalYYYYMMDD(new Date(e.end)) === dStr;
          });

          let status = 'none';
          if (entriesForDay.length > 0) {
            // NEU: Wenn ein Urlaubseintrag für diesen Tag existiert, setze Status auf 'vacation' (Blau)
            if (entriesForDay.some(e => e.type === 'vacation')) {
              status = 'vacation';
            } else if (entriesForDay.some(e => e.type === 'joker')) {
              status = 'joker';
            } else if (entriesForDay.some(e => e.targetReached || e.usedGrace)) {
              status = 'success';
            } else {
              status = 'fail';
            }
          }
          days.push({ date: d, status });
        }
        return days;
      })(),
    };
  };

  // --- JOKER REDEEM: gemeinsamer Pfad für beide Dialog-Callbacks ---
  // Läuft bewusst durch checkStreakUpdate, damit Wochen-Joker-Reward + weeksClean korrekt greifen.
  // Nutzt funktionale Setter, um stale state zu vermeiden.
  const redeemJokerForCurrentEnd = (end, durationMs) => {
    // 1) Joker pure abziehen, Total mit den NEUEN Werten berechnen
    const { batches: nb, importSpent: ni, from: dedFrom } = deductOneJokerPure(jokerBatches, importedJokersSpent, streak, importedJokers, importedJokersDate);
    const newTotalAfterDeduct = calcTotalJokers(nb, importedJokers, importedJokersDate, ni, streak);
    appendJokerLog({ delta: -1, reason: dedFrom === 'import' ? 'spentImport' : 'spent' });
    setJokerBatches(nb);
    setImportedJokersSpent(ni);

    // 2) Streak via offizielle Pipeline aktualisieren (kann zusätzliche Joker via Wochenbonus geben)
    const update = checkStreakUpdate(end, streak, newTotalAfterDeduct, weeksClean, lastSuccessDate);
    if (update) {
      setStreak(update.streak);
      setJokers(update.jokers);
      setWeeksClean(update.weeksClean);
      setLastSuccessDate(update.lastSuccessDate);
      setLongestStreak(prev => Math.max(prev, update.streak));
      if (pendingComeback && update.streak >= 7) setPendingComeback(false);
    } else {
      // checkStreakUpdate liefert null wenn lsd === heute; trotzdem Joker-Total aktualisieren
      setJokers(newTotalAfterDeduct);
    }

    // 3) Personal Record
    if (durationMs > longestFastMs) setLongestFastMs(durationMs);

    // 4) Joker-Eintrag in History
    setFastingHistory(prev => [{
      id: nextId(),
      start: getJokerTimestamp(),
      end: getJokerTimestamp(),
      duration: 0,
      targetReached: true,
      type: 'joker'
    }, ...prev]);

    // 5) Essenstimer starten
    setIsEating(true);
    setEatingStartTime(new Date());

    Haptics.notificationAsync(Haptics.NotificationFeedbackType.Success).catch(() => {});
    const finalStreak = update ? update.streak : streak;
    Alert.alert(t("alertJokerUsedTitle"), t("alertJokerUsedStreak", { streak: finalStreak }));
  };

  // --- LOGIC: ADD HISTORY ---
 const addHistoryEntry = (start, end, existingId = null, skipJokerPrompt = false) => {
    const durationMs = end - start;
    const durationHours = durationMs / 3600000;
    const { reached: isTargetReached, nearMiss: isNearMiss } = classifyFast(durationMs, targetHours);

    // Beim Bearbeiten Gnadenfrist behalten, solange der Eintrag weiterhin knapp verfehlt
    const existingEntry = existingId ? fastingHistory.find(item => item.id === existingId) : null;
    const keepGrace = !!(existingEntry && existingEntry.usedGrace && isNearMiss);
    const newEntry = { id: existingId || nextId(), start, end, duration: durationMs, targetReached: isTargetReached, type: 'fast', usedGrace: keepGrace };

    let newHistory;
    if (existingId) newHistory = fastingHistory.map(item => item.id === existingId ? newEntry : item);
    else newHistory = [newEntry, ...fastingHistory].sort((a, b) => new Date(b.end) - new Date(a.end));
    setFastingHistory(newHistory);

    let newStreak = streak; let newJokers = jokers; let newWeeksClean = weeksClean;
    let newLastSuccessDate = lastSuccessDate; let newLastGraceDate = lastGraceDate;
    let newLongestStreak = longestStreak;
    let newLongestFastMs = longestFastMs;
    let newPendingComeback = pendingComeback;

    if (!existingId) {
      let successful = isTargetReached;
      const graceUsedThisWeek = lastGraceDate ? new Date(lastGraceDate) >= getStartOfWeek() : false;
      if (isNearMiss) {
        if (!graceUsedThisWeek) {
          // Gnadenfrist verfügbar – automatisch anwenden
          successful = true; newLastGraceDate = new Date().toISOString(); newEntry.usedGrace = true;
          Alert.alert(t("alertGraceTitle"), t("alertGraceMsg", { h: Math.floor(durationHours), m: Math.floor((durationHours % 1) * 60) }));
        } else {
          // Gnadenfrist diese Woche bereits genutzt → Joker anbieten
          // Limit-Check: aktive Joker-Einträge dieser Woche + ggf. vorgemerkter Joker
          const usedJokersThisWeek = fastingHistory.filter(e => e.type === 'joker' && new Date(e.start) >= getStartOfWeek()).length
            + (pendingJokerDate ? 1 : 0);
          if (jokers > 0 && usedJokersThisWeek < 3) {
            Alert.alert(
              t("alertNearMissJokerTitle"),
              t("alertNearMissJokerMsg", { h: Math.floor(durationHours), m: Math.floor((durationHours % 1) * 60) }),
              [
                { text: t("btnNoProblem"), style: "cancel" },
                { text: t("alertJokerRedeem"), onPress: () => redeemJokerForCurrentEnd(end, durationMs) },
              ]
            );
          } else {
            Alert.alert(t("alertNearMissTitle"), t("alertNearMissMsg", { h: Math.floor(durationHours), m: Math.floor((durationHours % 1) * 60) }));
          }
        }
      } else if (!successful) {
        if (skipJokerPrompt) {
          // Pre-Flight hat das bereits geklärt, zeige nur noch die Info
          Alert.alert(t("alertStreakEndedTitle"), t("alertStreakEndedMsg", { h: Math.floor(durationHours), target: targetHours }));
        } else {
          // Weit vom Ziel entfernt (z.B. bei manuellem Nachtrag) – Joker anbieten wenn vorhanden
          const usedJokersThisWeek = fastingHistory.filter(e => e.type === 'joker' && new Date(e.start) >= getStartOfWeek()).length + (pendingJokerDate ? 1 : 0);
          if (jokers > 0 && usedJokersThisWeek < 3) {
            Alert.alert(
              t("alertGoalNotReachedTitle"),
              t("alertGoalNotReachedMsg", { h: Math.floor(durationHours), m: Math.floor((durationHours % 1) * 60), target: targetHours }),
              [
                { text: t("btnNo"), style: "cancel" },
                { text: t("alertJokerRedeem"), onPress: () => redeemJokerForCurrentEnd(end, durationMs) },
              ]
            );
          } else {
            Alert.alert(t("alertPityTitle"), t("alertPityMsg", { h: Math.floor(durationHours), target: targetHours }));
          }
        }
      }

      if (successful) {
        // Haptic feedback on success
        Haptics.notificationAsync(Haptics.NotificationFeedbackType.Success).catch(() => {});

        // Bonus-Batches sammeln, die NACH dem regulären incrementStreak gemerged werden
        const extraBonusBatches = [];
        const bonusReasons = [];

        // Persönlicher Rekord → +1 Joker (nur wenn vorher schon ein Rekord existierte)
        const beatRecord = durationMs > longestFastMs && longestFastMs > 0;
        if (durationMs > longestFastMs) { newLongestFastMs = durationMs; setLongestFastMs(durationMs); }
        if (beatRecord) {
          extraBonusBatches.push({ id: nextId(), amount: 1, earnedDate: getLocalYYYYMMDD(new Date(end)), windowDays: getExpiryWindowDays(newStreak), reason: 'record' });
          bonusReasons.push(t("bonusRecord", { duration: formatHoursMinutes(durationMs) }));
        }

        // Kalenderwochen-Bonus (Überstunden) auf abgeschlossene Vorwoche
        const weekBonus = computeCalendarWeekBonusBatches(newHistory, newStreak);
        if (weekBonus.batches.length > 0) {
          extraBonusBatches.push(...weekBonus.batches);
          bonusReasons.push(...weekBonus.reasons);
        }
        if (weekBonus.weekKey) setLastBonusWeek(weekBonus.weekKey);

        const update = checkStreakUpdate(end, newStreak, newJokers, newWeeksClean, newLastSuccessDate);
        if (update) {
          newStreak = update.streak; newJokers = update.jokers; newWeeksClean = update.weeksClean; newLastSuccessDate = update.lastSuccessDate;
          setStreak(newStreak); setWeeksClean(newWeeksClean); setLastSuccessDate(newLastSuccessDate);
          if (newStreak > longestStreak) { newLongestStreak = newStreak; setLongestStreak(prev => Math.max(prev, newStreak)); }
          if (newPendingComeback && newStreak >= 7) { newPendingComeback = false; setPendingComeback(false); }
        }

        // Extra-Boni NACH incrementStreak funktional mergen (verhindert Überschreiben durch parallele setJokerBatches)
        if (extraBonusBatches.length > 0) {
          appendJokerLog(extraBonusBatches.map(b => ({ delta: b.amount, reason: b.reason })));
          setJokerBatches(prev => {
            const merged = [...prev, ...extraBonusBatches];
            setJokers(calcTotalJokers(merged, importedJokers, importedJokersDate, importedJokersSpent, newStreak));
            return merged;
          });
          setTimeout(() => Alert.alert(t("bonusTitle"), bonusReasons.join('\n')), 500);
        } else if (update) {
          setJokers(newJokers);
        }

        // Essenstimer auf Basis der Endzeit setzen (wie bei normalem endFast),
        // aber nur wenn der Eintrag für heute ist und kein Fasten gerade läuft
        const entryDateStr = getLocalYYYYMMDD(new Date(end));
        if (entryDateStr === getTodayString() && !isFasting) {
          setIsEating(true);
          setEatingStartTime(new Date(end));
        }
      }
      setLastGraceDate(newLastGraceDate);
    } else if (existingId) {
      // Edit-Pfad: Streak komplett aus History neu berechnen (Punkt 9).
      // Verhindert künstliches Halten des Streaks durch nachträgliche Kürzung erfolgreicher Einträge.
      recomputeStreakFromHistory(newHistory, fastingHistory);
      // Rekord nachziehen (ohne Bonus – der wird nur beim Abschluss vergeben)
      if (durationMs > longestFastMs) setLongestFastMs(durationMs);
      // Laufende Timer live nachziehen, falls der Edit sie betrifft
      syncRunningTimersWithHistory(newHistory, newEntry);
    }
  };

  // --- LAUFENDE TIMER MIT HISTORY-EDIT SYNCHRONISIEREN ---
  // Wenn ein bearbeiteter Eintrag den aktuell laufenden Zustand betrifft
  // (laufendes Fasten oder laufende Essenszeit), werden die Timer sofort angepasst.
  const syncRunningTimersWithHistory = (history, editedEntry) => {
    const now = new Date();
    const editStart = new Date(editedEntry.start);
    const editEnd = new Date(editedEntry.end);

    // Fall A: Laufendes Fasten – der Eintrag überlappt den aktuellen Fastenbeginn
    // (z.B. Start wurde korrigiert). Der Timer muss ab dem neuen Ende des Eintrags laufen.
    if (isFasting && startTime) {
      const curStart = new Date(startTime);
      // Der bearbeitete Eintrag endet nach dem bisherigen Fastenstart → Fastenstart nachziehen
      if (editEnd > curStart && editEnd <= now) {
        setStartTime(editEnd);
        setElapsed(now - editEnd);
        return;
      }
    }

    // Fall B: Laufende Essenszeit – Essensbeginn = Ende des letzten Fastens.
    // Wenn genau dieser Eintrag bearbeitet wurde, Essensstart nachziehen.
    if (isEating && eatingStartTime) {
      const latestFast = [...history]
        .filter(e => e.type === 'fast')
        .sort((a, b) => new Date(b.end) - new Date(a.end))[0];
      if (latestFast && latestFast.id === editedEntry.id) {
        const newEatStart = new Date(latestFast.end);
        if (newEatStart <= now) {
          setEatingStartTime(newEatStart);
          setEatingElapsed(now - newEatStart);
        }
      }
    }
  };

  // --- STREAK NEU BERECHNEN AUS HISTORY (für Edit/Delete-Pfad) ---
  // WICHTIG: Die History enthält nur Einträge seit Beginn der Nutzung von FastenTracker.
  // Ein importierter Streak (aus einer anderen App) ist nicht in der History abgebildet.
  // Deshalb darf recompute den aktuellen streak NUR dann senken, wenn in der
  // jüngsten Vergangenheit (letzte 30 Tage) eine echte Lücke erkennbar ist.
  // Für ältere Edits wird der streak-State nicht angefasst — nur lastSuccessDate.
  // Zählt den aktuellen Lauf rückwärts ab dem letzten Erfolgstag (toleriert 1-Tages-Lücken wegen Fastentag-Verschiebung).
  const computeHistoryRun = (history) => {
    const successDays = new Set();
    (history || []).forEach(e => {
      const isSuccess = (e.type === 'joker') || (e.type === 'vacation') || (e.type === 'fast' && (e.targetReached || e.usedGrace));
      if (isSuccess) successDays.add(getLocalYYYYMMDD(new Date(e.end)));
    });
    if (successDays.size === 0) return null;
    const sortedDays = [...successDays].sort();
    const lastDay = sortedDays[sortedDays.length - 1];
    let count = 1;
    let cursor = new Date(lastDay);
    for (let i = sortedDays.length - 2; i >= 0; i--) {
      const prev = new Date(sortedDays[i]);
      const gap = daysBetween(cursor, prev);
      if (gap === 1) { count++; cursor = prev; }
      else if (gap === 2) { count += 2; cursor = prev; }
      else break;
    }
    return { lastDay, count };
  };

  // Streak nach Edit/Delete nachziehen. Der importierte Streak steckt nicht in der History,
  // deshalb wird nur die DIFFERENZ zwischen altem und neuem History-Lauf auf den Streak angewendet
  // (heutigen Erfolg gelöscht/entwertet → Streak −1; ergänzt → +1). Ältere Lücken bleiben unberührt.
  const recomputeStreakFromHistory = (history, oldHistory = fastingHistory) => {
    const run = computeHistoryRun(history);
    if (!run) return; // Nichts tun — History kann unvollständig sein

    // lastSuccessDate immer an die History angleichen (steuert u. a. die Flamme auf dem Home-Tab)
    setLastSuccessDate(run.lastDay);

    const today = new Date(); today.setHours(0,0,0,0);
    if (daysBetween(today, new Date(run.lastDay)) > 2) return; // echter Bruch → Streak-State nicht anfassen

    const oldRun = computeHistoryRun(oldHistory);
    const oldIsCurrent = oldRun && daysBetween(today, new Date(oldRun.lastDay)) <= 2;
    if (oldIsCurrent) {
      const delta = run.count - oldRun.count;
      if (delta !== 0) setStreak(prev => Math.max(0, prev + delta));
      if (delta > 0) setLongestStreak(prev => Math.max(prev, streak + delta));
    } else {
      setStreak(prev => Math.max(prev, run.count));
      setLongestStreak(prev => Math.max(prev, run.count));
    }
  };

  const checkStreakUpdate = (dateObj, s, j, w, lsd) => {
    const entryDateStr = getLocalYYYYMMDD(dateObj);
    if (!lsd) {
      if (s > 0) return incrementStreak(entryDateStr, s, j, w, false);
      return { streak: 1, jokers: j, weeksClean: 0, lastSuccessDate: entryDateStr };
    }
    if (entryDateStr === lsd) return null;
    const d1 = new Date(entryDateStr); const d2 = new Date(lsd);
    const diffDays = Math.abs(daysBetween(d1, d2));
    let isBridged = false;
    if (isVacationActive()) isBridged = true;
    if (vacationEndDate) {
      const vEnd = new Date(vacationEndDate);
      if (d2 <= vEnd && daysBetween(d1, vEnd) <= 1) isBridged = true;
    }
    // diffDays === 1: normal consecutive day (not vacation)
    // isBridged with diffDays > 1: vacation bridge → fromVacation = true
    if (diffDays === 1) return incrementStreak(entryDateStr, s, j, w, false);
    if (isBridged) return incrementStreak(entryDateStr, s, j, w, true);
    if (d1 > d2) {
      if (s > 0) { setPendingComeback(true); }
      return { streak: 1, jokers: j, weeksClean: 0, lastSuccessDate: entryDateStr };
    }
    return null;
  };

  // --- 7-TAGE-LAUF OHNE JOKER (ersetzt die Perfekte Woche) ---
  // Wird bei jedem Aufruf komplett aus der History abgeleitet (kein eigener Zähler → kein Drift bei Bearbeitungen).
  // Zählt rückwärts ab heute die erfolgreichen Fastentage (Ziel erreicht, ohne Gnadenfrist) bis zum ersten Bruch:
  //   · Joker oder Gnadenfrist an einem Tag → Lauf endet
  //   · Tag ohne Erfolg (kein/zu kurzes Fasten) → Lauf endet
  //   · Urlaubstag → pausiert (zählt nicht, bricht nicht)
  //   · heute ohne Eintrag → wird übersprungen (Tag läuft noch)
  // Gezählt wird nur NACH dem Marker (letzter belohnter Tag) → jeder Tag kann nur einmal zu einem Bonus beitragen.
  const computeCleanRunDays = (history, marker) => {
    const byDay = {};
    for (const e of history) {
      const key = getLocalYYYYMMDD(new Date(e.end));
      const d = byDay[key] || (byDay[key] = { joker: false, grace: false, success: false, vacation: false });
      if (e.type === 'joker') d.joker = true;
      else if (e.type === 'vacation') d.vacation = true;
      else if (e.type === 'fast') {
        if (e.usedGrace) d.grace = true;
        else if (e.targetReached) d.success = true;
      }
    }
    const days = [];
    const cursor = new Date(); cursor.setHours(12, 0, 0, 0);
    const todayKey = getLocalYYYYMMDD(cursor);
    for (let i = 0; i < 400; i++) {
      const key = getLocalYYYYMMDD(cursor);
      if (marker && key <= marker) break;
      const d = byDay[key];
      if (!d) {
        if (key === todayKey) { cursor.setDate(cursor.getDate() - 1); continue; }
        break;
      }
      if (d.joker || d.grace) break;
      if (d.success) days.unshift(key);
      else if (!d.vacation) break;
      cursor.setDate(cursor.getDate() - 1);
    }
    return days; // aufsteigend sortiert
  };

  // Bonus vergeben, sobald 7 saubere Tage nach dem Marker beisammen sind.
  useEffect(() => {
    if (!isLoaded) return;
    if (cleanRunMarker === undefined) {
      // Einführung: kein rückwirkender Bonus für bereits laufende Läufe, angefangener Fortschritt bleibt erhalten
      const days = computeCleanRunDays(fastingHistory, null);
      const full = Math.floor(days.length / 7) * 7;
      setCleanRunMarker(full > 0 ? days[full - 1] : '');
      return;
    }
    const days = computeCleanRunDays(fastingHistory, cleanRunMarker || null);
    if (days.length < 7) return;
    const blocks = Math.floor(days.length / 7);
    const newMarker = days[blocks * 7 - 1];
    const windowDays = getExpiryWindowDays(streak);
    const newBatches = Array.from({ length: blocks }, () => ({ id: nextId(), amount: 1, earnedDate: newMarker, windowDays, reason: 'cleanRun' }));
    setCleanRunMarker(newMarker);
    appendJokerLog(newBatches.map(() => ({ delta: 1, reason: 'cleanRun' })));
    setJokerBatches(prev => {
      const merged = [...prev, ...newBatches];
      setJokers(calcTotalJokers(merged, importedJokers, importedJokersDate, importedJokersSpent, streak));
      return merged;
    });
    Haptics.notificationAsync(Haptics.NotificationFeedbackType.Success).catch(() => {});
    setTimeout(() => Alert.alert(t("bonusTitle"), t("bonusCleanRun", { count: blocks })), 900);
  }, [fastingHistory, isLoaded, cleanRunMarker]);

  // Berechnet Wochen-Boni für die zuletzt abgeschlossene Kalenderwoche (Mo–So), ohne State zu setzen.
  // Gibt { batches, reasons, weekKey } zurück. weekKey ist null wenn die Woche schon bewertet wurde.
  const computeCalendarWeekBonusBatches = (history, streakForWindow) => {
    const thisMonday = getStartOfWeek(new Date());
    const prevMonday = new Date(thisMonday); prevMonday.setDate(prevMonday.getDate() - 7);
    const weekKey = getLocalYYYYMMDD(prevMonday);
    if (lastBonusWeek === weekKey) return { batches: [], reasons: [], weekKey: null };

    const weekEnd = new Date(thisMonday);
    const fastsInWeek = history.filter(e => e.type === 'fast' &&
      new Date(e.end) >= prevMonday && new Date(e.end) < weekEnd);
    const jokersInWeek = history.filter(e => e.type === 'joker' &&
      new Date(e.start) >= prevMonday && new Date(e.start) < weekEnd);

    if (fastsInWeek.length === 0) return { batches: [], reasons: [], weekKey };

    const batches = [];
    const reasons = [];
    const windowDays = getExpiryWindowDays(streakForWindow);
    const dateStr = getLocalYYYYMMDD(prevMonday);

    // Überstunden-Bonus: ≥6 Fasten UND Schnitt ≥ Ziel+1h
    // Schwelle skaliert mit der tatsächlichen Anzahl der Fasten (vorher fix ×7 → mit 6 Fasten unerreichbar)
    const totalHrs = fastsInWeek.reduce((s, e) => s + e.duration / 3600000, 0);
    const requiredHrs = fastsInWeek.length * (targetHours + 1);
    if (fastsInWeek.length >= 6 && totalHrs >= requiredHrs) {
      batches.push({ id: nextId(), amount: 3, earnedDate: dateStr, windowDays, reason: 'overtime' });
      reasons.push(t("bonusOvertime"));
    }

    // (Perfekte Woche entfernt – ersetzt durch rollierenden 7-Tage-Lauf ohne Joker, siehe computeCleanRunDays)

    return { batches, reasons, weekKey };
  };

  const incrementStreak = (dateStr, s, j, w, fromVacation = false) => {
    const newStreak = s + 1;
    let newBatches = [...jokerBatches];
    // weeksClean only counts real fasting weeks, not vacation bridges
    const newFastedWeeks = fromVacation ? w : w + 1;

    // Basis-Reward: +1 Joker pro 7 gefastete Tage (konsistent)
    if (!fromVacation && newFastedWeeks > 0 && newFastedWeeks % 7 === 0) {
      const windowDays = getExpiryWindowDays(newStreak);
      const weekNum = newFastedWeeks / 7;
      newBatches.push({ id: nextId(), amount: 1, earnedDate: dateStr, windowDays, reason: 'base' });
      appendJokerLog({ delta: 1, reason: 'base' });
      Haptics.notificationAsync(Haptics.NotificationFeedbackType.Success).catch(() => {});
      Alert.alert(t("jokerEarnedTitle"), t("jokerEarnedBase", { weeks: weekNum }));
    }

    // Durchhalte-Bonus: +2 alle 90 gefastete Tage (echter Meilenstein, unabhängig vom Wochen-Reward)
    if (!fromVacation && newFastedWeeks > 0 && newFastedWeeks % 90 === 0) {
      const windowDays = getExpiryWindowDays(newStreak);
      newBatches.push({ id: nextId(), amount: 2, earnedDate: dateStr, windowDays, reason: 'persistence' });
      appendJokerLog({ delta: 2, reason: 'persistence' });
      Haptics.notificationAsync(Haptics.NotificationFeedbackType.Success).catch(() => {});
      Alert.alert(t("jokerEarnedTitle"), t("jokerPersistence90", { days: newFastedWeeks }));
    }

    // Yearly bonus: on anniversary of first fasting entry
    const firstFast = [...fastingHistory].filter(e => e.type === 'fast').sort((a, b) => new Date(a.start) - new Date(b.start))[0];
    if (firstFast) {
      const first = new Date(firstFast.start);
      const today = new Date(dateStr);
      // Schaltjahr-Sonderfall: Erststart am 29.02. → in Nicht-Schaltjahren am 01.03. feiern
      const isLeapDayOrigin = first.getMonth() === 1 && first.getDate() === 29;
      const isLeapYear = (y) => (y % 4 === 0 && y % 100 !== 0) || y % 400 === 0;
      let annivMonth = first.getMonth();
      let annivDay = first.getDate();
      if (isLeapDayOrigin && !isLeapYear(today.getFullYear())) { annivMonth = 2; annivDay = 1; }
      const isAnniversary = today.getMonth() === annivMonth &&
        today.getDate() === annivDay &&
        today.getFullYear() > first.getFullYear();
      // Dedup: nur einmal pro Jahr (Marker = Jahr des zuletzt vergebenen Jahrestags)
      const alreadyAwarded = lastAnniversaryYear === today.getFullYear() || anniversaryLock.current === today.getFullYear();
      if (isAnniversary && !alreadyAwarded) {
        anniversaryLock.current = today.getFullYear();
        const years = today.getFullYear() - first.getFullYear();
        const windowDays = getExpiryWindowDays(newStreak);
        newBatches.push({ id: nextId(), amount: 10, earnedDate: dateStr, windowDays, reason: 'anniversary' });
        appendJokerLog({ delta: 10, reason: 'anniversary' });
        setLastAnniversaryYear(today.getFullYear());
        Alert.alert(t("annualBonusTitle"), t("annualBonusMsg", { years, yearWord: years > 1 ? t("yearPlural") : t("yearSingular") }));
      }
    }

    setJokerBatches(newBatches);
    const newTotal = calcTotalJokers(newBatches, importedJokers, importedJokersDate, importedJokersSpent, newStreak);
    return { streak: newStreak, jokers: newTotal, weeksClean: newFastedWeeks, lastSuccessDate: dateStr };
  };

  // --- ACTIONS ---
  const handleStartFastPress = () => {
    if (isVacationActive()) {
      Alert.alert(
        t("alertVacationAbortTitle"),
        t("alertVacationFasting"),
        [
          { text: t("btnKeepVacation"), style: "cancel" },
          { text: t("btnEndVacationFast"), style: "destructive", onPress: () => {
              const now = new Date();
              setVacationMode(false);
              const vStart = new Date(vacationStartDate);
              let diffDays = Math.ceil((now - vStart) / 86400000);
              
              if (diffDays <= 0) {
                setVacationsUsedThisYear(vacationsUsedThisYear.filter(v => (typeof v === 'string' ? v : v.start) !== vacationStartDate));
              } else {
                const updatedVacations = vacationsUsedThisYear.map(v => {
                  const vStartStr = typeof v === 'string' ? v : v.start;
                  if (vStartStr === vacationStartDate) return { start: vStartStr, days: diffDays };
                  return v;
                });
                setVacationsUsedThisYear(updatedVacations);
              }
              startFast();
          }}
        ]
      );
    } else {
      startFast();
    }
  };

  const startFast = () => {
    setIsEating(false); setEatingStartTime(null);
    setStartTime(new Date()); setIsFasting(true);
  };

  const endFast = (endDate = new Date(), skipJokerPrompt = false) => {
    if (!startTime) return;
    addHistoryEntry(startTime, endDate, null, skipJokerPrompt);
    setIsFasting(false); setStartTime(null); setElapsed(0);
    // Auto-start eating timer
    setIsEating(true); setEatingStartTime(new Date());
  };

  const endEating = () => {
    setIsEating(false); setEatingStartTime(null); setEatingElapsed(0);
  };

  const confirmEndFast = () => {
    if (!startTime) return;
    const end = new Date();
    const currentDurationMs = end - new Date(startTime);
    const currentDurationHours = currentDurationMs / 3600000;
    const { reached: isTargetReached, nearMiss: isNearMiss } = classifyFast(currentDurationMs, targetHours);
    const graceUsedThisWeek = lastGraceDate ? new Date(lastGraceDate) >= getStartOfWeek() : false;

    const isSuccess = isTargetReached || (isNearMiss && !graceUsedThisWeek);

    if (isSuccess) {
      Alert.alert(t("alertEndFastTitle"), t("alertEndFastMsg"), [
        { text: t("btnContinueFasting"), style: "cancel" },
        { text: t("btnEnd"), style: "destructive", onPress: () => endFast(end, false) }
      ]);
    } else {
      // PRE-FLIGHT CHECK für Abbruch
      const usedJokersThisWeek = fastingHistory.filter(e => e.type === 'joker' && new Date(e.end) >= getStartOfWeek()).length + (pendingJokerDate ? 1 : 0);
      
      if (jokers > 0 && usedJokersThisWeek < 3) {
        Alert.alert(
          t("alertTooEarlyTitle"),
          t("alertTooEarlyJokerMsg"),
          [
            { text: t("btnContinueFasting"), style: "cancel" },
            { text: t("btnResetStreak"), style: "destructive", onPress: () => endFast(end, true) },
            { text: t("alertJokerRedeemPrefix"), onPress: () => {
                setIsFasting(false); setStartTime(null); setElapsed(0);
                redeemJokerForCurrentEnd(end, currentDurationMs);
            }}
          ]
        );
      } else {
        Alert.alert(
          t("alertTooEarlyTitle"),
          t("alertTooEarlyNoJokerMsg"),
          [
            { text: t("btnContinueFasting"), style: "cancel" },
            { text: t("btnCancelReset"), style: "destructive", onPress: () => endFast(end, true) }
          ]
        );
      }
    }
  };

  const confirmEndEat = () => Alert.alert(t("alertEndEatingTitle"), t("alertEndEatingMsg"), [
    { text: t("btnKeepEating"), style: "cancel" },
    { text: t("btnEndAndFast"), style: "destructive", onPress: () => { endEating(); startFast(); } }
  ]);

  const confirmUseJoker = () => {
    if (jokers <= 0) return Alert.alert(t("alertNoJokersTitle"), t("alertNoJokersMsg"));
    const usedThisWeek = fastingHistory.filter(e => e.type === 'joker' && new Date(e.end) >= getStartOfWeek()).length
      + (pendingJokerDate ? 1 : 0);
    if (usedThisWeek >= 3) return Alert.alert(t("alertLimitReachedTitle"), t("alertLimitReachedMsg"));

    const todaySuccess = lastSuccessDate === getTodayString();

    if (todaySuccess) {
      // HEUTE IST SICHER → Nachfragen, ob für morgen vorgemerkt werden soll
      Alert.alert(
        t("jokerQueueTitle"),
        t("jokerQueueTomorrowMsg"),
        [
          { text: t("btnCancel"), style: "cancel" },
          { text: t("btnYes"), onPress: () => {
              const tomorrow = new Date(); tomorrow.setDate(tomorrow.getDate() + 1);
              const tomorrowStr = tomorrow.toLocaleDateString('sv-SE');
              
              if (isFasting) { setIsFasting(false); setStartTime(null); setElapsed(0); }
              setIsEating(false); setEatingStartTime(null);
              setPendingJokerDate(tomorrowStr);
              
              Alert.alert(t("alertQueuedTitle"), t("alertQueuedMsg"));
          }}
        ]
      );
    } else {
      // HEUTE IST UNSICHER → Nachfragen, ob für heute eingesetzt werden soll
      Alert.alert(
        t("alertUseJokerTitle"),
        isFasting 
          ? t("alertUseJokerFasting")
          : t("alertUseJokerIdle"),
        [
          { text: t("btnCancel"), style: "cancel" },
          { text: t("alertJokerUse"), onPress: () => applyJokerForToday() }
        ]
      );
    }
  };

  const applyJokerForToday = () => {
    if (isFasting) { setIsFasting(false); setStartTime(null); setElapsed(0); }
    setIsEating(false); setEatingStartTime(null); // Essenstimer wird durch Joker zurückgesetzt (kann manuell neu gestartet werden)

    const timestamp = getJokerTimestamp();
    const { batches: nb, importSpent: ni, from: dedFrom } = deductOneJokerPure(jokerBatches, importedJokersSpent, streak, importedJokers, importedJokersDate);
    const newTotalAfterDeduct = calcTotalJokers(nb, importedJokers, importedJokersDate, ni, streak);
    appendJokerLog({ delta: -1, reason: dedFrom === 'import' ? 'spentImport' : 'spent' });
    setJokerBatches(nb);
    setImportedJokersSpent(ni);
    
    const update = checkStreakUpdate(timestamp, streak, newTotalAfterDeduct, weeksClean, lastSuccessDate);
    if (update) {
      setStreak(update.streak); setJokers(update.jokers); setWeeksClean(update.weeksClean); setLastSuccessDate(update.lastSuccessDate);
      setLongestStreak(prev => Math.max(prev, update.streak));
      if (pendingComeback && update.streak >= 7) setPendingComeback(false);
    } else {
      setJokers(newTotalAfterDeduct);
    }
    
    setFastingHistory([{ id: nextId(), start: timestamp, end: timestamp, duration: 0, targetReached: true, type: 'joker' }, ...fastingHistory]);
    Haptics.notificationAsync(Haptics.NotificationFeedbackType.Success).catch(() => {});
    Alert.alert(t("alertJokerUsedTitle"), t("alertJokerUsedToday", { streak: update ? update.streak : streak }));
  };

  // Urlaub ist nur aktiv wenn vacationMode gesetzt UND das Startdatum erreicht ist
  // Liegt ein Zeitpunkt innerhalb des Urlaubszeitraums (Start-Tag 00:00 bis End-Tag 23:59)?
  const isInVacationWindow = (date) => {
    if (!vacationMode || !vacationStartDate) return false;
    const s0 = new Date(vacationStartDate); s0.setHours(0, 0, 0, 0);
    const d = new Date(date);
    if (d < s0) return false;
    if (vacationEndDate) {
      const e = new Date(vacationEndDate); e.setHours(23, 59, 59, 999);
      if (d > e) return false;
    }
    return true;
  };

  const isVacationActive = (refDate = new Date()) => {
    if (!vacationMode) return false;
    if (!vacationStartDate) return false;
    const start = new Date(vacationStartDate);
    start.setHours(0, 0, 0, 0);
    const ref = new Date(refDate);
    ref.setHours(0, 0, 0, 0);
    return ref >= start;
  };

  const handleVacationPress = () => {
    const now = new Date();
    if (vacationMode) {
      setVacationMode(false);
      const vStart = new Date(vacationStartDate);
      
      if (now < vStart) {
        // Fall 1: Urlaub lag komplett in der Zukunft und wurde vorher storniert
        setVacationsUsedThisYear(vacationsUsedThisYear.filter(v => (typeof v === 'string' ? v : v.start) !== vacationStartDate));
        Alert.alert(t("alertCanceledTitle"), t("alertCanceledMsg"));
      } else {
        // Fall 2: Urlaub war bereits aktiv, wir berechnen die tatsächliche Dauer
        let diffDays = Math.ceil((now - vStart) / 86400000);
        
        if (diffDays <= 0) {
          // Am selben Tag gestartet und wieder abgebrochen
          setVacationsUsedThisYear(vacationsUsedThisYear.filter(v => (typeof v === 'string' ? v : v.start) !== vacationStartDate));
          Alert.alert(t("alertAbortTitle"), t("alertAbortMsg"));
        } else {
          // Vorzeitig (oder pünktlich) beendet: Passe die verbrauchten Tage im Array an
          const updatedVacations = vacationsUsedThisYear.map(v => {
            const vStartStr = typeof v === 'string' ? v : v.start;
            if (vStartStr === vacationStartDate) {
              return { start: vStartStr, days: diffDays }; // Überschreibt die ursprünglich geplanten Tage
            }
            return v;
          });
          setVacationsUsedThisYear(updatedVacations);
          Alert.alert(t("alertWelcomeBackTitle"), t("alertWelcomeBackMsg", { days: diffDays }));
        }
      }
    } else {
      const used = vacationsUsedThisYear.filter(v => new Date(typeof v === 'string' ? v : v.start).getFullYear() === now.getFullYear()).length;
      if (used >= 5) { Alert.alert(t("alertLimitTitle"), t("alertVacationYearLimit")); return; }
      setTempVacationStart(new Date()); const end = new Date(); end.setDate(end.getDate() + 7); setTempVacationEnd(end);
      setShowVacationModal(true);
    }
  };

  const confirmVacationStart = async () => {
    if (tempVacationEnd <= tempVacationStart) return Alert.alert(t("alertErrorTitle"), t("alertVacationEndAfterStart"));
    const thisDays = Math.ceil((tempVacationEnd - tempVacationStart) / 86400000);
    if (thisDays < 3) return Alert.alert(t("alertLimitTitle"), t("alertVacationMinSingle"));
    if (thisDays > 21) return Alert.alert(t("alertLimitTitle"), t("alertVacationMaxSingle"));
    const now = new Date();
    const usedDaysThisYear = vacationsUsedThisYear
      .filter(v => new Date(typeof v === 'string' ? v : v.start).getFullYear() === now.getFullYear())
      .reduce((sum, v) => sum + (typeof v === 'object' && v.days ? v.days : 7), 0);
    if (usedDaysThisYear + thisDays > 42) return Alert.alert(t("alertLimitTitle"), t("alertVacationDaysLeft", { days: 42 - usedDaysThisYear }));
    const startStr = tempVacationStart.toISOString(); const endStr = tempVacationEnd.toISOString();
    setVacationMode(true); setVacationStartDate(startStr); setVacationEndDate(endStr);
    setVacationsUsedThisYear([...vacationsUsedThisYear, { start: startStr, days: thisDays }]);
    setShowVacationModal(false);
    const startDate = new Date(startStr); startDate.setHours(0,0,0,0);
    const todayDate = new Date(); todayDate.setHours(0,0,0,0);
    const isNow = startDate <= todayDate;
    Alert.alert(
      isNow ? t("vacationStartedTitle") : t("vacationPlannedTitle"),
      isNow
        ? t("vacationProtectedUntil", { date: formatDate(tempVacationEnd) })
        : t("vacationPlannedFromTo", { start: formatDate(tempVacationStart), end: formatDate(tempVacationEnd) })
    );
    if (!(isExpoGo && Platform.OS === 'android')) {
      const secondsUntil = Math.floor((tempVacationEnd.getTime() - Date.now()) / 1000);
      if (secondsUntil > 0) {
        await Notifications.scheduleNotificationAsync({
          content: makeNotifContent(t("notifVacationEndTitle"), t("notifVacationEndBody")),
          trigger: { type: Notifications.SchedulableTriggerInputTypes.TIME_INTERVAL, seconds: secondsUntil, repeats: false },
        });
      }
    }
  };

  const confirmMigration = (fromSettings = false) => {
    // Fastenbeginn = heute minus übernommener Streak
    if (!fastingOriginDate || !fromSettings) { const o = new Date(); o.setDate(o.getDate() - (streak || 0)); setFastingOriginDate(getLocalYYYYMMDD(o)); }
    if (!fromSettings) { setMigrationDone(true); setShowMigrationModal(false); }
    else Alert.alert(t("alertLockTitle"), t("alertLockMsg"), [{ text: t("btnCancel") }, { text: t("btnYes"), onPress: () => setMigrationDone(true) }]);
  };
  const skipMigration = () => { setFastingOriginDate(getLocalYYYYMMDD(new Date())); setShowMigrationModal(false); };
  const finishOnboarding = () => { setShowOnboardingModal(false); setTimeout(() => setShowMigrationModal(true), 400); };
  const saveStartTime = () => { setStartTime(tempStartTime); setIsEditingStart(false); };
  const openAddModal = () => { setModalMode('add'); const n = new Date(); setManualEnd(n); setManualStart(new Date(n.getTime() - 7200000)); setShowModal(true); };
  const openEditModal = (e) => { setModalMode('edit'); setEditingId(e.id); setManualStart(new Date(e.start)); setManualEnd(new Date(e.end)); setShowModal(true); };
  const saveModal = () => { if (manualEnd <= manualStart) return Alert.alert(t("alertErrorTitle"), t("alertTimeCheckMsg")); addHistoryEntry(manualStart, manualEnd, modalMode === 'edit' ? editingId : null); setShowModal(false); };
  const deleteItem = (id) => {
    const entry = fastingHistory.find(x => x.id === id);
    const isJoker = entry?.type === 'joker';
    const confirmMsg = isJoker
      ? t("deleteJokerEntryMsg")
      : t("deleteEntryMsg");
    Alert.alert(t("alertDeleteTitle"), confirmMsg, [
      { text: t("btnNo") },
      { text: t("btnYes"), onPress: () => {
        const newHistory = fastingHistory.filter(x => x.id !== id);
        setFastingHistory(newHistory);
        recomputeStreakFromHistory(newHistory, fastingHistory);
        // Laufende Essenszeit nachziehen, falls der gelöschte Eintrag sie definiert hat
        if (isEating && eatingStartTime && entry && entry.type === 'fast') {
          const deletedEnd = new Date(entry.end).getTime();
          if (Math.abs(deletedEnd - new Date(eatingStartTime).getTime()) < 60000) {
            const latestFast = [...newHistory]
              .filter(e => e.type === 'fast')
              .sort((a, b) => new Date(b.end) - new Date(a.end))[0];
            if (latestFast) {
              const newEatStart = new Date(latestFast.end);
              setEatingStartTime(newEatStart);
              setEatingElapsed(Math.max(0, new Date() - newEatStart));
            } else {
              // Kein Fasten mehr in der History → Essenstimer beenden
              setIsEating(false); setEatingStartTime(null); setEatingElapsed(0);
            }
          }
        }
        if (isJoker) {
          const refundBatch = { id: nextId(), amount: 1, earnedDate: getLocalYYYYMMDD(new Date()), windowDays: null, reason: 'refund' };
          const newBatches = [...jokerBatches, refundBatch];
          setJokerBatches(newBatches);
          appendJokerLog({ delta: 1, reason: 'refund' });
          setJokers(calcTotalJokers(newBatches, importedJokers, importedJokersDate, importedJokersSpent, streak));
        }
      }}
    ]);
  };
  const openSettingsTimePicker = (target) => { setSettingsTimeTarget(target); setTempSettingsTime(new Date(target === 'start' ? windowStart : windowEnd)); setShowSettingsTimePicker(true); };
  const saveSettingsTime = () => { if (settingsTimeTarget === 'start') setWindowStart(tempSettingsTime.getTime()); else setWindowEnd(tempSettingsTime.getTime()); setShowSettingsTimePicker(false); };

  const toggleSection = async (key) => {
    const next = { ...collapsed, [key]: !collapsed[key] };
    // Beim Zuklappen des Joker-Verlaufs den Chart-Scroll-Guard zurücksetzen,
    // damit er beim nächsten Öffnen wieder auf "heute" startet.
    if (key === 'jokerLog' && next.jokerLog) { jokerChartScrolled.current = false; setSelectedJokerBar(null); }
    setCollapsed(next);
    try { await AsyncStorage.setItem('collapsedSections', JSON.stringify(next)); } catch (e) {}
  };

  // --- RENDER VARS ---
  const eatingTargetMs = (24 - targetHours) * 3600000;
  const fastingProgress = Math.min((elapsed / (targetHours * 3600000)) * 100, 100);
  const eatingProgress = Math.min((eatingElapsed / eatingTargetMs) * 100, 100);
  const radius = 107;
  const circumference = 2 * Math.PI * radius;


  const vacActive = isVacationActive();

  // Urlaub beginnt, während Fasten/Essenszeit noch läuft → Timer ohne History-Eintrag schließen.
  // Die Urlaubstage sind über den Vacation-Sync abgedeckt, ein Eintrag würde nur doppelt zählen.
  useEffect(() => {
    if (!isLoaded || !vacActive) return;
    if (isFasting || isEating) {
      setIsFasting(false); setStartTime(null); setElapsed(0);
      setIsEating(false); setEatingStartTime(null); setEatingElapsed(0);
    }
  }, [vacActive, isLoaded, isFasting, isEating]);

  // Uhrzeit, zu der das laufende Fasten sein Ziel erreicht
  const goalAtStr = (isFasting && startTime)
    ? new Date(new Date(startTime).getTime() + targetHours * 3600000)
        .toLocaleTimeString(LOCALE, { hour: '2-digit', minute: '2-digit' })
    : '';
  const activeProgress = vacActive ? 100 : (isFasting ? fastingProgress : (isEating ? eatingProgress : (pendingJokerDate ? 100 : 0)));
  const strokeDash = circumference - (activeProgress / 100) * circumference;
  const circleColor = vacActive ? "#00E5FF" : (pendingJokerDate && !isFasting && !isEating ? "#D946EF" : isFasting ? "#FF6D00" : (isEating ? "#00E676" : "#00E676"));

  const hasFastedToday = lastSuccessDate === getTodayString();
  const daysFasted = getDaysFastedThisWeek();
  const daysUntil = 7 - (streak % 7);
  // Joker-Zyklus basiert auf weeksClean (echte Joker-Basis), nicht Kalenderwoche/streak
  const fastedDaysInCycle = weeksClean % 7;
  const daysUntilJoker = 7 - fastedDaysInCycle;
  const flameColor = hasFastedToday ? "#FF6D00" : "#475569";
  const stats = useMemo(() => getStats(), [fastingHistory, targetHours, jokers, longestFastMs]);

  // Eating time remaining
  const eatingRemaining = Math.max(0, eatingTargetMs - eatingElapsed);

  return (
    <SafeAreaView style={styles.container} edges={['top', 'left', 'right']}>
      <StatusBar barStyle="light-content" />

      {/* HEADER */}
      <View style={styles.header}>
        <View style={styles.headerLogoContainer}>
          <Image source={require('../../assets/images/app-logo-new.png')} style={{ width: 58, height: 58 }} />
          <View><Text style={styles.headerTitleMain}>FASTEN</Text><Text style={styles.headerTitleSub}>TRACKER</Text></View>
        </View>
        <View style={{ justifyContent: 'flex-start', paddingTop: 4 }}>
          <TouchableOpacity
            onPress={() => setView(view === 'settings' ? 'timer' : 'settings')}
            style={[styles.headerButton, view === 'settings' && { borderColor: '#FF6D00' }]}
          >
            <Settings size={22} color={view === 'settings' ? '#FF6D00' : 'white'} />
          </TouchableOpacity>
        </View>
      </View>


      {view === 'settings' ? (
        <ScrollView style={styles.settingsContainer}>
          <View style={{ flexDirection: 'row', justifyContent: 'space-between', alignItems: 'flex-end', marginBottom: 30 }}>
            <Text style={styles.settingsHeader}>{t("settingsTitle")}</Text>
            <Text style={{ color: '#475569', fontSize: 11, marginBottom: 6 }}>{APP_VERSION}</Text>
          </View>
          <View style={styles.settingSection}>
            <Text style={styles.sectionTitle}>{t("settingsGoal")}</Text>
            <View style={styles.settingRow}>
              <Text style={styles.settingLabel}>{t("settingsHoursPerSession")}</Text>
              <View style={{ flexDirection: 'row', alignItems: 'center', gap: 12 }}>
                <TouchableOpacity onPress={() => setTargetHours(t => Math.max(1, t - 1))} style={styles.controlBtn}><Minus size={18} color="white" /></TouchableOpacity>
                <Text style={{ color: 'white', fontSize: 18, fontWeight: 'bold', minWidth: 40, textAlign: 'center' }}>{targetHours}h</Text>
                <TouchableOpacity onPress={() => setTargetHours(t => Math.min(23, t + 1))} style={styles.controlBtn}><Plus size={18} color="white" /></TouchableOpacity>
              </View>
            </View>
            <Text style={[styles.infoText, { marginTop: 4 }]}>{t("settingsCycle", { fast: targetHours, eat: 24 - targetHours })}</Text>
          </View>
          <View style={styles.settingSection}>
            <Text style={styles.sectionTitle}>{t("settingsSchedule")}</Text>
            <View style={styles.settingRow}><Text style={styles.settingLabel}>{t("settingsUseFixed")}</Text><Switch value={useFixedWindow} onValueChange={setUseFixedWindow} trackColor={{ false: '#334155', true: '#FF6D00' }} /></View>
            {useFixedWindow && (<>
              <View style={styles.settingRow}><Text style={styles.settingLabel}>{t("settingsStart")}</Text><TouchableOpacity onPress={() => openSettingsTimePicker('start')} style={styles.timeSelectBtn}><Text style={styles.timeSelectText}>{formatTimeOnly(windowStart)}</Text></TouchableOpacity></View>
              <View style={styles.settingRow}><Text style={styles.settingLabel}>{t("settingsEnd")}</Text><TouchableOpacity onPress={() => openSettingsTimePicker('end')} style={styles.timeSelectBtn}><Text style={styles.timeSelectText}>{formatTimeOnly(windowEnd)}</Text></TouchableOpacity></View>
            </>)}
          </View>
          <View style={styles.settingSection}>
            <Text style={styles.sectionTitle}>{t("settingsReminders")}</Text>
            <View style={styles.settingRow}><Text style={styles.settingLabel}>{t("settingsPre60")}</Text><Switch value={notifyPre60} onValueChange={setNotifyPre60} trackColor={{ false: '#334155', true: '#FF6D00' }} /></View>
            <View style={styles.settingRow}><Text style={styles.settingLabel}>{t("settingsPre30")}</Text><Switch value={notifyPre30} onValueChange={setNotifyPre30} trackColor={{ false: '#334155', true: '#FF6D00' }} /></View>
            <View style={styles.settingRow}><Text style={styles.settingLabel}>{t("settingsExact")}</Text><Switch value={notifyExact} onValueChange={setNotifyExact} trackColor={{ false: '#334155', true: '#FF6D00' }} /></View>
            <TouchableOpacity onPress={sendTestNotification} style={styles.testBtn}><Zap size={16} color="#FF6D00" /><Text style={styles.testBtnText}>{t("settingsTestNotif")}</Text></TouchableOpacity>
            <TouchableOpacity onPress={checkNotificationStatus} style={[styles.testBtn, { marginTop: 5, backgroundColor: 'rgba(59, 130, 246, 0.1)' }]}><Info size={16} color="#3B82F6" /><Text style={[styles.testBtnText, { color: '#3B82F6' }]}>{t("settingsDiag")}</Text></TouchableOpacity>
          </View>
          <View style={styles.settingSection}>
            <View style={styles.row}><Plane size={20} color="#00E5FF" /><Text style={[styles.sectionTitle, { marginLeft: 10, color: '#00E5FF', marginBottom: 0 }]}>{t("settingsVacation")}</Text></View>
            <TouchableOpacity onPress={handleVacationPress} style={[styles.vacationBtn, vacationMode ? { backgroundColor: '#FF1744' } : { backgroundColor: '#00B8D4' }]}><Text style={styles.vacationBtnText}>{vacationMode ? t("settingsVacationBtnCancel") : t("settingsVacationBtnPlan")}</Text></TouchableOpacity>
            {vacationMode && <Text style={styles.vacationStatus}>{isVacationActive() ? t("settingsVacationActive", { date: formatDate(vacationEndDate) }) : t("settingsVacationPlanned", { start: formatDate(vacationStartDate), end: formatDate(vacationEndDate) })}</Text>}
            {(() => {
              const currentYear = new Date().getFullYear();
              const usedDaysThisYear = vacationsUsedThisYear
                .filter(v => new Date(typeof v === 'string' ? v : v.start).getFullYear() === currentYear)
                .reduce((sum, v) => sum + (typeof v === 'object' && v.days ? v.days : 7), 0);
              
              return (
                <Text style={{ color: '#94A3B8', fontSize: 12, textAlign: 'center', marginTop: 12 }}>
                  {t("settingsVacationLimit", { year: currentYear, used: usedDaysThisYear })}
                </Text>
              );
            })()}
          </View>
          <View style={styles.settingSection}>
            <View style={styles.sectionHeaderRow}><Text style={styles.sectionTitle}>{t("settingsMigration")}</Text>{migrationDone && <Lock size={16} color="#94A3B8" />}</View>
            <Text style={styles.infoText}>{t("settingsMigrationInfo")}</Text>
            {migrationDone ? (
              <View>
                <View style={styles.lockedRow}><Text style={styles.settingLabel}>Streak: {streak}</Text></View>
                <View style={styles.lockedRow}><Text style={styles.settingLabel}>{t("settingsJokerTotal")}: {jokers}</Text></View>
                {importedJokers > 0 && importedJokersDate && (
                  <Text style={[styles.infoText, { marginTop: 6 }]}>
                    {t("jokerImportLegacy", { remaining: getImportJokersRemaining(importedJokers, importedJokersDate, importedJokersSpent), orig: importedJokers, date: new Date(new Date(importedJokersDate).getTime() + 365 * 86400000).toLocaleDateString(LOCALE) })}
                  </Text>
                )}
                <TouchableOpacity
                  onPress={() => {
                    const fastenStart = fastingOriginDate ? new Date(`${fastingOriginDate}T00:00:00`) : new Date();
                    const today = new Date(); today.setHours(0,0,0,0);
                    const calculatedStreak = Math.floor((today - fastenStart) / 86400000);
                    setStreakCorrectionValue(calculatedStreak.toString());
                    setShowStreakCorrectionModal(true);
                  }}
                  style={[styles.testBtn, { marginTop: 10, backgroundColor: 'rgba(239, 68, 68, 0.1)' }]}
                >
                  <Edit2 size={14} color="#FF1744" />
                  <Text style={[styles.testBtnText, { color: '#FF1744' }]}>{t("streakCorrectionBtn")}</Text>
                </TouchableOpacity>
              </View>
            ) : (<>
              <View style={styles.settingRow}><Text style={styles.settingLabel}>{t("settingsStreak")}</Text><TextInput style={styles.settingInput} keyboardType="numeric" value={streak.toString()} onChangeText={(txt) => setStreak(parseInt(txt) || 0)} /></View>
              <View style={styles.settingRow}><Text style={styles.settingLabel}>{t("homeJoker")}</Text><TextInput style={styles.settingInput} keyboardType="numeric" value={jokers.toString()} onChangeText={(txt) => {
                const v = parseInt(txt) || 0;
                setJokers(v);
                // treat as new import pool when set manually
                setImportedJokers(v);
                setImportedJokersDate(new Date().toISOString());
                setImportedJokersSpent(0);
                setJokerBatches([]);
              }} /></View>
              <TouchableOpacity onPress={() => confirmMigration(true)} style={styles.migrationBtn}><Check size={18} color="white" /><Text style={styles.migrationBtnText}>{t("settingsLock")}</Text></TouchableOpacity>
            </>)}
          </View>
          <View style={{ height: 16 }} />

          {/* ── BACKUP & RESTORE ────────────────────────── */}
          <View style={styles.settingSection}>
            <Text style={styles.sectionTitle}>{t("settingsBackupTitle")}</Text>
            <Text style={styles.infoText}>{t("backupExportInfo")}</Text>
            <TouchableOpacity
              onPress={() => setShowBackupModal(true)}
              style={[styles.migrationBtn, { backgroundColor: '#1D4ED8', marginTop: 10 }]}
            >
              <Text style={styles.migrationBtnText}>{t("settingsBackupBtn")}</Text>
            </TouchableOpacity>
          </View>

          {/* ── HEALTH CONNECT ────────────────────────────── */}
          <View style={styles.settingSection}>
            <Text style={styles.sectionTitle}>{t("hcTitle")}</Text>
            <Text style={styles.infoText}>{t("hcInfo")}</Text>
            <View style={[styles.settingRow, { marginTop: 8 }]}>
              <Text style={styles.settingLabel}>{t("hcToggle")}</Text>
              <Switch value={hcSyncEnabled} onValueChange={v => { setHcSyncEnabled(v); if (v) syncLastMeals(fastingHistory, isFasting, startTime, { askPermission: true }); }} trackColor={{ false: '#334155', true: '#FF6D00' }} />
            </View>
          </View>

          {/* ── AUTO-BACKUP (Erinnerung → JSON-Backup) ───── */}
          <View style={styles.settingSection}>
            <Text style={styles.sectionTitle}>{t("settingsAutoBackupTitle")}</Text>
            <Text style={styles.infoText}>{t("autoBackupInfo")}</Text>
            <View style={[styles.settingRow, { marginTop: 8 }]}>
              <Text style={styles.settingLabel}>{t("settingsAutoExport")}</Text>
              <Switch value={autoExportEnabled} onValueChange={v => { setAutoExportEnabled(v); scheduleAutoExport(v, autoExportDay, autoExportHour, autoExportMinute); }} trackColor={{ false: '#334155', true: '#FF6D00' }} />
            </View>
            {autoExportEnabled && (<>
              <View style={styles.settingRow}>
                <Text style={styles.settingLabel}>{t("statsWeekdayShort")}</Text>
                <View style={{ flexDirection: 'row', gap: 4 }}>
                  {t("weekdaysShort").split(',').map((d, i) => (
                    <TouchableOpacity key={i} hitSlop={{ top: 10, bottom: 10, left: 2, right: 2 }} onPress={() => { setAutoExportDay(i); scheduleAutoExport(true, i, autoExportHour, autoExportMinute); }}
                      style={{ paddingHorizontal: 7, paddingVertical: 5, borderRadius: 6, backgroundColor: autoExportDay === i ? '#FF6D00' : '#334155' }}>
                      <Text style={{ color: 'white', fontSize: 11, fontWeight: autoExportDay === i ? 'bold' : 'normal' }}>{d}</Text>
                    </TouchableOpacity>
                  ))}
                </View>
              </View>
              <View style={styles.settingRow}>
                <Text style={styles.settingLabel}>{t("timeLabel")}</Text>
                <View style={{ flexDirection: 'row', alignItems: 'center', gap: 8 }}>
                  <TouchableOpacity onPress={() => { const h = (autoExportHour - 1 + 24) % 24; setAutoExportHour(h); scheduleAutoExport(true, autoExportDay, h, autoExportMinute); }} style={styles.controlBtn}><Text style={{ color: 'white' }}>‹</Text></TouchableOpacity>
                  <Text style={{ color: 'white', fontSize: 18, fontWeight: 'bold', minWidth: 44, textAlign: 'center' }}>{String(autoExportHour).padStart(2,'0')}:{String(autoExportMinute).padStart(2,'0')}</Text>
                  <TouchableOpacity onPress={() => { const h = (autoExportHour + 1) % 24; setAutoExportHour(h); scheduleAutoExport(true, autoExportDay, h, autoExportMinute); }} style={styles.controlBtn}><Text style={{ color: 'white' }}>›</Text></TouchableOpacity>
                  <TouchableOpacity onPress={() => { const m = autoExportMinute === 0 ? 15 : autoExportMinute === 15 ? 30 : autoExportMinute === 30 ? 45 : 0; setAutoExportMinute(m); scheduleAutoExport(true, autoExportDay, autoExportHour, m); }} style={[styles.controlBtn, { marginLeft: 4 }]}><Text style={{ color: '#94A3B8', fontSize: 11 }}>:{String(autoExportMinute).padStart(2,'0')}</Text></TouchableOpacity>
                </View>
              </View>
              <Text style={[styles.infoText, { marginTop: 8 }]}>{t("autoExportReminder", { day: t("weekdaysLong").split(',')[autoExportDay], time: `${String(autoExportHour).padStart(2,'0')}:${String(autoExportMinute).padStart(2,'0')}` })}</Text>
            </>)}
          </View>

          <View style={{ height: 50 }} />
        </ScrollView>

      ) : view === 'stats' ? (
        <ScrollView contentContainerStyle={[styles.content, { paddingBottom: 120 }]}>

        {/* ── WOCHENBERICHT ─────────────────────────────── */}
          <TouchableOpacity onPress={() => toggleSection('report')} style={styles.sectionHeader} activeOpacity={0.7}>
            <View style={styles.row}>
              <ClipboardList size={16} color="#FBBF24" />
              <Text style={styles.sectionHeaderText}>{t("reportTitle")}</Text>
            </View>
            {collapsed.report ? <ChevronDown size={18} color="#64748B" /> : <ChevronUp size={18} color="#64748B" />}
          </TouchableOpacity>

          {!collapsed.report && (() => {
            const rep = getWeeklyReport(reportWeekOffset);
            const { cur, prev } = rep;
            const maxOffset = getReportMaxOffset();
            const weEnd = new Date(cur.we); weEnd.setDate(weEnd.getDate() - 1);
            const fmtD = (d) => d.toLocaleDateString(LOCALE, { day: '2-digit', month: '2-digit' });
            const GOOD = '#69F0AE', BAD = '#FF5252', NEUTRAL = '#94A3B8';
            // better: 1 = höher besser, -1 = niedriger besser, 0 = neutral
            const deltaView = (diff, better, unit = '') => {
              if (diff === null || diff === undefined || isNaN(diff)) return { text: '–', color: '#475569' };
              if (diff === 0) return { text: '±0' + unit, color: NEUTRAL };
              const color = better === 0 ? NEUTRAL : ((diff > 0) === (better > 0) ? GOOD : BAD);
              return { text: `${diff > 0 ? '▲ +' : '▼ '}${diff}${unit}`, color };
            };
            const minDiff = (a, b) => (a === null || b === null) ? null : Math.round((a - b) / 60000);
            const shiftView = (a, b) => {
              if (a === null || b === null) return { text: '–', color: '#475569' };
              const d = circularDiffMin(a, b);
              if (d === 0) return { text: `±0 ${t("reportMinUnit")}`, color: NEUTRAL };
              return { text: `${Math.abs(d)} ${t("reportMinUnit")} ${d > 0 ? t("reportLater") : t("reportEarlier")}`, color: NEUTRAL };
            };
            const hasPrev = prev.fastCount > 0;
            const rows = [
              { label: t("reportAvgDuration"), value: cur.avgMs !== null ? formatHoursMinutes(cur.avgMs) : '–', d: hasPrev ? deltaView(minDiff(cur.avgMs, prev.avgMs), 1, ` ${t("reportMinUnit")}`) : null },
              { label: t("reportGoalDays"), value: t("reportGoalDaysValue", { done: cur.successCount, total: cur.totalDays }), d: hasPrev ? deltaView(cur.successCount - prev.successCount, 1) : null },
              { label: t("reportAvgStart"), value: minToHHMM(cur.avgStart), d: hasPrev ? shiftView(cur.avgStart, prev.avgStart) : null },
              { label: t("reportAvgEnd"), value: minToHHMM(cur.avgEnd), d: hasPrev ? shiftView(cur.avgEnd, prev.avgEnd) : null },
              { label: t("reportEatWindow"), value: cur.avgEatMs !== null ? formatHoursMinutes(cur.avgEatMs) : '–', d: hasPrev ? deltaView(minDiff(cur.avgEatMs, prev.avgEatMs), -1, ` ${t("reportMinUnit")}`) : null },
              { label: t("reportSpread"), value: cur.spread !== null ? t("reportSpreadValue", { min: cur.spread }) : '–', d: (hasPrev && cur.spread !== null && prev.spread !== null) ? deltaView(cur.spread - prev.spread, -1, ` ${t("reportMinUnit")}`) : null },
              { label: t("reportGrace"), value: String(cur.graceCount), d: hasPrev ? deltaView(cur.graceCount - prev.graceCount, -1) : null },
              { label: t("reportJokersUsed"), value: String(cur.jokersUsed), d: hasPrev ? deltaView(cur.jokersUsed - prev.jokersUsed, -1) : null },
              { label: t("reportJokersEarned"), value: String(cur.jokersEarned), d: hasPrev ? deltaView(cur.jokersEarned - prev.jokersEarned, 1) : null },
              { label: t("reportJokersLost"), value: String(cur.jokersExpired), d: hasPrev ? deltaView(cur.jokersExpired - prev.jokersExpired, -1) : null },
              { label: t("reportJokerBalance"), value: rep.balCur !== null ? String(rep.balCur) : '–', d: (rep.balCur !== null && rep.balPrev !== null) ? deltaView(rep.balCur - rep.balPrev, 1) : null },
            ];
            const dayName = (e) => new Date(e.end).toLocaleDateString(LOCALE, { weekday: 'short', day: '2-digit', month: '2-digit' });
            return (
              <View style={styles.collapsibleCard}>
                {/* Wochen-Navigation */}
                <View style={{ flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', marginBottom: 12 }}>
                  <TouchableOpacity disabled={reportWeekOffset >= maxOffset} onPress={() => setReportWeekOffset(o => Math.min(maxOffset, o + 1))} style={{ minWidth: 48, minHeight: 48, alignItems: 'center', justifyContent: 'center', opacity: reportWeekOffset >= maxOffset ? 0.3 : 1 }}>
                    <ChevronLeft size={22} color="#CBD5E1" />
                  </TouchableOpacity>
                  <View style={{ alignItems: 'center' }}>
                    <Text style={{ color: 'white', fontWeight: 'bold', fontSize: 15 }}>
                      {t("reportWeekLabel", { week: rep.weekNo, from: fmtD(cur.ws), to: fmtD(weEnd) })}
                    </Text>
                    <Text style={{ color: '#64748B', fontSize: 12, marginTop: 2 }}>
                      {reportWeekOffset === 0 ? t("reportRunning") : t("reportVsPrev")}
                    </Text>
                  </View>
                  <TouchableOpacity disabled={reportWeekOffset <= 0} onPress={() => setReportWeekOffset(o => Math.max(0, o - 1))} style={{ minWidth: 48, minHeight: 48, alignItems: 'center', justifyContent: 'center', opacity: reportWeekOffset <= 0 ? 0.3 : 1 }}>
                    <ChevronRight size={22} color="#CBD5E1" />
                  </TouchableOpacity>
                </View>

                {cur.fastCount === 0 ? (
                  <Text style={{ color: '#94A3B8', fontSize: 14, textAlign: 'center', paddingVertical: 12 }}>{t("reportNoData")}</Text>
                ) : (<>
                  {/* Erkenntnisse */}
                  <View style={{ backgroundColor: 'rgba(251,191,36,0.08)', borderColor: 'rgba(251,191,36,0.25)', borderWidth: 1, borderRadius: 10, padding: 12, marginBottom: 12 }}>
                    <Text style={{ color: '#FBBF24', fontWeight: 'bold', fontSize: 13, marginBottom: 6 }}>{t("reportInsightsTitle")}</Text>
                    {rep.insights.map((txt, i) => (
                      <Text key={i} style={{ color: '#CBD5E1', fontSize: 13, lineHeight: 20, marginTop: i ? 4 : 0 }}>• {txt}</Text>
                    ))}
                  </View>

                  {/* Kennzahlen */}
                  {rows.map((r, i) => (
                    <View key={i} style={{ flexDirection: 'row', alignItems: 'center', paddingVertical: 7, borderBottomWidth: i < rows.length - 1 ? 1 : 0, borderBottomColor: '#1E293B' }}>
                      <Text style={{ color: '#94A3B8', fontSize: 13, flex: 1.3 }}>{r.label}</Text>
                      <Text style={{ color: 'white', fontSize: 14, fontWeight: 'bold', flex: 1, textAlign: 'right' }}>{r.value}</Text>
                      <Text style={{ color: r.d ? r.d.color : '#475569', fontSize: 12, flex: 1.1, textAlign: 'right' }}>{r.d ? r.d.text : '–'}</Text>
                    </View>
                  ))}

                  {/* Tage & Überstunden */}
                  <View style={{ marginTop: 12 }}>
                    {cur.best && <Text style={{ color: '#69F0AE', fontSize: 13, marginBottom: 4 }}>{t("reportBestDay", { day: dayName(cur.best), dur: formatHoursMinutes(cur.best.duration) })}</Text>}
                    {cur.worst && <Text style={{ color: '#FF8A65', fontSize: 13, marginBottom: 4 }}>{t("reportWorstDay", { day: dayName(cur.worst), dur: formatHoursMinutes(cur.worst.duration) })}</Text>}
                    <Text style={{ color: cur.overtimeReached ? '#69F0AE' : '#94A3B8', fontSize: 13 }}>
                      {cur.overtimeReached
                        ? t("reportOvertimeReached")
                        : t("reportOvertimeMissed", { avg: cur.avgHrs !== null ? cur.avgHrs.toFixed(1) : '–', need: targetHours + 1, count: cur.fastCount })}
                    </Text>
                  </View>
                </>)}
              </View>
            );
          })()}

          <View style={styles.sectionDivider} />

          {/* ── STATISTIKEN ─────────────────────────────── */}
          <TouchableOpacity onPress={() => toggleSection('stats')} style={styles.sectionHeader} activeOpacity={0.7}>
            <View style={styles.row}><TrendingUp size={16} color="#69F0AE" /><Text style={styles.sectionHeaderText}>{t("statsTitle")}</Text></View>
            {collapsed.stats ? <ChevronDown size={18} color="#64748B" /> : <ChevronUp size={18} color="#64748B" />}
          </TouchableOpacity>
          {!collapsed.stats && (
            <View style={styles.collapsibleCard}>
              <View style={styles.statsGrid}>
                <View style={[styles.statGridItem, { minWidth: '85%' }]}>
                  <Text style={[styles.statGridValue, { color: '#FF8A65' }]}>{longestStreak} {t("dayPlural")}</Text>
                  <Text style={{ color: '#94A3B8', fontSize: 12 }}>{longestStreak > 0 ? `${Math.floor(longestStreak / 7)} ${t("weekPlural")}` : ''}</Text>
                  {longestStreak >= 7 && (
                    <Text style={{ color: '#64748B', fontSize: 11, marginTop: 1 }}>
                      {(() => {
                        const y = Math.floor(longestStreak / 365);
                        const m = Math.floor((longestStreak % 365) / 30);
                        const w = Math.floor(((longestStreak % 365) % 30) / 7);
                        const d = ((longestStreak % 365) % 30) % 7;
                        const parts = [];
                        if (y > 0) parts.push(`${y}J`);
                        if (m > 0) parts.push(`${m}M`);
                        if (w > 0) parts.push(`${w}W`);
                        if (d > 0) parts.push(`${d}T`);
                        return parts.join(' ');
                      })()}
                    </Text>
                  )}
                  <Text style={styles.statGridLabel}>{t("statsLongestStreak")}</Text>
                </View>
                <View style={styles.statGridItem}>
                  <Text style={styles.statGridValue}>{stats.totalHours}h</Text>
                  <Text style={styles.statGridLabel}>{t("statsTotalHours")}</Text>
                </View>
                <View style={styles.statGridItem}>
                  <Text style={styles.statGridValue}>{stats.avgHours}h</Text>
                  <Text style={styles.statGridLabel}>{t("statsAvg30")}</Text>
                </View>
                <View style={styles.statGridItem}>
                  <Text style={styles.statGridValue}>{stats.successRate}%</Text>
                  <Text style={styles.statGridLabel}>{t("statsHitRate")}</Text>
                </View>
                <View style={styles.statGridItem}>
                  <Text style={[styles.statGridValue, { color: '#FBBF24', fontSize: 18 }]}>
                    {longestFastMs > 0 ? formatHoursMinutes(longestFastMs) : '–'}
                  </Text>
                  <Text style={styles.statGridLabel}>{t("statsPR")}</Text>
                </View>
              </View>
            </View>
          )}

          <View style={styles.sectionDivider} />

          {/* ── ERWEITERTE STATISTIKEN ──────────────────── */}
          <TouchableOpacity onPress={() => toggleSection('statsAdvanced')} style={styles.sectionHeader} activeOpacity={0.7}>
            <View style={styles.row}><Activity size={16} color="#00E5FF" /><Text style={styles.sectionHeaderText}>{t("statsAdvTitle")}</Text></View>
            {collapsed.statsAdvanced ? <ChevronDown size={18} color="#64748B" /> : <ChevronUp size={18} color="#64748B" />}
          </TouchableOpacity>
            {!collapsed.statsAdvanced && (
              <View style={styles.collapsibleCard}>
                <View style={styles.statsGrid}>
                  <View style={styles.statGridItem}>
                    <Text style={[styles.statGridValue, { color: '#69F0AE', fontSize: 18 }]}>{stats.medianHours}h</Text>
                    <Text style={styles.statGridLabel}>{t("statsMedian")}</Text>
                    {stats.medianHours !== '–' && parseFloat(stats.avgHours) !== parseFloat(stats.medianHours) && (
                      <Text style={{ color: '#64748B', fontSize: 13, marginTop: 2 }}>
                        Ø {stats.avgHours}h {parseFloat(stats.avgHours) > parseFloat(stats.medianHours) ? t("statsOutlierUp") : t("statsOutlierDown")}
                      </Text>
                    )}
                  </View>
                  <TouchableOpacity style={styles.statGridItem} onPress={() => Alert.alert(
                    t("consistencyInfoTitle"),
                    t("consistencyInfoBody")
                  )}>
                    <Text style={[styles.statGridValue, {
                      color: stats.consistencyScore === '–' ? '#64748B' :
                        stats.consistencyScore >= 80 ? '#69F0AE' :
                        stats.consistencyScore >= 50 ? '#FBBF24' : '#FF5252',
                      fontSize: 18
                    }]}>
                      {stats.consistencyScore}{stats.consistencyScore !== '–' ? '/100' : ''}
                    </Text>
                    <Text style={styles.statGridLabel}>{t("statsConsistency")}</Text>
                    <Text style={{ color: '#64748B', fontSize: 13, marginTop: 2 }}>
                      {stats.consistencyScore === '–' ? t("consistencyMin3") :
                        stats.consistencyScore >= 80 ? t("consistencyHigh") :
                        stats.consistencyScore >= 50 ? t("consistencyMid") : t("consistencyLow")}
                    </Text>
                  </TouchableOpacity>
                  <View style={styles.statGridItem}>
                    <Text style={[styles.statGridValue, { color: '#00E5FF', fontSize: 14, textAlign: 'center' }]}>
                      {stats.favouriteStart}
                    </Text>
                    <Text style={styles.statGridLabel}>{t("statsAvgStart")}</Text>
                    <Text style={{ color: '#64748B', fontSize: 13, marginTop: 2 }}>{t("statsAvgStartTime")}</Text>
                  </View>
                  <View style={styles.statGridItem}>
                    <Text style={[styles.statGridValue, { color: '#69F0AE', fontSize: 14, textAlign: 'center' }]}>
                      {stats.avgEatingStart}
                    </Text>
                    <Text style={styles.statGridLabel}>{t("statsAvgEnd")}</Text>
                    <Text style={{ color: '#64748B', fontSize: 13, marginTop: 2 }}>{t("statsAvgEndTime")}</Text>
                  </View>
                  <View style={styles.statGridItem}>
                    <Text style={[styles.statGridValue, { color: '#D946EF', fontSize: 18 }]}>
                      {stats.jokerTotal}
                    </Text>
                    <Text style={styles.statGridLabel}>{t("statsJokerUsed")}</Text>
                    <Text style={{ color: '#64748B', fontSize: 13, marginTop: 2 }}>{t("statsPerMonth", { n: stats.jokerAvgPerMonth })}</Text>
                  </View>
                </View>

                {/* PR mit Datum */}
                  {stats.prDate && longestFastMs > 0 && (
                    <View style={{ marginTop: 12, backgroundColor: '#0F172A', borderRadius: 10, padding: 12 }}>
                      <Text style={{ color: '#64748B', fontSize: 12, marginBottom: 4 }}>{t("statsPRCaps")}</Text>
                      <Text style={{ color: '#FBBF24', fontSize: 22, fontWeight: 'bold' }}>{formatHoursMinutes(longestFastMs)}</Text>
                      <Text style={{ color: '#94A3B8', fontSize: 13, marginTop: 2 }}>erreicht am {stats.prDate}</Text>
                    </View>
                  )}

                {/* Längste Serie mit Datum */}
                {stats.longestStreakRange && (
                  <View style={{ marginTop: 12, backgroundColor: '#0F172A', borderRadius: 10, padding: 12 }}>
                    <Text style={{ color: '#64748B', fontSize: 12, marginBottom: 4 }}>{t("statsLongestCaps")}</Text>
                    <Text style={{ color: '#FF6D00', fontSize: 22, fontWeight: 'bold' }}>{stats.longestStreakRange.len} {t("dayPlural")}</Text>
                    <Text style={{ color: '#94A3B8', fontSize: 13, marginTop: 2 }}>{stats.longestStreakRange.label}</Text>
                  </View>
                )}

                {/* Monatsübersicht */}
                <View style={{ marginTop: 10, backgroundColor: '#0F172A', borderRadius: 10, padding: 12 }}>
                  <Text style={{ color: '#64748B', fontSize: 12, marginBottom: 8 }}>{t("statsMonthOverview")}</Text>
                  <View style={{ flexDirection: 'row', gap: 12 }}>
                    <View style={{ flex: 1, alignItems: 'center' }}>
                      <Text style={{ color: '#69F0AE', fontSize: 20, fontWeight: 'bold' }}>{stats.monthOverview.success}</Text>
                      <Text style={{ color: '#64748B', fontSize: 12 }}>{t("statsMonthSuccess")}</Text>
                    </View>
                    <View style={{ flex: 1, alignItems: 'center' }}>
                      <Text style={{ color: '#FF5252', fontSize: 20, fontWeight: 'bold' }}>{stats.monthOverview.fail}</Text>
                      <Text style={{ color: '#64748B', fontSize: 12 }}>{t("statsMonthFails")}</Text>
                    </View>
                    <View style={{ flex: 1, alignItems: 'center' }}>
                      <Text style={{ color: '#94A3B8', fontSize: 20, fontWeight: 'bold' }}>{stats.monthOverview.daysSoFar - stats.monthOverview.tracked}</Text>
                      <Text style={{ color: '#64748B', fontSize: 12 }}>{t("statsMonthNotTracked")}</Text>
                    </View>
                  </View>
                  <View style={{ marginTop: 8, height: 4, backgroundColor: '#1E293B', borderRadius: 2, overflow: 'hidden' }}>
                    <View style={{ height: 4, width: `${(stats.monthOverview.success / Math.max(1, stats.monthOverview.daysSoFar)) * 100}%`, backgroundColor: '#69F0AE', borderRadius: 2 }} />
                  </View>
                  <Text style={{ color: '#64748B', fontSize: 13, marginTop: 4 }}>{t("statsMonthSuccessOf", { done: stats.monthOverview.success, total: stats.monthOverview.daysSoFar })}</Text>
                </View>

                {/* 4-Wochen-Trend */}
                <View style={{ marginTop: 10, backgroundColor: '#0F172A', borderRadius: 10, padding: 12 }}>
                  <Text style={{ color: '#64748B', fontSize: 12, marginBottom: 10 }}>{t("stats4WeekTrend")}</Text>
                  <View style={{ flexDirection: 'row', alignItems: 'flex-end', gap: 6, height: 56 }}>
                    {stats.weekTrend.map((w, i) => (
                      <View key={i} style={{ flex: 1, alignItems: 'center' }}>
                        <Text style={{ color: '#94A3B8', fontSize: 12, marginBottom: 3 }}>{w.count}</Text>
                        <View style={{ width: '100%', height: Math.max(4, (w.count / 7) * 36), backgroundColor: i === 3 ? '#FF6D00' : '#334155', borderRadius: 3 }} />
                        <Text style={{ color: '#64748B', fontSize: 8, marginTop: 4 }}>{w.label}</Text>
                      </View>
                    ))}
                  </View>
                </View>

                {/* Github-Style Heatmap (Visuell) */}
                {stats.heatmap && (
                  <View style={{ marginTop: 10, backgroundColor: '#0F172A', borderRadius: 10, padding: 12 }}>
                    <Text style={{ color: '#64748B', fontSize: 12, marginBottom: 10 }}>{t("statsActivity")}</Text>
                    <View style={{ flexDirection: 'column', gap: 6, alignItems: 'center' }}>
                      {[0, 1, 2, 3].map(weekIdx => (
                        <View key={weekIdx} style={{ flexDirection: 'row', gap: 6 }}>
                          {stats.heatmap.slice(weekIdx * 7, weekIdx * 7 + 7).map((day, i) => {
                            // Standardfarbe für "nicht getrackt" oder "nicht erreicht (fail)"
                            let bgColor = '#334155'; // Grau
                            
                            if (day.status === 'success') bgColor = '#69F0AE'; // Grün
                            else if (day.status === 'joker') bgColor = '#D946EF'; // Lila
                            else if (day.status === 'vacation') bgColor = '#00E5FF'; // Blau

                            return (
                              <View key={i} style={{ width: 16, height: 16, borderRadius: 4, backgroundColor: bgColor }} />
                            );
                          })}
                        </View>
                      ))}
                    </View>
                    <View style={{ flexDirection: 'row', flexWrap: 'wrap', justifyContent: 'center', gap: 12, marginTop: 14 }}>
                      <View style={{ flexDirection: 'row', alignItems: 'center', gap: 4 }}><View style={{ width: 8, height: 8, borderRadius: 2, backgroundColor: '#69F0AE' }}/><Text style={{ color: '#64748B', fontSize: 10 }}>{t("statsSuccess")}</Text></View>
                      <View style={{ flexDirection: 'row', alignItems: 'center', gap: 4 }}><View style={{ width: 8, height: 8, borderRadius: 2, backgroundColor: '#D946EF' }}/><Text style={{ color: '#64748B', fontSize: 10 }}>{t("homeJoker")}</Text></View>
                      <View style={{ flexDirection: 'row', alignItems: 'center', gap: 4 }}><View style={{ width: 8, height: 8, borderRadius: 2, backgroundColor: '#00E5FF' }}/><Text style={{ color: '#64748B', fontSize: 10 }}>{t("historyEntryVacation")}</Text></View>
                      <View style={{ flexDirection: 'row', alignItems: 'center', gap: 4 }}><View style={{ width: 8, height: 8, borderRadius: 2, backgroundColor: '#334155' }}/><Text style={{ color: '#64748B', fontSize: 10 }}>{t("statsNotReachedNoEntry")}</Text></View>
                    </View>
                  </View>
                )}

                {/* Fastenqualität-Score */}
                {stats.qualityScore && (
                  <TouchableOpacity
                    onPress={() => Alert.alert(
                      t("qualityInfoTitle"),
                      t("qualityInfoBody")
                    )}
                    style={{ marginTop: 10, backgroundColor: '#0F172A', borderRadius: 10, padding: 12 }}
                    activeOpacity={0.7}
                  >
                    <Text style={{ color: '#64748B', fontSize: 12, marginBottom: 6 }}>{t("statsQuality")}</Text>
                    <View style={{ flexDirection: 'row', alignItems: 'center', gap: 12 }}>
                      <View style={{ width: 56, height: 56, borderRadius: 28, borderWidth: 3,
                        borderColor: stats.qualityScore.score >= 80 ? '#69F0AE' : stats.qualityScore.score >= 55 ? '#FBBF24' : '#FF5252',
                        alignItems: 'center', justifyContent: 'center' }}>
                        <Text style={{ color: 'white', fontWeight: 'bold', fontSize: 18 }}>{stats.qualityScore.score}</Text>
                      </View>
                      <View style={{ flex: 1 }}>
                        <Text style={{ color: stats.qualityScore.score >= 80 ? '#69F0AE' : stats.qualityScore.score >= 55 ? '#FBBF24' : '#FF5252', fontWeight: 'bold', fontSize: 15 }}>
                          {stats.qualityScore.score >= 80 ? t("qualityExcellent") : stats.qualityScore.score >= 65 ? t("qualityGood") : stats.qualityScore.score >= 55 ? t("qualitySolid") : t("qualityImprove")}
                        </Text>
                        {stats.qualityScore.trend !== null && (
                          <Text style={{ color: stats.qualityScore.trend > 0.05 ? '#69F0AE' : stats.qualityScore.trend < -0.05 ? '#FF5252' : '#64748B', fontSize: 13, marginTop: 2 }}>
                            {stats.qualityScore.trend > 0.05 ? t("trendPositive") : stats.qualityScore.trend < -0.05 ? t("trendNegative") : t("trendStable")}
                          </Text>
                        )}
                        <Text style={{ color: '#475569', fontSize: 13, marginTop: 3 }}>{t("statsCalcDetailHint")}</Text>
                      </View>
                    </View>
                  </TouchableOpacity>
                )}

                {/* Ø Überschreitung */}
                {stats.avgOvershoot && (
                  <View style={{ marginTop: 10, backgroundColor: '#0F172A', borderRadius: 10, padding: 12 }}>
                    <Text style={{ color: '#64748B', fontSize: 12, marginBottom: 4 }}>{t("statsAvgOvershoot")}</Text>
                    <Text style={{ color: '#00E5FF', fontSize: 18, fontWeight: 'bold' }}>{stats.avgOvershoot.label}</Text>
                    <Text style={{ color: '#94A3B8', fontSize: 13, marginTop: 2 }}>
                      bei {stats.avgOvershoot.pct}% aller erfolgreichen Fasten
                    </Text>
                  </View>
                )}

                {/* Wochentag-Analyse */}
                {stats.allFastsCount >= 5 && (
                  <View style={{ marginTop: 10, backgroundColor: '#0F172A', borderRadius: 10, padding: 12 }}>
                    <Text style={{ color: '#64748B', fontSize: 12, marginBottom: 10 }}>{t("statsWeekday")}</Text>
                    <View style={{ flexDirection: 'row', alignItems: 'flex-end', gap: 4 }}>
                      {stats.weekdayStats.map((d, i) => {
                        const barH = d.rate !== null ? Math.max(4, (d.rate / 100) * 44) : 4;
                        const col = d.rate === null ? '#1E293B' : d.rate >= 80 ? '#69F0AE' : d.rate >= 55 ? '#FBBF24' : '#FF5252';
                        return (
                          <View key={i} style={{ flex: 1, alignItems: 'center' }}>
                            <Text style={{ color: '#94A3B8', fontSize: 8, marginBottom: 2 }}>
                              {d.rate !== null ? `${d.rate}%` : '–'}
                            </Text>
                            <View style={{ width: '100%', height: barH, backgroundColor: col, borderRadius: 3 }} />
                            <Text style={{ color: '#64748B', fontSize: 13, marginTop: 4 }}>{d.label}</Text>
                            <Text style={{ color: '#334155', fontSize: 8 }}>{d.count > 0 ? `n=${d.count}` : ''}</Text>
                          </View>
                        );
                      })}
                    </View>
                  </View>
                )}

                {/* Monatlicher Trend */}
                {stats.monthlyTrend.some(m => m.rate !== null) && (
                  <View style={{ marginTop: 10, backgroundColor: '#0F172A', borderRadius: 10, padding: 12 }}>
                    <Text style={{ color: '#64748B', fontSize: 12, marginBottom: 10 }}>{t("statsMonthlyTrend")}</Text>
                    <View style={{ flexDirection: 'row', alignItems: 'flex-end', gap: 6 }}>
                      {stats.monthlyTrend.map((m, i) => {
                        const isLast = i === stats.monthlyTrend.length - 1;
                        const prev = i > 0 ? stats.monthlyTrend[i - 1] : null;
                        const arrow = prev && prev.rate !== null && m.rate !== null
                          ? m.rate > prev.rate ? '↑' : m.rate < prev.rate ? '↓' : '→' : '';
                        const arrowCol = arrow === '↑' ? '#69F0AE' : arrow === '↓' ? '#FF5252' : '#64748B';
                        const barH = m.rate !== null ? Math.max(4, (m.rate / 100) * 44) : 4;
                        const col = m.rate === null ? '#1E293B' : isLast ? '#FF6D00' : m.rate >= 80 ? '#69F0AE' : m.rate >= 55 ? '#FBBF24' : '#FF5252';
                        return (
                          <View key={i} style={{ flex: 1, alignItems: 'center' }}>
                            <Text style={{ color: arrowCol, fontSize: 13, marginBottom: 1 }}>{arrow}</Text>
                            <Text style={{ color: '#94A3B8', fontSize: 8, marginBottom: 2 }}>
                              {m.rate !== null ? `${m.rate}%` : '–'}
                            </Text>
                            <View style={{ width: '100%', height: barH, backgroundColor: col, borderRadius: 3 }} />
                            <Text style={{ color: '#64748B', fontSize: 8, marginTop: 4 }}>{m.label}</Text>
                          </View>
                        );
                      })}
                    </View>
                    {(() => {
                      const valid = stats.monthlyTrend.filter(m => m.rate !== null);
                      if (valid.length < 2) return null;
                      const first = valid[0].rate; const last = valid[valid.length - 1].rate;
                      const diff = last - first;
                      return (
                        <Text style={{ color: diff >= 0 ? '#69F0AE' : '#FF5252', fontSize: 12, marginTop: 8 }}>
                          {diff >= 0 ? '↑' : '↓'} {Math.abs(diff)}% im Vergleich zu {valid[0].label}
                        </Text>
                      );
                    })()}
                  </View>
                )}
              </View>
            )}

            <View style={styles.sectionDivider} />

            {/* ── FASTENSTATISTIK ─────────────────────────── */}
            <TouchableOpacity onPress={() => toggleSection('fastenstatistik')} style={styles.sectionHeader} activeOpacity={0.7}>
              <View style={styles.row}><BarChart2 size={16} color="#FF8A65" /><Text style={styles.sectionHeaderText}>{t("statsFastingStats")}</Text></View>
              {collapsed.fastenstatistik ? <ChevronDown size={18} color="#64748B" /> : <ChevronUp size={18} color="#64748B" />}
            </TouchableOpacity>
            {!collapsed.fastenstatistik && (() => {
              const now = new Date();
              const periodStart = {
                week: new Date(now.getFullYear(), now.getMonth(), now.getDate() - 6),
                month: new Date(now.getFullYear(), now.getMonth() - 1, now.getDate()),
                year: new Date(now.getFullYear() - 1, now.getMonth(), now.getDate()),
                all: new Date(0),
              }[chartPeriod];

              const entries = fastingHistory
                .filter(e => (e.type === 'fast' || e.type === 'joker' || e.type === 'vacation') && new Date(e.end) >= periodStart)
                .sort((a, b) => new Date(a.end) - new Date(b.end));

              const fastEntries = entries.filter(e => e.type === 'fast');
              const maxH = fastEntries.length > 0 ? Math.max(...fastEntries.map(e => e.duration / 3600000), targetHours) : targetHours;
              const avgH = fastEntries.length > 0 ? fastEntries.reduce((s, e) => s + e.duration / 3600000, 0) / fastEntries.length : 0;
              const successCount = fastEntries.filter(e => e.targetReached).length;
              const successRate = fastEntries.length > 0 ? Math.round(successCount / fastEntries.length * 100) : 0;

              const BAR_WIDTH = 28;
              const BAR_GAP = 6;
              const CHART_H = 120;

              return (
                <View style={styles.collapsibleCard}>
                  {/* Period tabs */}
                  <View style={{ flexDirection: 'row', backgroundColor: '#0F172A', borderRadius: 8, padding: 3, marginBottom: 16 }}>
                    {[['week',t("periodWeek")],['month',t("periodMonth")],['year',t("periodYear")],['all',t("periodAll")]].map(([key, label]) => (
                      <TouchableOpacity
                        key={key}
                        onPress={() => setChartPeriod(key)}
                        style={{ flex: 1, paddingVertical: 6, borderRadius: 6, alignItems: 'center', backgroundColor: chartPeriod === key ? '#334155' : 'transparent' }}
                      >
                        <Text style={{ color: chartPeriod === key ? '#FF8A65' : '#64748B', fontSize: 12, fontWeight: chartPeriod === key ? 'bold' : 'normal' }}>{label}</Text>
                      </TouchableOpacity>
                    ))}
                  </View>

                  {/* Summary row */}
                  <View style={{ flexDirection: 'row', justifyContent: 'space-between', marginBottom: 14 }}>
                    <View style={{ alignItems: 'center', flex: 1 }}>
                      <Text style={{ color: '#FF8A65', fontSize: 18, fontWeight: 'bold' }}>{avgH > 0 ? avgH.toFixed(1) + 'h' : '–'}</Text>
                      <Text style={{ color: '#64748B', fontSize: 13, marginTop: 2 }}>{t("statsAvgFastShort")}</Text>
                    </View>
                    <View style={{ alignItems: 'center', flex: 1 }}>
                      <Text style={{ color: '#69F0AE', fontSize: 18, fontWeight: 'bold' }}>{successCount}</Text>
                      <Text style={{ color: '#64748B', fontSize: 13, marginTop: 2 }}>{t("statsSuccessful")}</Text>
                    </View>
                    <View style={{ alignItems: 'center', flex: 1 }}>
                      <Text style={{ color: '#00E5FF', fontSize: 18, fontWeight: 'bold' }}>{successRate}%</Text>
                      <Text style={{ color: '#64748B', fontSize: 13, marginTop: 2 }}>{t("statsSuccessRate")}</Text>
                    </View>
                    <View style={{ alignItems: 'center', flex: 1 }}>
                      <Text style={{ color: '#FBBF24', fontSize: 18, fontWeight: 'bold' }}>{entries.length}</Text>
                      <Text style={{ color: '#64748B', fontSize: 13, marginTop: 2 }}>{t("statsEntriesShort")}</Text>
                    </View>
                  </View>

                  {/* Bar chart */}
                  {entries.length === 0 ? (
                    <Text style={{ color: '#475569', textAlign: 'center', paddingVertical: 20 }}>{t("statsNoDataRange")}</Text>
                  ) : (
                    <View>
                      {/* Target line label */}
                      <View style={{ flexDirection: 'row', justifyContent: 'flex-end', marginBottom: 2 }}>
                        <Text style={{ color: '#64748B', fontSize: 12 }}>Ziel: {targetHours}h</Text>
                      </View>
                      {entries.length <= 10 ? (
                        <View style={{ flexDirection: 'row', alignItems: 'flex-end', height: CHART_H + 40, paddingHorizontal: 4 }}>
                          {entries.map((e, i) => {
                            const isJoker = e.type === 'joker';
                            const isVacation = e.type === 'vacation'; // NEU
                            const h = (isJoker || isVacation) ? targetHours : e.duration / 3600000;
                            const barH = (isJoker || isVacation) ? CHART_H : Math.max(4, (h / maxH) * CHART_H);
                            const targetBarH = (targetHours / maxH) * CHART_H;
                            const reached = e.targetReached || isJoker || isVacation;
                            const d = new Date(e.end);
                            const label = d.getDate() + '.' + (d.getMonth() + 1) + '.';
                            const barColor = isVacation ? '#00E5FF' : isJoker ? '#D946EF' : reached ? '#FF6D00' : '#334155';
                            const labelText = isVacation ? '🌴' : isJoker ? '🎟️' : h.toFixed(1) + 'h';
                            return (
                              <View key={e.id} style={{ flex: 1, paddingHorizontal: 2, alignItems: 'center', height: CHART_H + 40, justifyContent: 'flex-end' }}>
                                <Text style={{ color: '#94A3B8', fontSize: 10, marginBottom: 2 }}>{labelText}</Text>
                                <View style={{ width: '100%', height: CHART_H, justifyContent: 'flex-end', position: 'relative' }}>
                                  <View style={{ position: 'absolute', bottom: targetBarH, left: 0, right: 0, height: 1, backgroundColor: 'rgba(251,146,60,0.4)' }} />
                                  <View style={{ width: '100%', height: barH, borderRadius: 4, backgroundColor: barColor, borderWidth: reached ? 0 : 1, borderColor: '#475569' }} />
                                </View>
                                <Text style={{ color: '#475569', fontSize: 10, marginTop: 3 }}>{label}</Text>
                              </View>
                            );
                          })}
                        </View>
                      ) : (
                      <ScrollView horizontal showsHorizontalScrollIndicator={false} style={{ marginHorizontal: -4 }}>
                        <View style={{ flexDirection: 'row', alignItems: 'flex-end', height: CHART_H + 40, paddingHorizontal: 4 }}>
                          {entries.map((e, i) => {
                            const isJoker = e.type === 'joker';
                            const isVacation = e.type === 'vacation'; // NEU
                            const h = (isJoker || isVacation) ? targetHours : e.duration / 3600000;
                            const barH = (isJoker || isVacation) ? CHART_H : Math.max(4, (h / maxH) * CHART_H);
                            const targetBarH = (targetHours / maxH) * CHART_H;
                            const reached = e.targetReached || isJoker || isVacation;
                            const d = new Date(e.end);
                            const label = d.getDate() + '.' + (d.getMonth() + 1) + '.';
                            const barColor = isVacation ? '#00E5FF' : isJoker ? '#D946EF' : reached ? '#FF6D00' : '#334155';
                            const labelText = isVacation ? '🌴' : isJoker ? '🎟️' : h.toFixed(1) + 'h';
                            return (
                              <View key={e.id} style={{ width: BAR_WIDTH, marginRight: BAR_GAP, alignItems: 'center', height: CHART_H + 40, justifyContent: 'flex-end' }}>
                                <Text style={{ color: '#94A3B8', fontSize: 10, marginBottom: 2 }}>{labelText}</Text>
                                <View style={{ width: BAR_WIDTH, height: CHART_H, justifyContent: 'flex-end', position: 'relative' }}>
                                  <View style={{ position: 'absolute', bottom: targetBarH, left: 0, right: 0, height: 1, backgroundColor: 'rgba(251,146,60,0.4)' }} />
                                  <View style={{ width: BAR_WIDTH, height: barH, borderRadius: 4, backgroundColor: barColor, borderWidth: reached ? 0 : 1, borderColor: '#475569' }} />
                                </View>
                                <Text style={{ color: '#475569', fontSize: 10, marginTop: 3 }}>{label}</Text>
                              </View>
                            );
                          })}
                        </View>
                      </ScrollView>
                      )}
                      <View style={{ flexDirection: 'row', gap: 12, marginTop: 8, flexWrap: 'wrap' }}>
                        <View style={{ flexDirection: 'row', alignItems: 'center', gap: 4 }}>
                          <View style={{ width: 10, height: 10, borderRadius: 2, backgroundColor: '#FF6D00' }} />
                          <Text style={{ color: '#64748B', fontSize: 12 }}>{t("statsGoalReached")}</Text>
                        </View>
                        <View style={{ flexDirection: 'row', alignItems: 'center', gap: 4 }}>
                          <View style={{ width: 10, height: 10, borderRadius: 2, backgroundColor: '#334155', borderWidth: 1, borderColor: '#475569' }} />
                          <Text style={{ color: '#64748B', fontSize: 12 }}>{t("statsNotReached")}</Text>
                        </View>
                        <View style={{ flexDirection: 'row', alignItems: 'center', gap: 4 }}>
                          <View style={{ width: 10, height: 10, borderRadius: 2, backgroundColor: '#D946EF' }} />
                          <Text style={{ color: '#64748B', fontSize: 12 }}>{t("homeJoker")}</Text>
                        </View>
                        <View style={{ flexDirection: 'row', alignItems: 'center', gap: 4 }}>
                          <View style={{ width: 10, height: 10, borderRadius: 2, backgroundColor: '#00E5FF' }} />
                          <Text style={{ color: '#64748B', fontSize: 12 }}>{t("historyEntryVacation")}</Text>
                        </View>
                      </View>
                    </View>
                  )}
                </View>
              );
            })()}
        </ScrollView>

      ) : view === 'history' ? (
        <View style={{ flex: 1 }}>
          <View style={styles.historyHeaderBar}>
            <Text style={styles.historyTitle}>{t("historyTitle")}</Text>
            <TouchableOpacity onPress={openAddModal} style={styles.addBtn}><Plus size={16} color="white" /><Text style={styles.addBtnText}>{t("historyBtnNew")}</Text></TouchableOpacity>
          </View>
          <ScrollView contentContainerStyle={[styles.content, { paddingBottom: 80 }]}>

            <View style={styles.sectionDivider} />

            {/* ── WOCHEN-FORTSCHRITT ──────────────────────── */}
            <TouchableOpacity onPress={() => toggleSection('weekProgress')} style={styles.sectionHeader} activeOpacity={0.7}>
              <View style={styles.row}><Flame size={16} color="#FBBF24" /><Text style={styles.sectionHeaderText}>{t("historyWeekProgress")}</Text></View>
              {collapsed.weekProgress ? <ChevronDown size={18} color="#64748B" /> : <ChevronUp size={18} color="#64748B" />}
            </TouchableOpacity>
            {!collapsed.weekProgress && (
              <TouchableOpacity style={styles.collapsibleCard} activeOpacity={0.7} onPress={() => setShowBonusModal(true)}>
                <View style={styles.progressBarBg}><View style={[styles.progressBarFill, { width: `${(fastedDaysInCycle / 7) * 100}%` }]} /></View>
                <Text style={styles.jokerStatusText}>{t("jokerProgressLabel", { count: fastedDaysInCycle })}</Text>
                {streak > 0
                  ? <Text style={{ color: '#64748B', fontSize: 10, marginTop: 5 }}>{daysUntilJoker === 1 ? t("historyDaysToJokerSingle") : t("historyDaysToJoker", { days: daysUntilJoker })}</Text>
                  : <Text style={{ color: '#64748B', fontSize: 10, marginTop: 5 }}>{t("historyStartToEarn")}</Text>
                }
                <View style={{ flexDirection: 'row', alignItems: 'center', justifyContent: 'center', marginTop: 8, gap: 4 }}>
                  <Info size={12} color="#D946EF" />
                  <Text style={{ color: '#D946EF', fontSize: 11, fontWeight: '600' }}>{t("bonusInfoHint")}</Text>
                </View>
              </TouchableOpacity>
            )}

            <View style={styles.sectionDivider} />

            {/* ── JOKER-VERLAUF ───────────────────────────── */}
            <TouchableOpacity onPress={() => toggleSection('jokerLog')} style={styles.sectionHeader} activeOpacity={0.7}>
              <View style={styles.row}><Ticket size={16} color="#D946EF" /><Text style={styles.sectionHeaderText}>{t("jokerLogTitle")}</Text></View>
              {collapsed.jokerLog ? <ChevronDown size={18} color="#64748B" /> : <ChevronUp size={18} color="#64748B" />}
            </TouchableOpacity>
            {!collapsed.jokerLog && (() => {
              // ── Bestandsverlauf (Chart) ─────────────────
              const series = getJokerBalanceSeries(12, 12);
              const maxTotal = Math.max(1, ...series.map(b => b.total));
              const CHART_H = 90;
              const BAR_W = 26;
              const todayIdx = series.findIndex(b => b.isCurrent);
              const renderChart = () => {
                const sel = selectedJokerBar !== null ? series[selectedJokerBar] : null;
                return (
                <View style={{ backgroundColor: 'rgba(148,163,184,0.06)', borderRadius: 12, padding: 12, marginBottom: 12 }}>
                  <Text style={{ color: '#94A3B8', fontSize: 12, fontWeight: '600', marginBottom: 8 }}>{t("jokerChartTitle")}</Text>

                  {/* Detail-Box (Long-Press) */}
                  {sel && (
                    <View style={{ backgroundColor: 'rgba(217,70,239,0.12)', borderRadius: 8, padding: 8, marginBottom: 8, borderLeftWidth: 3, borderLeftColor: '#D946EF' }}>
                      <Text style={{ color: '#E2E8F0', fontSize: 12, fontWeight: 'bold' }}>
                        {t("jokerChartWeekOf", { date: formatDate(sel.weekStart) })}
                        {sel.isFuture ? ` · ${t("jokerChartForecastTag")}` : (!sel.hasData ? ` · ${t("jokerChartNoDataTag")}` : '')}
                      </Text>
                      <View style={{ flexDirection: 'row', gap: 14, marginTop: 4, flexWrap: 'wrap' }}>
                        <Text style={{ color: '#D946EF', fontSize: 12 }}>{t("jokerChartEarned")}: {sel.earned}</Text>
                        <Text style={{ color: '#00E5FF', fontSize: 12 }}>{t("jokerChartImported")}: {sel.imported}</Text>
                        <Text style={{ color: '#E2E8F0', fontSize: 12, fontWeight: 'bold' }}>{t("jokerChartTotal")}: {sel.total}</Text>
                      </View>
                    </View>
                  )}

                  <View style={{ flexDirection: 'row' }}>
                    {/* Y-Achse als feste Bezugsgröße */}
                    <View style={{ width: 26, height: CHART_H + 22, justifyContent: 'flex-start' }}>
                      <Text style={{ color: '#475569', fontSize: 9 }}>{maxTotal}</Text>
                      <View style={{ flex: 1 }} />
                      <Text style={{ color: '#475569', fontSize: 9, marginBottom: 18 }}>0</Text>
                    </View>
                    <ScrollView
                      horizontal
                      showsHorizontalScrollIndicator={false}
                      ref={ref => {
                        // Nur EINMAL initial zentrieren – sonst würde jeder Render
                        // die Scroll-Position des Nutzers zurücksetzen.
                        if (ref && !jokerChartScrolled.current && todayIdx > 3) {
                          jokerChartScrolled.current = true;
                          requestAnimationFrame(() => ref.scrollTo({ x: (todayIdx - 3) * (BAR_W + 4), animated: false }));
                        }
                      }}
                    >
                      <View style={{ flexDirection: 'row', alignItems: 'flex-end', height: CHART_H + 22 }}>
                        {series.map((b, i) => {
                          const hTotal = Math.max(2, (b.total / maxTotal) * CHART_H);
                          const hImport = b.total > 0 ? (b.imported / b.total) * hTotal : 0;
                          const hEarned = Math.max(0, hTotal - hImport);
                          const dim = b.isFuture || !b.hasData;
                          const isSel = selectedJokerBar === i;
                          return (
                            <TouchableOpacity
                              key={i}
                              activeOpacity={0.8}
                              delayLongPress={250}
                              onLongPress={() => setSelectedJokerBar(isSel ? null : i)}
                              style={{ width: BAR_W, marginRight: 4, alignItems: 'center' }}
                            >
                              <View style={{
                                height: CHART_H, justifyContent: 'flex-end', width: '100%',
                                borderWidth: isSel ? 1 : 0, borderColor: '#E2E8F0', borderRadius: 4,
                              }}>
                                <View style={{
                                  height: hEarned, width: '100%',
                                  backgroundColor: '#D946EF', opacity: dim && !isSel ? 0.4 : 1,
                                  borderTopLeftRadius: 3, borderTopRightRadius: 3,
                                }} />
                                <View style={{
                                  height: hImport, width: '100%',
                                  backgroundColor: '#00E5FF', opacity: dim && !isSel ? 0.4 : 1,
                                }} />
                              </View>
                              <Text style={{
                                color: isSel ? '#E2E8F0' : (i === todayIdx ? '#FF6D00' : '#475569'),
                                fontSize: 8, marginTop: 4,
                                fontWeight: (i === todayIdx || isSel) ? 'bold' : 'normal',
                              }}>
                                {i === todayIdx ? t("jokerChartToday") : `${b.weekStart.getDate()}.${b.weekStart.getMonth() + 1}.`}
                              </Text>
                            </TouchableOpacity>
                          );
                        })}
                      </View>
                    </ScrollView>
                  </View>

                  {/* Legende */}
                  <View style={{ flexDirection: 'row', gap: 14, marginTop: 8, flexWrap: 'wrap' }}>
                    <View style={{ flexDirection: 'row', alignItems: 'center', gap: 5 }}>
                      <View style={{ width: 8, height: 8, borderRadius: 2, backgroundColor: '#D946EF' }} />
                      <Text style={{ color: '#64748B', fontSize: 10 }}>{t("jokerChartEarned")}</Text>
                    </View>
                    <View style={{ flexDirection: 'row', alignItems: 'center', gap: 5 }}>
                      <View style={{ width: 8, height: 8, borderRadius: 2, backgroundColor: '#00E5FF' }} />
                      <Text style={{ color: '#64748B', fontSize: 10 }}>{t("jokerChartImported")}</Text>
                    </View>
                  </View>
                  <Text style={{ color: '#475569', fontSize: 9, marginTop: 6 }}>{t("jokerChartHint")}</Text>
                  <Text style={{ color: '#475569', fontSize: 9, marginTop: 2 }}>{t("jokerChartForecastNote")}</Text>
                  {(jokerLog || []).length === 0 && (
                    <Text style={{ color: '#475569', fontSize: 9, marginTop: 2 }}>{t("jokerChartNoHistory")}</Text>
                  )}
                </View>
                );
              };

              const reasonLabel = (r) => {
                switch (r) {
                  case 'base': return t("jokerLogReasonBase");
                  case 'persistence': return t("jokerLogReasonPersistence");
                  case 'overtime': return t("jokerLogReasonOvertime");
                  case 'perfect': return t("jokerLogReasonPerfect");
                  case 'cleanRun': return t("jokerLogReasonCleanRun");
                  case 'record': return t("jokerLogReasonRecord");
                  case 'anniversary': return t("jokerLogReasonAnniversary");
                  case 'refund': return t("jokerLogReasonRefund");
                  case 'spent': return t("jokerLogReasonSpent");
                  case 'spentImport': return t("jokerLogReasonSpentImport");
                  case 'expired': return t("jokerLogReasonExpired");
                  case 'importDecay': return t("jokerLogReasonImportDecay");
                  default: return t("jokerLogReasonUnknown");
                }
              };
              // Ereignis-Protokoll (persistent, ab Einführung dieses Builds).
              const logEvents = (jokerLog || []).map(e => ({
                key: e.id,
                date: new Date(e.date),
                amount: e.delta,
                label: reasonLabel(e.reason),
                isEarn: e.delta > 0,
              }));
              // Grenze: ab wann das Protokoll Daten hat. Älteres wird aus vorhandenen Quellen rekonstruiert.
              const logStart = logEvents.length > 0
                ? new Date(Math.min(...logEvents.map(e => e.date.getTime())))
                : new Date(8640000000000000);
              // Rückwirkend: Joker-Einsätze aus der Fastenhistorie (vor Protokoll-Start)
              const historicSpends = (fastingHistory || [])
                .filter(e => e.type === 'joker' && new Date(e.start) < logStart)
                .map(e => ({
                  key: `h-${e.id}`,
                  date: new Date(e.start),
                  amount: -1,
                  label: reasonLabel('spent'),
                  isEarn: false,
                }));
              // Rückwirkend: noch vorhandene Batches, die vor Protokoll-Start verdient wurden
              const historicEarns = (jokerBatches || [])
                .filter(b => new Date(b.earnedDate) < logStart)
                .map(b => ({
                  key: `b-${b.id}`,
                  date: new Date(b.earnedDate),
                  amount: b.amount,
                  label: reasonLabel(b.reason),
                  isEarn: true,
                }));
              // Zerfall des Altbestands (berechnet, wöchentlich zusammengefasst)
              const decayEvents = getImportDecayEvents().map(e => ({
                key: e.key, date: e.date, amount: e.amount,
                label: reasonLabel(e.reason), isEarn: false,
              }));
              const events = [...logEvents, ...historicSpends, ...historicEarns, ...decayEvents]
                .sort((a, b) => b.date - a.date)
                .slice(0, 120);

              if (events.length === 0) {
                return (
                  <View style={styles.collapsibleCard}>
                    {renderChart()}
                    <Text style={{ color: '#64748B', fontSize: 12, textAlign: 'center' }}>{t("jokerLogEmpty")}</Text>
                  </View>
                );
              }
              return (
                <View style={styles.collapsibleCard}>
                  {renderChart()}
                  {events.map(ev => {
                    const col = ev.isEarn ? '#00E676' : '#FF5252';
                    return (
                      <View key={ev.key} style={{ flexDirection: 'row', alignItems: 'center', paddingVertical: 7, borderBottomWidth: 1, borderBottomColor: 'rgba(148,163,184,0.08)' }}>
                        <Text style={{ color: col, fontWeight: 'bold', fontSize: 14, width: 34 }}>
                          {ev.amount > 0 ? `+${ev.amount}` : `${ev.amount}`}
                        </Text>
                        <View style={{ flex: 1 }}>
                          <Text style={{ color: '#CBD5E1', fontSize: 12 }}>{ev.label}</Text>
                        </View>
                        <Text style={{ color: '#64748B', fontSize: 11 }}>{formatDate(ev.date)}</Text>
                      </View>
                    );
                  })}
                </View>
              );
            })()}

            <View style={styles.sectionDivider} />

            {/* ── VERLAUF ─────────────────────────────────── */}
            <TouchableOpacity onPress={() => toggleSection('history')} style={styles.sectionHeader} activeOpacity={0.7}>
              <View style={styles.row}><Clock size={16} color="#94A3B8" /><Text style={styles.sectionHeaderText}>{t("historyEntries", { count: fastingHistory.length })}</Text></View>
              {collapsed.history ? <ChevronDown size={18} color="#64748B" /> : <ChevronUp size={18} color="#64748B" />}
            </TouchableOpacity>
            {!collapsed.history && fastingHistory.map((entry) => (
              <View key={entry.id} style={[styles.historyItem, entry.type === 'joker' && styles.jokerItem]}>
                <View style={{ flex: 1 }}>
                  {entry.type === 'vacation' ? (
                    <View style={styles.row}><Plane size={18} color="#00E5FF" /><Text style={{ color: '#00E5FF', fontWeight: 'bold' }}>{t("historyEntryVacation")}</Text></View>
                  ) : entry.type === 'joker' ? (
                    <View style={styles.row}><Ticket size={18} color="#D946EF" /><Text style={styles.jokerText}>{t("historyEntryJoker")}</Text></View>
                  ) : (
                    <View style={styles.row}>
                      <Text style={styles.historyDuration}>{Math.floor(entry.duration / 3600000)}h {Math.floor((entry.duration % 3600000) / 60000)}m</Text>
                      {entry.targetReached && <Check size={16} color="#69F0AE" />}
                      {entry.usedGrace && <ShieldCheck size={16} color="#00E5FF" style={{ marginLeft: 4 }} />}
                      {entry.duration === longestFastMs && longestFastMs > 0 && <Text style={{ fontSize: 14, marginLeft: 4 }}>🏅</Text>}
                    </View>
                  )}
                  <View style={styles.row}>
                    <Text style={styles.historyDate}>{formatDate(entry.end)}</Text>
                    {entry.type !== 'joker' && <TouchableOpacity onPress={() => openEditModal(entry)} style={styles.editHistoryBtn}><Edit2 size={22} color="#64748B" /></TouchableOpacity>}
                  </View>
                </View>
                <TouchableOpacity onPress={() => deleteItem(entry.id)} style={{ minWidth: 48, minHeight: 48, alignItems: 'center', justifyContent: 'center' }}><Trash2 size={20} color="#475569" /></TouchableOpacity>
              </View>
            ))}

          </ScrollView>
        </View>

      ) : (
        <ScrollView contentContainerStyle={[styles.content, { paddingBottom: 90 }]}>
          <View style={styles.timerContainer}>
            <View style={styles.statsContainer}>
              {/* <View style={[styles.statBox, isVacationActive() && { borderColor: '#00B8D4' }]}>
                {isVacationActive() ? <Plane size={24} color="#00E5FF" /> : <Flame size={24} color={flameColor} fill={flameColor === "#475569" ? "transparent" : flameColor} />}
                <View><Text style={[styles.statLabel, isVacationActive() && { color: '#00E5FF' }]}>{isVacationActive() ? t("homeVacation") : t("homeSerie")}</Text><Text style={styles.statValue}>{streak} <Text style={styles.statUnit}>{t("homeDays")}</Text></Text></View>
              </View> */}
              <TouchableOpacity style={[styles.statBox, isVacationActive() && { borderColor: '#00B8D4' }]} onPress={() => setShowSerieInfoModal(true)}>
                {isVacationActive() ? <Plane size={24} color="#00E5FF" /> : <Flame size={24} color={flameColor} fill={flameColor === "#475569" ? "transparent" : flameColor} />}
                <View><Text style={[styles.statLabel, isVacationActive() && { color: '#00E5FF' }]}>{isVacationActive() ? t("homeVacation") : t("homeSerie")} <Text style={{ color: '#64748B', fontSize: 9 }}>ⓘ</Text></Text><Text style={styles.statValue}>{streak} <Text style={styles.statUnit}>{t("homeDays")}</Text></Text></View>
              </TouchableOpacity>
              <TouchableOpacity style={styles.statBox} onPress={() => setShowJokerInfoModal(true)}>
                <Ticket size={24} color={jokers > 0 ? "#D946EF" : "#475569"} fill={jokers > 0 ? "#D946EF" : "transparent"} />
                <View style={{ flex: 1 }}><Text style={styles.statLabel}>{t("homeJoker")} <Text style={{ color: '#64748B', fontSize: 9 }}>ⓘ</Text></Text><Text style={styles.statValue}>{jokers} <Text style={styles.statUnit}>{t("homePieces")}</Text></Text></View>
              </TouchableOpacity>
            </View>

            {isVacationActive() && (
              <TouchableOpacity
                onPress={() => {
                  const end = new Date(vacationEndDate); end.setHours(0,0,0,0);
                  const today = new Date(); today.setHours(0,0,0,0);
                  const daysLeft = Math.ceil((end - today) / 86400000);
                  Alert.alert(
                    t("vacationActiveTitle"),
                    t("vacationBannerDetail", { days: daysLeft, dayWord: daysLeft === 1 ? t("daySingular") : t("dayPlural"), date: formatDate(vacationEndDate) })
                  );
                }}
                style={styles.vacationBanner}
              >
                <Text style={styles.vacationBannerText}>{t("homeVacationActiveBanner")}</Text>
              </TouchableOpacity>
            )}

            {vacationMode && !isVacationActive() && (
              <View style={{ backgroundColor: 'rgba(14, 165, 233, 0.20)', padding: 6, borderRadius: 8, marginBottom: 2, width: '100%', alignItems: 'center', borderColor: 'rgba(14, 165, 233, 0.5)', borderWidth: 1 }}>
                <Text style={{ color: '#049FE7', fontSize: 12 }}>{t("homeVacationPlanned", { start: formatDate(vacationStartDate), end: formatDate(vacationEndDate) })}</Text>
              </View>
            )}

            {/* MAIN CIRCLE */}
            <View style={[styles.circleContainer, (vacationMode && !isVacationActive()) && { marginTop: 6 }]}>
              <Svg width="260" height="260" style={{ transform: [{ rotate: '-90deg' }] }}>
                <Circle cx="130" cy="130" r={radius} stroke="#334155" strokeWidth="15" fill="transparent" />
                <Circle cx="130" cy="130" r={radius} stroke={circleColor} strokeWidth="15" fill="transparent"
                  strokeDasharray={circumference} strokeDashoffset={strokeDash} strokeLinecap="round" />
              </Svg>
              <View style={styles.circleTextContainer}>
                {vacActive ? (<>
                  <Text style={[styles.circleLabel, { color: '#00E5FF' }]}>{t("circleVacationLabel")}</Text>
                  <Text style={{ fontSize: 46 }}>🌴</Text>
                  <Text style={[styles.circleSub, { color: '#94A3B8', marginTop: 8 }]}>{t("circleVacationSub")}</Text>
                </>) : isFasting ? (<>
                  <Text style={styles.circleLabel}>{getFastingPhase(elapsed)}</Text>
                  <Text style={styles.circleTime}>{formatDuration(elapsed)}</Text>
                  <Text style={styles.circleSub}>{t("circleGoalAt", { hours: targetHours, time: goalAtStr })}</Text>
                </>) : isEating ? (<>
                  <Text style={[styles.circleLabel, { color: '#00E676' }]}>{t("phaseEating")}</Text>
                  <Text style={styles.circleTime}>{formatDuration(eatingElapsed)}</Text>
                  <Text style={[styles.circleSub, { color: '#00E676' }]}>
                    {t("circleRemaining", { time: formatDuration(eatingRemaining) })}
                  </Text>
                </>) : pendingJokerDate ? (<>
                  <Text style={[styles.circleLabel, { color: '#D946EF' }]}>{t("circleJokerLabel")}</Text>
                  <Ticket size={36} color="#D946EF" />
                  <Text style={[styles.circleSub, { color: '#94A3B8', marginTop: 8 }]}>{t("circleJokerSub")}</Text>
                </>) : (<>
                  <Text style={styles.circleLabel}>{t("phaseReady")}</Text>
                  <Text style={[styles.circleTime, { fontSize: 28 }]}>{t("phaseGo")}</Text>
                </>)}
              </View>
            </View>

            {/* Window info */}
            {!isFasting && !isEating && !pendingJokerDate && useFixedWindow && !vacActive && (
              <View style={styles.windowInfo}>
                <Text style={styles.windowInfoText}>{t("windowRange", { start: formatTimeOnly(windowStart), end: formatTimeOnly(windowEnd) })}</Text>
                {(notifyPre60 || notifyPre30 || notifyExact) && <Bell size={12} color="#94A3B8" style={{ marginLeft: 5 }} />}
              </View>
            )}

            {/* Joker vorgemerkt – eigener Wartezustand (hat Priorität über Essenstimer) */}
            {pendingJokerDate && !isFasting ? (
              <View style={{ backgroundColor: 'rgba(192,132,252,0.12)', borderRadius: 16, padding: 20, width: '100%', alignItems: 'center', borderColor: 'rgba(192,132,252,0.3)', borderWidth: 1, marginBottom: 18 }}>
                <Ticket size={32} color="#D946EF" />
                <Text style={{ color: '#D946EF', fontWeight: 'bold', fontSize: 17, marginTop: 12 }}>{t("jokerPendingTitle")}</Text>
                <Text style={{ color: '#94A3B8', fontSize: 13, textAlign: 'center', marginTop: 8, lineHeight: 20 }}>
                  {t("jokerPendingDesc")}
                </Text>
                <TouchableOpacity
                  onPress={() => Alert.alert(t("alertDiscardJokerTitle"), t("alertDiscardJokerMsg"), [
                    { text: t("btnKeep"), style: "cancel" },
                    { text: t("btnDiscard"), style: "destructive", onPress: () => setPendingJokerDate(null) }
                  ])}
                  style={{ marginTop: 14, padding: 8 }}
                >
                  <Text style={{ color: '#64748B', fontSize: 12 }}>{t("jokerPendingDiscard")}</Text>
                </TouchableOpacity>
              </View>
            ) : (<>
              {/* Target selector – only when idle */}
              {!isFasting && !isEating && (
                <View style={styles.targetContainer}>
                  <Text style={styles.targetTitle}>{t("targetChoose")}</Text>
                  <View style={styles.targetControls}>
                    <TouchableOpacity onPress={() => setTargetHours(t => Math.max(1, t - 1))} style={styles.controlBtn}><Minus size={24} color="white" /></TouchableOpacity>
                    <View style={styles.targetDisplay}>
                      <Text style={styles.targetValue}>{targetHours}h</Text>
                      <Text style={styles.targetCycle}>{targetHours}:{24 - targetHours}</Text>
                    </View>
                    <TouchableOpacity onPress={() => setTargetHours(t => Math.min(23, t + 1))} style={styles.controlBtn}><Plus size={24} color="white" /></TouchableOpacity>
                  </View>
                </View>
              )}

              {/* MAIN BUTTON */}
              {isFasting ? (
                <TouchableOpacity onPress={confirmEndFast} style={[styles.mainBtn, styles.btnStop]}>
                  <Square size={24} color="#FF5252" fill="#FF5252" />
                  <Text style={[styles.mainBtnText, { color: '#FF5252' }]}>{t("btnStopFasting")}</Text>
                </TouchableOpacity>
              ) : (
                <TouchableOpacity onPress={(isEating && !vacActive) ? confirmEndEat : handleStartFastPress} style={[styles.mainBtn, styles.btnStart]}>
                  <Play size={24} color="white" fill="white" />
                  <Text style={[styles.mainBtnText, { color: 'white' }]}>{t("btnStartFasting")}</Text>
                </TouchableOpacity>
              )}

              {/* Manual eating start when idle */}
              {!isFasting && !isEating && !vacActive && (
                <TouchableOpacity onPress={() => { setIsEating(true); setEatingStartTime(new Date()); }} style={[styles.mainBtn, styles.btnEating, { width: '80%', marginBottom: 10 }]}>
                  <UtensilsCrossed size={20} color="#00E676" />
                  <Text style={[styles.mainBtnText, { color: '#00E676', fontSize: 14 }]}>{t("btnStartEating")}</Text>
                </TouchableOpacity>
              )}

              {/* Joker button */}
              {!isVacationActive() && (
                <TouchableOpacity onPress={confirmUseJoker} style={styles.jokerBtn}>
                  <Ticket size={16} color="#D946EF" />
                  <Text style={styles.jokerBtnText}>{t("btnUseJoker")}</Text>
                </TouchableOpacity>
              )}
            </>)}

            {/* Edit start time */}
            {isFasting && (
              <View style={styles.startTimeContainer}>
                <View style={styles.displayStartContainer}>
                  <Text style={styles.startTimeText}>{t("startedAt", { time: `${formatDate(startTime)} ${new Date(startTime).toLocaleTimeString().slice(0, 5)}` })}</Text>
                  <TouchableOpacity onPress={() => { setTempStartTime(new Date(startTime)); setIsEditingStart(true); }} style={styles.editIcon}><Edit2 size={16} color="#94A3B8" /></TouchableOpacity>
                </View>
              </View>
            )}
          </View>
        </ScrollView>
      )}

      {/* JOKER INFO MODAL */}
      <Modal visible={showJokerInfoModal} transparent animationType="fade" onRequestClose={() => setShowJokerInfoModal(false)}>
        <View style={styles.modalOverlay}>
          <View style={[styles.modalContent, { maxHeight: '85%' }]}>
            <Text style={styles.modalTitle}>{t("jokerInfoTitle1")} {'\n'}
                {t("jokerInfoTitle2")}</Text>
            <ScrollView showsVerticalScrollIndicator={false}>
              <Text style={{ color: '#69F0AE', fontWeight: 'bold', marginBottom: 4 }}>{t("jokerInfoEarnHead")}</Text>
              <Text style={{ color: '#94A3B8', marginBottom: 12, lineHeight: 20 }}>
                {t("jokerInfoEarnBody")}
              </Text>
              <Text style={{ color: '#69F0AE', fontWeight: 'bold', marginBottom: 4 }}>{t("jokerInfoBonusHead")}</Text>
              <Text style={{ color: '#94A3B8', marginBottom: 12, lineHeight: 20 }}>
                {t("jokerInfoBonusBody")}
              </Text>
              <Text style={{ color: '#69F0AE', fontWeight: 'bold', marginBottom: 4 }}>{t("jokerInfoVacationHead")}</Text>
              <Text style={{ color: '#94A3B8', marginBottom: 16, lineHeight: 20 }}>
                {t("jokerInfoVacationBody")}
              </Text>
              <Text style={{ color: '#69F0AE', fontWeight: 'bold', marginBottom: 4 }}>{t("jokerInfoExpiryHead")}</Text>
              <Text style={{ color: '#94A3B8', marginBottom: 12, lineHeight: 20 }}>
                {t("jokerInfoExpiryBody")}
              </Text>
              <Text style={{ color: '#69F0AE', fontWeight: 'bold', marginBottom: 4 }}>{t("jokerInfoImportHead")}</Text>
              <Text style={{ color: '#94A3B8', marginBottom: 12, lineHeight: 20 }}>
                {t("jokerInfoImportBody")}
              </Text>
              <Text style={{ color: '#69F0AE', fontWeight: 'bold', marginBottom: 4 }}>{t("jokerInfoLimitHead")}</Text>
              <Text style={{ color: '#94A3B8', marginBottom: 12, lineHeight: 20 }}>
                {t("jokerInfoLimitBody")}
              </Text>
              <Text style={{ color: '#69F0AE', fontWeight: 'bold', marginBottom: 4 }}>{t("jokerInfoSupplyHead")}</Text>
              <Text style={{ color: '#94A3B8', marginBottom: 16, lineHeight: 20 }}>
                {t("jokerInfoSupplyBody")}
              </Text>
              {importedJokers > 0 && importedJokersDate && (
                <View style={{ backgroundColor: 'rgba(192,132,252,0.1)', borderRadius: 8, padding: 10, marginBottom: 8 }}>
                  <Text style={{ color: '#D946EF', fontSize: 12, lineHeight: 18 }}>
                    {t("jokerImportLegacy", { remaining: getImportJokersRemaining(importedJokers, importedJokersDate, importedJokersSpent), orig: importedJokers, date: new Date(new Date(importedJokersDate).getTime() + 365 * 86400000).toLocaleDateString(LOCALE) })}
                  </Text>
                </View>
              )}
            </ScrollView>
            <TouchableOpacity onPress={() => setShowJokerInfoModal(false)} style={[styles.modalBtnSave, { marginTop: 16, flex: undefined, width: '100%' }]}>
              <Text style={styles.btnText}>{t("understood")}</Text>
            </TouchableOpacity>
          </View>
        </View>
      </Modal>

      {/* BONUS OVERVIEW MODAL */}
      <Modal visible={showBonusModal} transparent animationType="fade" onRequestClose={() => setShowBonusModal(false)}>
        <View style={styles.modalOverlay}>
          <View style={[styles.modalContent, { maxHeight: '85%' }]}>
            <Text style={styles.modalTitle}>{t("bonusModalTitle")}</Text>
            <Text style={{ color: '#94A3B8', fontSize: 13, marginBottom: 16, textAlign: 'center' }}>{t("bonusModalSubtitle")}</Text>
            <ScrollView showsVerticalScrollIndicator={false}>
              {(() => {
                const bp = getBonusProgress();
                const Bar = ({ pct, color }) => (
                  <View style={{ height: 6, backgroundColor: '#334155', borderRadius: 3, marginTop: 6 }}>
                    <View style={{ height: 6, borderRadius: 3, backgroundColor: color, width: `${Math.max(0, Math.min(100, pct * 100))}%` }} />
                  </View>
                );
                const Row = ({ color, head, children, pct }) => (
                  <View style={{ backgroundColor: 'rgba(148,163,184,0.06)', borderRadius: 12, padding: 12, marginBottom: 10, borderLeftWidth: 3, borderLeftColor: color }}>
                    <Text style={{ color, fontWeight: 'bold', fontSize: 14, marginBottom: 2 }}>{head}</Text>
                    {children}
                    {pct !== undefined && <Bar pct={pct} color={color} />}
                  </View>
                );
                return (
                  <>
                    {/* Basis */}
                    <Row color="#D946EF" head={t("bonusBaseHead")} pct={bp.base.pct}>
                      <Text style={{ color: '#CBD5E1', fontSize: 12, lineHeight: 18 }}>{t("bonusBaseText", { left: bp.base.left })}</Text>
                    </Row>
                    {/* Durchhalten */}
                    <Row color="#FF6D00" head={t("bonusStreakHead")} pct={bp.streak.pct}>
                      <Text style={{ color: '#CBD5E1', fontSize: 12, lineHeight: 18 }}>{t("bonusStreakText", { done: bp.streak.done, left: bp.streak.left })}</Text>
                    </Row>
                    {/* Überstunden */}
                    <Row color="#00E5FF" head={t("bonusOvertimeHead")} pct={bp.overtime.pct}>
                      <Text style={{ color: '#CBD5E1', fontSize: 12, lineHeight: 18 }}>
                        {bp.overtime.reached
                          ? t("bonusOvertimeReached")
                          : bp.overtime.delta >= 0
                            ? t("bonusOvertimeTextPlus", { delta: bp.overtime.delta.toFixed(1) })
                            : t("bonusOvertimeTextMinus", { delta: Math.abs(bp.overtime.delta).toFixed(1) })}
                      </Text>
                    </Row>
                    {/* 7-Tage-Lauf ohne Joker */}
                    <Row color="#00E676" head={t("bonusCleanRunHead")} pct={bp.cleanRun.pct}>
                      <Text style={{ color: '#CBD5E1', fontSize: 12, lineHeight: 18 }}>
                        {t("bonusCleanRunText", { done: bp.cleanRun.done, left: bp.cleanRun.left })}
                      </Text>
                    </Row>
                    {/* Rekord */}
                    <Row color="#FBBF24" head={t("bonusRecordHead")}>
                      <Text style={{ color: '#CBD5E1', fontSize: 12, lineHeight: 18 }}>
                        {bp.record.prMs > 0 ? t("bonusRecordText", { pr: formatHoursMinutes(bp.record.prMs) }) : t("bonusRecordNone")}
                      </Text>
                    </Row>
                    {/* Jahrestag */}
                    <Row color="#F87171" head={t("bonusAnniversaryHead")} pct={bp.anniversary.daysLeft !== null ? bp.anniversary.pct : undefined}>
                      <Text style={{ color: '#CBD5E1', fontSize: 12, lineHeight: 18 }}>
                        {bp.anniversary.daysLeft === null ? t("bonusRecordNone")
                          : bp.anniversary.daysLeft === 0 ? t("bonusAnniversaryToday")
                          : t("bonusAnniversaryText", { days: bp.anniversary.daysLeft })}
                      </Text>
                    </Row>
                  </>
                );
              })()}
            </ScrollView>
            <TouchableOpacity onPress={() => setShowBonusModal(false)} style={[styles.modalBtnSave, { marginTop: 16, flex: undefined, width: '100%' }]}>
              <Text style={styles.btnText}>{t("understood")}</Text>
            </TouchableOpacity>
          </View>
        </View>
      </Modal>

      {/* SERIE INFO MODAL */}
      <Modal visible={showSerieInfoModal} transparent animationType="fade" onRequestClose={() => setShowSerieInfoModal(false)}>
        <View style={styles.modalOverlay}>
          <View style={[styles.modalContent, { maxHeight: '70%' }]}>
            <Text style={styles.modalTitle}>{t("statsSeriesOverview")}</Text>

            {/* Aktuelle Serie */}
            <View style={{ backgroundColor: '#0F172A', borderRadius: 10, padding: 14, marginBottom: 12 }}>
              <Text style={{ color: '#64748B', fontSize: 11, fontWeight: '600', marginBottom: 6 }}>AKTUELLE SERIE</Text>
              <Text style={{ color: '#FF6D00', fontSize: 32, fontWeight: 'bold' }}>{streak} {t("dayPlural")}</Text>
              <Text style={{ color: '#94A3B8', fontSize: 14, marginTop: 2 }}>{Math.floor(streak / 7)} {t("weekPlural")}</Text>
              {streak >= 7 && (
                <Text style={{ color: '#64748B', fontSize: 12, marginTop: 2 }}>
                  {(() => {
                    const y = Math.floor(streak / 365);
                    const m = Math.floor((streak % 365) / 30);
                    const w = Math.floor(((streak % 365) % 30) / 7);
                    const d = ((streak % 365) % 30) % 7;
                    const parts = [];
                    if (y > 0) parts.push(`${y} ${y === 1 ? t("yearSingular") : t("yearPlural")}`);
                    if (m > 0) parts.push(`${m} ${m === 1 ? t("monthSingular") : t("monthPlural")}`);
                    if (w > 0) parts.push(`${w} ${w === 1 ? t("weekSingular") : t("weekPlural")}`);
                    if (d > 0) parts.push(`${d} ${d === 1 ? t("daySingular") : t("dayPlural")}`);
                    return parts.join(', ');
                  })()}
                </Text>
              )}
            </View>

            {/* Längste Serie */}
            <View style={{ backgroundColor: '#0F172A', borderRadius: 10, padding: 14, marginBottom: 12 }}>
              <Text style={{ color: '#64748B', fontSize: 11, fontWeight: '600', marginBottom: 6 }}>{t("statsLongestStreakCaps")}</Text>
              <Text style={{ color: '#FF8A65', fontSize: 32, fontWeight: 'bold' }}>{longestStreak} {t("dayPlural")}</Text>
              <Text style={{ color: '#94A3B8', fontSize: 14, marginTop: 2 }}>{Math.floor(longestStreak / 7)} {t("weekPlural")}</Text>
              {longestStreak >= 7 && (
                <Text style={{ color: '#64748B', fontSize: 12, marginTop: 2 }}>
                  {(() => {
                    const y = Math.floor(longestStreak / 365);
                    const m = Math.floor((longestStreak % 365) / 30);
                    const w = Math.floor(((longestStreak % 365) % 30) / 7);
                    const d = ((longestStreak % 365) % 30) % 7;
                    const parts = [];
                    if (y > 0) parts.push(`${y} ${y === 1 ? t("yearSingular") : t("yearPlural")}`);
                    if (m > 0) parts.push(`${m} ${m === 1 ? t("monthSingular") : t("monthPlural")}`);
                    if (w > 0) parts.push(`${w} ${w === 1 ? t("weekSingular") : t("weekPlural")}`);
                    if (d > 0) parts.push(`${d} ${d === 1 ? t("daySingular") : t("dayPlural")}`);
                    return parts.join(', ');
                  })()}
                </Text>
              )}
              {stats.longestStreakRange && (
                <Text style={{ color: '#64748B', fontSize: 11, marginTop: 4 }}>📅 {stats.longestStreakRange.label}</Text>
              )}
              <Text style={{ color: '#64748B', fontSize: 11, marginTop: 4 }}>{(() => {
                const fmt = (d) => d ? new Date(`${d}T12:00:00`).toLocaleDateString(LOCALE) : '–';
                const firstEntry = fastingHistory.reduce((m, e) => (!m || e.start < m) ? e.start : m, null);
                return t("historyOriginInfo", { origin: fmt(fastingOriginDate), appStart: firstEntry ? fmt(getLocalYYYYMMDD(new Date(firstEntry))) : '–' });
              })()}</Text>
            </View>

            {/* Vergleich */}
            {streak > 0 && longestStreak > 0 && (
              <View style={{ backgroundColor: '#0F172A', borderRadius: 10, padding: 14, marginBottom: 4 }}>
                <Text style={{ color: '#64748B', fontSize: 11, fontWeight: '600', marginBottom: 6 }}>FORTSCHRITT</Text>
                <View style={{ height: 6, backgroundColor: '#1E293B', borderRadius: 3, overflow: 'hidden' }}>
                  <View style={{ height: 6, width: `${Math.min(100, (streak / longestStreak) * 100)}%`, backgroundColor: streak >= longestStreak ? '#69F0AE' : '#FF6D00', borderRadius: 3 }} />
                </View>
                <Text style={{ color: '#94A3B8', fontSize: 12, marginTop: 4 }}>
                  {streak >= longestStreak
                    ? t("streakAllTimeHigh")
                    : t("streakToRecord", { days: longestStreak - streak })}
                </Text>
              </View>
            )}

            <TouchableOpacity onPress={() => setShowSerieInfoModal(false)} style={[styles.modalBtnSave, { marginTop: 16, flex: undefined, width: '100%' }]}>
              <Text style={styles.btnText}>{t("btnClose")}</Text>
            </TouchableOpacity>
          </View>
        </View>
      </Modal>

      {/* Manual Modal */}
      <Modal visible={showModal} transparent animationType="slide" onRequestClose={() => setShowModal(false)}>
        <KeyboardAvoidingView behavior={Platform.OS === 'ios' ? 'padding' : 'height'} style={{ flex: 1 }}>
          <View style={styles.modalOverlay}>
            <View style={styles.modalContent}>
              <Text style={styles.modalTitle}>{modalMode === 'add' ? t("modalAddEntry") : t("modalEditEntry")}</Text>
              <View style={{ marginBottom: 20 }}><Text style={styles.label}>{t("startTimeLabel")}</Text><DateTimePicker date={manualStart} setDate={setManualStart} /></View>
              <View style={{ marginBottom: 20 }}><Text style={styles.label}>{t("endTimeLabel")}</Text><DateTimePicker date={manualEnd} setDate={setManualEnd} /></View>
              <View style={styles.modalButtons}>
                <TouchableOpacity onPress={() => setShowModal(false)} style={styles.modalBtnCancel}><Text style={styles.btnText}>{t("btnCancel")}</Text></TouchableOpacity>
                <TouchableOpacity onPress={saveModal} style={styles.modalBtnSave}><Text style={styles.btnText}>{t("btnSave")}</Text></TouchableOpacity>
              </View>
            </View>
          </View>
        </KeyboardAvoidingView>
      </Modal>

      {/* Start Time Edit Modal */}
      <Modal visible={isEditingStart} transparent animationType="fade" onRequestClose={() => setIsEditingStart(false)}>
        <View style={styles.modalOverlay}>
          <View style={styles.modalContent}>
            <Text style={styles.modalTitle}>{t("adjustStartTime")}</Text>
            <View style={{ marginBottom: 20 }}>
              <DateTimePicker date={tempStartTime} setDate={setTempStartTime} />
            </View>
            <View style={styles.modalButtons}>
              <TouchableOpacity onPress={() => setIsEditingStart(false)} style={styles.modalBtnCancel}>
                <Text style={styles.btnText}>{t("btnCancel")}</Text>
              </TouchableOpacity>
              <TouchableOpacity onPress={saveStartTime} style={styles.modalBtnSave}>
                <Text style={styles.btnText}>{t("btnSave")}</Text>
              </TouchableOpacity>
            </View>
          </View>
        </View>
      </Modal>

      {/* Settings Time Picker */}
      <Modal visible={showSettingsTimePicker} transparent animationType="fade" onRequestClose={() => setShowSettingsTimePicker(false)}>
        <View style={styles.modalOverlay}>
          <View style={styles.modalContent}>
            <Text style={styles.modalTitle}>{settingsTimeTarget === 'start' ? t("settingsStart") : t("settingsEnd")}</Text>
            <View style={{ marginBottom: 20 }}><DateTimePicker date={tempSettingsTime} setDate={setTempSettingsTime} mode="time" /></View>
            <View style={styles.modalButtons}>
              <TouchableOpacity onPress={() => setShowSettingsTimePicker(false)} style={styles.modalBtnCancel}><Text style={styles.btnText}>{t("btnCancel")}</Text></TouchableOpacity>
              <TouchableOpacity onPress={saveSettingsTime} style={styles.modalBtnSave}><Text style={styles.btnText}>OK</Text></TouchableOpacity>
            </View>
          </View>
        </View>
      </Modal>

      {/* Vacation Modal */}
      <Modal visible={showVacationModal} transparent animationType="slide" onRequestClose={() => setShowVacationModal(false)}>
        <View style={styles.modalOverlay}>
          <View style={styles.modalContent}>
            <Text style={styles.modalTitle}>{t("vacationModalTitle")}</Text>
            <Text style={{ color: '#94A3B8', textAlign: 'center', marginBottom: 20 }}>{t("vacationModalSub")}</Text>
            <View style={{ marginBottom: 20 }}><Text style={styles.label}>Startdatum</Text><DateTimePicker date={tempVacationStart} setDate={setTempVacationStart} /></View>
            <View style={{ marginBottom: 20 }}><Text style={styles.label}>Enddatum</Text><DateTimePicker date={tempVacationEnd} setDate={setTempVacationEnd} /></View>
            <View style={styles.modalButtons}>
              <TouchableOpacity onPress={() => setShowVacationModal(false)} style={styles.modalBtnCancel}><Text style={styles.btnText}>{t("btnCancel")}</Text></TouchableOpacity>
              <TouchableOpacity onPress={confirmVacationStart} style={[styles.modalBtnSave, { backgroundColor: '#00B8D4' }]}><Text style={styles.btnText}>{t("vacationModalStart")}</Text></TouchableOpacity>
            </View>
          </View>
        </View>
      </Modal>

      {/* ONBOARDING MODAL */}
      <Modal visible={showOnboardingModal} transparent animationType="fade">
        <View style={styles.modalOverlay}>
          <View style={[styles.modalContent, { maxHeight: '85%' }]}>
            <ScrollView showsVerticalScrollIndicator={false}>
            <Text style={styles.modalTitle}>{t("onboardWelcome")}</Text>
            <Text style={{ color: '#94A3B8', textAlign: 'center', marginBottom: 20, fontSize: 13 }}>
              {t("onboardSubtitle")}
            </Text>

            <View style={styles.onboardingItem}>
              <Text style={styles.onboardingIcon}>🔥</Text>
              <View style={{ flex: 1 }}>
                <Text style={styles.onboardingTitle}>{t("onboardStreakHead")}</Text>
                <Text style={styles.onboardingDesc}>{t("onboardStreakBody")}</Text>
              </View>
            </View>

            <View style={styles.onboardingItem}>
              <Text style={styles.onboardingIcon}>🎟️</Text>
              <View style={{ flex: 1 }}>
                <Text style={styles.onboardingTitle}>{t("onboardJokerHead")}</Text>
                <Text style={styles.onboardingDesc}>{t("onboardJokerBody")}</Text>
              </View>
            </View>

            <View style={styles.onboardingItem}>
              <Text style={styles.onboardingIcon}>🛡️</Text>
              <View style={{ flex: 1 }}>
                <Text style={styles.onboardingTitle}>{t("onboardGraceHead")}</Text>
                <Text style={styles.onboardingDesc}>{t("onboardGraceBody")}</Text>
              </View>
            </View>

            </ScrollView>
            {/* Button außerhalb der ScrollView: immer sichtbar. flex: undefined, da modalBtnSave für Button-Reihen flex: 1 setzt (in einer Spalte → Höhe 0) */}
            <TouchableOpacity onPress={finishOnboarding} style={[styles.modalBtnSave, { marginTop: 16, flex: undefined, width: '100%', minHeight: 48, justifyContent: 'center' }]}>
              <Text style={styles.btnText}>{t("onboardStart")}</Text>
            </TouchableOpacity>
          </View>
        </View>
      </Modal>

      {/* Migration Modal */}
      <Modal visible={showMigrationModal} transparent animationType="fade">
        <KeyboardAvoidingView behavior={Platform.OS === 'ios' ? 'padding' : 'height'} style={{ flex: 1 }}>
          <View style={styles.modalOverlay}>
            <View style={styles.modalContent}>
              <Text style={styles.modalTitle}>{t("onboardWelcome")}</Text>
              <Text style={{ color: '#CBD5E1', marginBottom: 20, textAlign: 'center' }}>{t("migrationQuestion")}</Text>
              <View style={{ marginBottom: 10 }}><Text style={styles.label}>{t("migrationCurrentStreak")}</Text><TextInput style={[styles.input, { color: 'white' }]} placeholderTextColor="#94A3B8" keyboardType="numeric" value={streak.toString()} onChangeText={(txt) => setStreak(parseInt(txt) || 0)} /></View>
              <View style={{ marginBottom: 20 }}><Text style={styles.label}>{t("migrationJokerCount")}</Text><TextInput style={[styles.input, { color: 'white' }]} placeholderTextColor="#94A3B8" keyboardType="numeric" value={jokers.toString()} onChangeText={(txt) => setJokers(parseInt(txt) || 0)} /></View>
              <TouchableOpacity onPress={() => confirmMigration(false)} style={[styles.migrationBtn, { marginBottom: 10 }]}><Check size={18} color="white" /><Text style={styles.migrationBtnText}>{t("migrationApply")}</Text></TouchableOpacity>
              <TouchableOpacity onPress={skipMigration} style={{ padding: 10, minHeight: 48, alignItems: 'center', justifyContent: 'center' }}><Text style={{ color: '#64748B' }}>{t("onboardSkip")}</Text></TouchableOpacity>
            </View>
          </View>
        </KeyboardAvoidingView>
      </Modal>

      {/* Streak Correction Modal */}
      <Modal visible={showStreakCorrectionModal} transparent animationType="fade" onRequestClose={() => setShowStreakCorrectionModal(false)}>
        <View style={styles.modalOverlay}>
          <View style={styles.modalContent}>
            <Text style={styles.modalTitle}>{t("streakCorrectionTitle")}</Text>
            <Text style={{ color: '#94A3B8', fontSize: 13, textAlign: 'center', marginBottom: 6 }}>
              {t("streakCorrectionCalc", { date: fastingOriginDate ? new Date(`${fastingOriginDate}T12:00:00`).toLocaleDateString(LOCALE) : '–' })} <Text style={{ color: '#FF6D00', fontWeight: 'bold' }}>{streakCorrectionValue}</Text> {t("dayPlural")}
            </Text>
            <Text style={{ color: '#64748B', fontSize: 12, textAlign: 'center', marginBottom: 16 }}>
              {t("streakCorrectionHint")}
            </Text>
            <TextInput
              style={[styles.input, { color: 'white', fontSize: 22, textAlign: 'center', marginBottom: 20 }]}
              keyboardType="numeric"
              value={streakCorrectionValue}
              onChangeText={setStreakCorrectionValue}
              placeholderTextColor="#64748B"
              autoFocus
              selectTextOnFocus
            />
            <View style={styles.modalButtons}>
              <TouchableOpacity onPress={() => { setShowStreakCorrectionModal(false); setStreakCorrectionValue(''); }} style={styles.modalBtnCancel}>
                <Text style={styles.btnText}>{t("btnCancel")}</Text>
              </TouchableOpacity>
              <TouchableOpacity
                onPress={() => {
                  const v = parseInt(streakCorrectionValue);
                  if (!v || v <= 0) { Alert.alert(t("alertErrorTitle"), t("alertInvalidNumberMsg")); return; }
                  const yesterday = new Date();
                  yesterday.setDate(yesterday.getDate() - 1);
                  const yesterdayStr = getLocalYYYYMMDD(yesterday);
                  setStreak(v);
                  setLongestStreak(prev => Math.max(prev, v));
                  setLastSuccessDate(yesterdayStr);
                  setShowStreakCorrectionModal(false);
                  setStreakCorrectionValue('');
                  Alert.alert(t("alertCorrectedTitle"), t("alertCorrectedMsg", { days: v }));
                }}
                style={[styles.modalBtnSave, { backgroundColor: '#FF1744' }]}
              >
                <Text style={styles.btnText}>{t("btnSet")}</Text>
              </TouchableOpacity>
            </View>
          </View>
        </View>
      </Modal>

      {/* Backup Modal */}
      <Modal visible={showBackupModal} transparent animationType="slide" onRequestClose={() => setShowBackupModal(false)}>
        <View style={styles.modalOverlay}>
          <View style={styles.modalContent}>
            <Text style={styles.modalTitle}>{t("backupModalTitle")}</Text>
            <Text style={{ color: '#94A3B8', fontSize: 13, marginBottom: 24, lineHeight: 20, textAlign: 'center' }}>
              {t("backupShareInfo")}{'\n\n'}
              {t("backupRestoreHint")}
            </Text>
            <TouchableOpacity onPress={handleExportData} style={[styles.modalBtnSave, { flex: undefined, width: '100%', marginBottom: 12, backgroundColor: '#1D4ED8', flexDirection: 'row', gap: 8, justifyContent: 'center' }]}>
              <Text style={styles.btnText}>{t("btnExportShareFull")}</Text>
            </TouchableOpacity>
            <TouchableOpacity onPress={handleImportData} style={[styles.modalBtnSave, { flex: undefined, width: '100%', marginBottom: 20, backgroundColor: '#B91C1C', flexDirection: 'row', gap: 8, justifyContent: 'center' }]}>
              <Text style={styles.btnText}>{t("btnPickBackup")}</Text>
            </TouchableOpacity>
            <TouchableOpacity onPress={() => setShowBackupModal(false)} style={[styles.modalBtnCancel, { flex: undefined, width: '100%' }]}>
              <Text style={styles.btnText}>{t("btnClose")}</Text>
            </TouchableOpacity>
          </View>
        </View>
      </Modal>

      {/* CUSTOM TAB BAR */}
      {view !== 'settings' && (
        <View style={[styles.tabBar, { paddingBottom: insets.bottom + 8 }]}>
          <NavBarItem active={view === 'stats'}   label={t("tabStats")}   Icon={BarChart2} onPress={() => setView('stats')} />
          <NavBarItem active={view === 'timer'}   label={t("tabHome")}    Icon={Flame}     onPress={() => setView('timer')} />
          <NavBarItem active={view === 'history'} label={t("tabHistory")} Icon={History}   onPress={() => setView('history')} />
        </View>
      )}

    </SafeAreaView>
  );
}

const styles = StyleSheet.create({
  container: { flex: 1, backgroundColor: '#0F172A' },
  header: { flexDirection: 'row', justifyContent: 'space-between', alignItems: 'flex-start', paddingHorizontal: 20, paddingBottom: 10, paddingTop: Platform.OS === 'android' ? 60 : 20 },
  headerLogoContainer: { flexDirection: 'row', alignItems: 'center', gap: 12 },
  logoIcon: { backgroundColor: 'rgba(255, 109, 0, 0.15)', padding: 8, borderRadius: 12, borderWidth: 1, borderColor: 'rgba(255, 109, 0, 0.3)' },
  headerTitleMain: { color: '#F87332', fontSize: 30, fontWeight: '900', letterSpacing: 1, includeFontPadding: false },
  headerTitleSub: { color: '#E1f6f1', fontSize: 14, fontWeight: 'bold', letterSpacing: 4.5, textTransform: 'uppercase', marginTop: -4 },
  headerControlsColumn: { flexDirection: 'column', gap: 12, alignItems: 'center' },
  headerButton: { padding: 10, minWidth: 48, minHeight: 48, alignItems: 'center', justifyContent: 'center', backgroundColor: '#1E293B', borderRadius: 12, borderColor: '#334155', borderWidth: 1 },
  statsContainer: { flexDirection: 'row', paddingHorizontal: 20, gap: 10, marginBottom: 18, marginTop: 16 },
  statBox: { flex: 1, backgroundColor: 'rgba(31, 41, 55, 0.8)', padding: 12, borderRadius: 16, flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', gap: 10, borderColor: '#334155', borderWidth: 1 },
  statLabel: { color: '#94A3B8', fontSize: 10, fontWeight: 'bold' },
  statValue: { color: 'white', fontSize: 18, fontWeight: 'bold' },
  statUnit: { fontSize: 10, fontWeight: 'normal', color: '#64748B' },
  content: { paddingHorizontal: 20, paddingBottom: 50 },
  timerContainer: { alignItems: 'center', paddingHorizontal: 20 },
  circleContainer: { position: 'relative', marginVertical: 14, alignItems: 'center', justifyContent: 'center' },
  circleTextContainer: { position: 'absolute', alignItems: 'center', justifyContent: 'center' },
  circleLabel: { color: '#94A3B8', fontSize: 12, textTransform: 'uppercase', letterSpacing: 1.667, marginBottom: 5 },
  circleTime: { color: 'white', fontSize: 42, fontWeight: 'bold', fontVariant: ['tabular-nums'] },
  circleSub: { color: '#FF8A65', fontSize: 14, marginTop: 5 },
  targetContainer: { width: '100%', backgroundColor: '#1E293B', borderRadius: 24, padding: 16, marginBottom: 18, borderColor: '#334155', borderWidth: 1 },
  targetTitle: { color: '#94A3B8', textAlign: 'center', fontSize: 10, fontWeight: 'bold', letterSpacing: 2, marginBottom: 10 },
  targetControls: { flexDirection: 'row', justifyContent: 'space-between', alignItems: 'center', paddingHorizontal: 10 },
  controlBtn: { padding: 10, minWidth: 48, minHeight: 48, alignItems: 'center', justifyContent: 'center', backgroundColor: '#334155', borderRadius: 8 },
  targetDisplay: { alignItems: 'center' },
  targetValue: { color: 'white', fontSize: 24, fontWeight: 'bold' },
  targetCycle: { color: '#94A3B8', fontSize: 12 },
  mainBtn: { width: '80%', padding: 16, borderRadius: 24, flexDirection: 'row', justifyContent: 'center', alignItems: 'center', gap: 10, marginBottom: 18 },
  btnStart: { backgroundColor: '#FF6D00', shadowColor: '#FF6D00', shadowOffset: { width: 0, height: 6 }, shadowOpacity: 0.4, shadowRadius: 12, elevation: 8 },
  btnStop: { backgroundColor: '#1E293B', borderColor: '#334155', borderWidth: 1, shadowColor: '#FF5252', shadowOffset: { width: 0, height: 4 }, shadowOpacity: 0.2, shadowRadius: 8, elevation: 4 },
  btnEating: { backgroundColor: 'rgba(0, 230, 118, 0.1)', borderColor: 'rgba(0, 230, 118, 0.3)', borderWidth: 1 },
  mainBtnText: { fontSize: 18, fontWeight: 'bold' },
  jokerBtn: { flexDirection: 'row', alignItems: 'center', gap: 8, minHeight: 48, backgroundColor: 'rgba(217, 70, 239, 0.1)', paddingHorizontal: 16, paddingVertical: 10, borderRadius: 8, borderColor: 'rgba(217, 70, 239, 0.2)', borderWidth: 1 },
  jokerBtnText: { color: '#D946EF', fontWeight: 'bold', fontSize: 14 },
  startTimeContainer: { marginTop: 10, alignItems: 'center', width: '100%' },
  displayStartContainer: { flexDirection: 'row', alignItems: 'center', gap: 8 },
  startTimeText: { color: '#64748B', fontSize: 14 },
  editIcon: { padding: 4, minWidth: 48, minHeight: 48, alignItems: 'center', justifyContent: 'center' },
  editStartContainer: { flexDirection: 'row', alignItems: 'center', backgroundColor: '#1E293B', padding: 8, borderRadius: 12, width: '100%', justifyContent: 'space-between' },
  iconBtn: { padding: 4 },
  historyHeaderBar: { flexDirection: 'row', justifyContent: 'space-between', alignItems: 'center', marginBottom: 10, paddingHorizontal: 20 },
  historyTitle: { color: 'white', fontSize: 24, fontWeight: 'bold' },
  addBtn: { flexDirection: 'row', alignItems: 'center', gap: 5, minHeight: 44, backgroundColor: '#1E293B', paddingHorizontal: 12, paddingVertical: 8, borderRadius: 8, borderColor: '#334155', borderWidth: 1 },
  addBtnText: { color: 'white', fontSize: 12, fontWeight: 'bold' },
  editHistoryBtn: { padding: 12, minWidth: 48, minHeight: 48, alignItems: 'center', justifyContent: 'center', backgroundColor: 'rgba(55, 65, 81, 0.8)', borderRadius: 8, marginLeft: 8 },
  historyItem: { backgroundColor: '#1E293B', padding: 16, borderRadius: 16, flexDirection: 'row', justifyContent: 'space-between', alignItems: 'center', marginBottom: 10, borderColor: '#334155', borderWidth: 1 },
  jokerItem: { backgroundColor: 'rgba(88, 28, 135, 0.2)', borderColor: 'rgba(217, 70, 239, 0.3)' },
  row: { flexDirection: 'row', alignItems: 'center', gap: 8 },
  historyDuration: { color: '#CBD5E1', fontSize: 16, fontWeight: 'bold' },
  historyDate: { color: '#64748B', fontSize: 12 },
  jokerText: { color: '#E879F9', fontWeight: 'bold' },
  statsCard: { backgroundColor: '#1E293B', borderRadius: 16, padding: 16, marginBottom: 12, borderColor: '#334155', borderWidth: 1 },
  statsCardTitle: { color: '#69F0AE', fontSize: 16, fontWeight: 'bold', marginLeft: 8 },
  statsGrid: { flexDirection: 'row', flexWrap: 'wrap', marginTop: 14, gap: 10 },
  statGridItem: { flex: 1, minWidth: '40%', backgroundColor: '#0F172A', borderRadius: 10, padding: 12, alignItems: 'center' },
  statGridValue: { color: 'white', fontSize: 24, fontWeight: 'bold' },
  statGridLabel: { color: '#64748B', fontSize: 12, marginTop: 2, textAlign: 'center' },
  nerdyStatsSection: { marginTop: 16 },
  sectionHeader: { flexDirection: 'row', justifyContent: 'space-between', alignItems: 'center', paddingVertical: 12, paddingHorizontal: 4, marginBottom: 2, letterSpacing: 2 },
  sectionHeaderText: { color: 'white', fontSize: 15, fontWeight: 'bold', marginLeft: 8 },
  collapsibleCard: { backgroundColor: '#1E293B', borderRadius: 20, padding: 14, marginBottom: 4, borderColor: '#334155', borderWidth: 1 },
  sectionDivider: { height: 1, backgroundColor: '#1E293B', marginVertical: 6, borderRadius: 1 },
  onboardingItem: { flexDirection: 'row', alignItems: 'flex-start', gap: 12, marginBottom: 16, backgroundColor: '#0F172A', borderRadius: 10, padding: 12 },
  onboardingIcon: { fontSize: 24, marginTop: 2 },
  onboardingTitle: { color: 'white', fontWeight: 'bold', fontSize: 14, marginBottom: 4 },
  onboardingDesc: { color: '#94A3B8', fontSize: 12, lineHeight: 18 },
  jokerStatusBox: { backgroundColor: '#1E293B', padding: 15, borderRadius: 12, borderColor: '#334155', borderWidth: 1, marginBottom: 12 },
  jokerStatusHeader: { flexDirection: 'row', alignItems: 'center', marginBottom: 10, gap: 10 },
  jokerStatusTitle: { color: '#FBBF24', fontSize: 16, fontWeight: 'bold' },
  progressBarBg: { height: 8, backgroundColor: '#334155', borderRadius: 4, marginBottom: 10 },
  progressBarFill: { height: '100%', backgroundColor: '#FBBF24', borderRadius: 4 },
  jokerStatusText: { color: '#94A3B8', fontSize: 12 },
  settingsContainer: { flex: 1, padding: 20 },
  settingsHeader: { color: 'white', fontSize: 28, fontWeight: 'bold' },
  settingSection: { backgroundColor: '#1E293B', borderRadius: 20, padding: 16, marginBottom: 20 },
  sectionHeaderRow: { flexDirection: 'row', justifyContent: 'space-between', alignItems: 'center', marginBottom: 15 },
  sectionTitle: { color: '#94A3B8', fontSize: 14, fontWeight: 'bold', textTransform: 'uppercase', letterSpacing: 1, marginBottom: 15 },
  settingRow: { flexDirection: 'row', justifyContent: 'space-between', alignItems: 'center', marginBottom: 15 },
  settingLabel: { color: '#CBD5E1', fontSize: 16 },
  settingInput: { backgroundColor: '#0F172A', color: 'white', padding: 8, borderRadius: 8, width: 80, textAlign: 'center' },
  timeSelectBtn: { backgroundColor: '#0F172A', padding: 10, minHeight: 48, justifyContent: 'center', borderRadius: 8, width: 90, alignItems: 'center' },
  timeSelectText: { color: 'white', fontWeight: 'bold', fontSize: 16 },
  testBtn: { flexDirection: 'row', alignItems: 'center', justifyContent: 'center', gap: 8, marginTop: 10, padding: 10, minHeight: 48, backgroundColor: 'rgba(249, 115, 22, 0.1)', borderRadius: 8 },
  testBtnText: { color: '#FF6D00', fontWeight: 'bold' },
  lockedRow: { flexDirection: 'row', justifyContent: 'space-between', marginBottom: 8 },
  tabBar: { flexDirection: 'row', backgroundColor: '#1A2436', position: 'absolute', bottom: 0, left: 0, right: 0, alignItems: 'stretch', borderTopLeftRadius: 28, borderTopRightRadius: 28, elevation: 3 },
  migrationBtn: { backgroundColor: '#059669', padding: 12, borderRadius: 8, flexDirection: 'row', alignItems: 'center', justifyContent: 'center', gap: 8, marginTop: 10 },
  migrationBtnText: { color: 'white', fontWeight: 'bold' },
  vacationBtn: { padding: 12, borderRadius: 8, alignItems: 'center', marginTop: 10 },
  vacationBtnText: { color: 'white', fontWeight: 'bold' },
  vacationStatus: { color: '#00E5FF', textAlign: 'center', marginTop: 10, fontSize: 12 },
  infoText: { color: '#94A3B8', fontSize: 12, fontStyle: 'italic', marginBottom: 10 },
  vacationBanner: { backgroundColor: 'rgba(0, 229, 255, 0.6)', padding: 10, borderRadius: 8, marginBottom: 20, width: '100%', alignItems: 'center', borderColor: '#00E5FF', borderWidth: 1 },
  vacationBannerText: { color: 'white', fontWeight: 'bold', textShadowColor: 'rgba(0, 0, 0, 0.3)', textShadowOffset: { width: 0, height: 1 }, textShadowRadius: 2 },
  windowInfo: { flexDirection: 'row', alignItems: 'center', marginBottom: 15, backgroundColor: '#334155', paddingHorizontal: 12, paddingVertical: 6, borderRadius: 20 },
  windowInfoText: { color: '#CBD5E1', fontSize: 12 },
  modalOverlay: { flex: 1, backgroundColor: 'rgba(0,0,0,0.85)', justifyContent: 'center', alignItems: 'center' },
  modalContent: { backgroundColor: '#1E293B', width: '90%', borderRadius: 20, padding: 20, borderColor: '#334155', borderWidth: 1, elevation: 10 },
  modalTitle: { color: '#FF8A65', fontSize: 20, fontWeight: 'bold', marginBottom: 20, textAlign: 'center' },
  label: { color: '#94A3B8', fontSize: 12, marginBottom: 5, textAlign: 'center', textTransform: 'uppercase', letterSpacing: 1.5 },
  input: { backgroundColor: '#0F172A', borderRadius: 8, padding: 10, color: 'white', borderWidth: 1, borderColor: '#334155' },
  modalButtons: { flexDirection: 'row', gap: 10, marginTop: 20 },
  modalBtnCancel: { flex: 1, backgroundColor: '#334155', padding: 12, borderRadius: 8, alignItems: 'center' },
  modalBtnSave: { flex: 1, backgroundColor: '#FF6D00', padding: 12, borderRadius: 8, alignItems: 'center' },
  btnText: { color: 'white', fontWeight: 'bold' },
});
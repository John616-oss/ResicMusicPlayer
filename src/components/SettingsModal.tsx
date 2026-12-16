import React, { useRef, useState } from 'react';
import { Download, FolderPlus, RotateCcw, SlidersHorizontal, Trash2, Upload, X } from 'lucide-react';
import type {
  AccentColor,
  AppSettings,
  CornerShapeStyle,
  FontStyleProfile,
  NowPlayingLayout,
  RepeatMode,
  Song,
  VinylSkin,
} from '../types/music';
import type { ArtworkPalette } from '../utils/artworkPalette';
import { EQ_FREQUENCIES, EQ_PRESETS, clampEqGain, formatBytes, getEqPresetBands } from '../utils/musicEngine';
import {
  CORNER_SHAPE_CONFIG,
  FONT_PROFILE_CONFIG,
  getAccentTokens,
} from '../utils/themeTokens';

type SettingsSection =
  | 'audio'
  | 'playback'
  | 'appearance'
  | 'local'
  | 'storage'
  | 'backup'
  | 'about';

interface SettingsModalProps {
  isOpen: boolean;
  initialSection?: SettingsSection;
  settings: AppSettings;
  adaptivePalette?: ArtworkPalette | null;
  currentSong?: Song | null;
  storageBytes: number;
  songsCount: number;
  onClose: () => void;
  onUpdateSettings: (updater: (prev: AppSettings) => AppSettings) => void;
  onRescanLocal: () => void;
  onClearCache: () => void;
  onExportBackup: () => void;
  onImportBackup: (jsonText: string) => { ok: boolean; message: string };
}

const SECTIONS: { id: SettingsSection; label: string }[] = [
  { id: 'audio', label: 'Audio & EQ' },
  { id: 'playback', label: 'Playback' },
  { id: 'appearance', label: 'Appearance' },
  { id: 'local', label: 'Local Music' },
  { id: 'storage', label: 'Storage' },
  { id: 'backup', label: 'Backup & Restore' },
  { id: 'about', label: 'About' },
];

export const SettingsModal: React.FC<SettingsModalProps> = ({
  isOpen,
  initialSection = 'audio',
  settings,
  adaptivePalette,
  currentSong,
  storageBytes,
  songsCount,
  onClose,
  onUpdateSettings,
  onRescanLocal,
  onClearCache,
  onExportBackup,
  onImportBackup,
}) => {
  const accent = getAccentTokens(settings.accentColor);
  const importInputRef = useRef<HTMLInputElement | null>(null);

  const [section, setSection] = useState<SettingsSection>(initialSection);
  const [folderInput, setFolderInput] = useState('');
  const [backupFeedback, setBackupFeedback] = useState<string | null>(null);

  // Sync initialSection when opened from Equalizer shortcut
  React.useEffect(() => {
    if (isOpen) {
      setSection(initialSection);
    }
  }, [isOpen, initialSection]);

  if (!isOpen) return null;

  const eq = settings.equalizer;

  const setEqBand = (index: number, val: number) => {
    onUpdateSettings((prev) => {
      const nextBands = [...prev.equalizer.bands] as [number, number, number, number, number];
      nextBands[index] = clampEqGain(val);
      return {
        ...prev,
        equalizer: {
          ...prev.equalizer,
          preset: 'Custom',
          bands: nextBands,
        },
      };
    });
  };

  const applyPreset = (presetName: string) => {
    onUpdateSettings((prev) => ({
      ...prev,
      equalizer: {
        ...prev.equalizer,
        preset: presetName,
        bands: getEqPresetBands(presetName),
      },
    }));
  };

  const addExcludedFolder = () => {
    const trimmed = folderInput.trim();
    if (!trimmed) return;
    onUpdateSettings((prev) => ({
      ...prev,
      excludedFolders: Array.from(new Set([...prev.excludedFolders, trimmed])),
    }));
    setFolderInput('');
  };

  const handleImportFile = async (file: File) => {
    const text = await file.text();
    const res = onImportBackup(text);
    setBackupFeedback(res.message);
  };

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-label="ReSic Settings"
      className="fixed inset-0 z-50 bg-black/85 backdrop-blur-xl flex items-center justify-center p-3 sm:p-6"
    >
      <div className="w-full max-w-4xl max-h-[90vh] rounded-3xl border border-white/15 bg-zinc-950 flex flex-col overflow-hidden shadow-2xl">
        {/* Header */}
        <div className="flex items-center justify-between px-6 py-4 border-b border-white/10">
          <div className="flex items-center gap-2.5">
            <SlidersHorizontal className={`w-5 h-5 ${accent.text}`} />
            <h2 className="font-display text-lg font-semibold text-white">Settings & Audio</h2>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close Settings"
            className="min-h-[40px] min-w-[40px] flex items-center justify-center rounded-full hover:bg-white/10 text-zinc-300 hover:text-white"
          >
            <X className="w-5 h-5" />
          </button>
        </div>

        {/* Body */}
        <div className="flex-1 flex flex-col md:flex-row overflow-hidden">
          {/* Sidebar / Top Nav */}
          <nav
            aria-label="Settings sections"
            className="flex md:flex-col gap-1 p-3 border-b md:border-b-0 md:border-r border-white/10 overflow-x-auto md:w-56 shrink-0"
          >
            {SECTIONS.map((s) => {
              const active = section === s.id;
              return (
                <button
                  key={s.id}
                  type="button"
                  onClick={() => setSection(s.id)}
                  className={`min-h-[40px] px-3.5 py-2 rounded-xl text-xs sm:text-sm font-medium text-left transition-colors whitespace-nowrap shrink-0 ${
                    active
                      ? 'bg-white text-black'
                      : 'text-zinc-400 hover:text-white hover:bg-white/[0.06]'
                  }`}
                >
                  {s.label}
                </button>
              );
            })}
          </nav>

          {/* Content Panel */}
          <div className="flex-1 overflow-y-auto p-5 sm:p-6 space-y-6">
            {section === 'audio' && (
              <div className="space-y-6">
                <div className="flex items-center justify-between gap-4">
                  <div>
                    <h3 className="text-base font-semibold text-white">5-Band Equalizer</h3>
                    <p className="text-xs text-zinc-400">
                      Real-time Web Audio API BiquadFilter chain
                    </p>
                  </div>
                  <button
                    type="button"
                    role="switch"
                    aria-checked={eq.enabled}
                    onClick={() =>
                      onUpdateSettings((prev) => ({
                        ...prev,
                        equalizer: { ...prev.equalizer, enabled: !prev.equalizer.enabled },
                      }))
                    }
                    className={`min-h-[36px] px-4 rounded-full text-xs font-semibold transition-colors ${
                      eq.enabled ? accent.bg : 'bg-white/10 text-zinc-300'
                    }`}
                  >
                    {eq.enabled ? 'Enabled' : 'Bypassed'}
                  </button>
                </div>

                {/* EQ Presets */}
                <div className="flex flex-wrap gap-2">
                  {Object.keys(EQ_PRESETS).map((presetName) => {
                    const active = eq.preset === presetName;
                    return (
                      <button
                        key={presetName}
                        type="button"
                        onClick={() => applyPreset(presetName)}
                        aria-pressed={active}
                        className={`min-h-[36px] px-3.5 rounded-xl text-xs font-medium ${
                          active
                            ? 'bg-white text-black font-semibold'
                            : 'bg-white/[0.06] text-zinc-300 hover:bg-white/12'
                        }`}
                      >
                        {presetName}
                      </button>
                    );
                  })}
                </div>

                {/* 5-Band Sliders */}
                <div className="grid grid-cols-1 sm:grid-cols-5 gap-3 p-4 rounded-2xl bg-white/[0.03] border border-white/8">
                  {EQ_FREQUENCIES.map((freq, idx) => (
                    <div key={freq} className="space-y-2">
                      <div className="flex items-center justify-between sm:flex-col sm:items-center gap-1">
                        <label htmlFor={`eq-band-${freq}`} className="text-xs font-medium text-zinc-300">
                          {freq >= 1000 ? `${(freq / 1000).toFixed(1)} kHz` : `${freq} Hz`}
                        </label>
                        <span className="text-xs font-mono tabular-nums text-zinc-400">
                          {eq.bands[idx] > 0 ? `+${eq.bands[idx]}` : eq.bands[idx]} dB
                        </span>
                      </div>
                      <input
                        id={`eq-band-${freq}`}
                        type="range"
                        min={-12}
                        max={12}
                        step={0.5}
                        disabled={!eq.enabled}
                        value={eq.bands[idx]}
                        onChange={(e) => setEqBand(idx, Number(e.target.value))}
                        className="w-full accent-white cursor-pointer"
                      />
                    </div>
                  ))}
                </div>

                {/* Bass Boost, Virtualizer, Speed, Balance */}
                <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
                  <div className="p-4 rounded-2xl bg-white/[0.03] border border-white/8 space-y-2">
                    <div className="flex justify-between text-xs">
                      <span className="text-zinc-300 font-medium">Bass Boost (85 Hz Shelf)</span>
                      <span className="font-mono tabular-nums text-zinc-400">{eq.bassBoost}%</span>
                    </div>
                    <input
                      type="range"
                      min={0}
                      max={100}
                      value={eq.bassBoost}
                      onChange={(e) =>
                        onUpdateSettings((prev) => ({
                          ...prev,
                          equalizer: { ...prev.equalizer, bassBoost: Number(e.target.value) },
                        }))
                      }
                      aria-label="Bass Boost"
                      className="w-full accent-white"
                    />
                  </div>

                  <div className="p-4 rounded-2xl bg-white/[0.03] border border-white/8 space-y-2">
                    <div className="flex justify-between text-xs">
                      <span className="text-zinc-300 font-medium">Spatial Virtualizer</span>
                      <span className="font-mono tabular-nums text-zinc-400">{eq.virtualizer}%</span>
                    </div>
                    <input
                      type="range"
                      min={0}
                      max={100}
                      value={eq.virtualizer}
                      onChange={(e) =>
                        onUpdateSettings((prev) => ({
                          ...prev,
                          equalizer: { ...prev.equalizer, virtualizer: Number(e.target.value) },
                        }))
                      }
                      aria-label="Spatial Virtualizer"
                      className="w-full accent-white"
                    />
                  </div>

                  <div className="p-4 rounded-2xl bg-white/[0.03] border border-white/8 space-y-2">
                    <div className="flex justify-between text-xs">
                      <span className="text-zinc-300 font-medium">Playback Speed</span>
                      <span className="font-mono tabular-nums text-zinc-400">{eq.playbackSpeed.toFixed(2)}x</span>
                    </div>
                    <input
                      type="range"
                      min={0.5}
                      max={2.0}
                      step={0.05}
                      value={eq.playbackSpeed}
                      onChange={(e) =>
                        onUpdateSettings((prev) => ({
                          ...prev,
                          equalizer: { ...prev.equalizer, playbackSpeed: Number(e.target.value) },
                        }))
                      }
                      aria-label="Playback Speed"
                      className="w-full accent-white"
                    />
                  </div>

                  <div className="p-4 rounded-2xl bg-white/[0.03] border border-white/8 space-y-2">
                    <div className="flex justify-between text-xs">
                      <span className="text-zinc-300 font-medium">Stereo Balance</span>
                      <span className="font-mono tabular-nums text-zinc-400">
                        {eq.balance === 0 ? 'Center' : eq.balance < 0 ? `L ${Math.abs(Math.round(eq.balance * 100))}%` : `R ${Math.round(eq.balance * 100)}%`}
                      </span>
                    </div>
                    <input
                      type="range"
                      min={-1}
                      max={1}
                      step={0.05}
                      value={eq.balance}
                      onChange={(e) =>
                        onUpdateSettings((prev) => ({
                          ...prev,
                          equalizer: { ...prev.equalizer, balance: Number(e.target.value) },
                        }))
                      }
                      aria-label="Stereo Balance"
                      className="w-full accent-white"
                    />
                  </div>
                </div>

                {/* Audio Output Info */}
                <div className="p-4 rounded-2xl bg-white/[0.03] border border-white/8 text-xs text-zinc-400 space-y-1">
                  <p className="font-medium text-zinc-200">Audio Engine Capabilities</p>
                  <p>
                    Pipeline: Web Audio API StereoPanner + 5-Band BiquadFilter · Supported Local Formats: MP3, FLAC, WAV, M4A, AAC, OGG, Opus
                  </p>
                </div>
              </div>
            )}

            {section === 'playback' && (
              <div className="space-y-4">
                <h3 className="text-base font-semibold text-white">Playback Behavior</h3>
                {(
                  [
                    ['autoPlay', 'Auto-play when selecting tracks'],
                    ['resumeLastPlayed', 'Resume last played song on startup'],
                    ['gaplessPlayback', 'Gapless playback transitions'],
                    ['defaultShuffle', 'Start queues with shuffle enabled'],
                  ] as const
                ).map(([key, label]) => (
                  <label
                    key={key}
                    className="flex items-center justify-between gap-4 p-4 rounded-2xl bg-white/[0.03] border border-white/8 cursor-pointer"
                  >
                    <span className="text-sm text-zinc-200">{label}</span>
                    <input
                      type="checkbox"
                      checked={settings[key]}
                      onChange={(e) =>
                        onUpdateSettings((prev) => ({ ...prev, [key]: e.target.checked }))
                      }
                      className="w-5 h-5 accent-white rounded"
                    />
                  </label>
                ))}

                <div className="p-4 rounded-2xl bg-white/[0.03] border border-white/8 space-y-2">
                  <div className="flex justify-between text-sm">
                    <span className="text-zinc-200">Crossfade Duration</span>
                    <span className="font-mono tabular-nums text-zinc-400">{settings.crossfadeSec}s</span>
                  </div>
                  <input
                    type="range"
                    min={0}
                    max={12}
                    step={1}
                    value={settings.crossfadeSec}
                    onChange={(e) =>
                      onUpdateSettings((prev) => ({ ...prev, crossfadeSec: Number(e.target.value) }))
                    }
                    aria-label="Crossfade Duration"
                    className="w-full accent-white"
                  />
                </div>

                <div className="p-4 rounded-2xl bg-white/[0.03] border border-white/8 flex items-center justify-between gap-4">
                  <span className="text-sm text-zinc-200">Default Repeat Behavior</span>
                  <select
                    value={settings.defaultRepeat}
                    onChange={(e) =>
                      onUpdateSettings((prev) => ({
                        ...prev,
                        defaultRepeat: e.target.value as RepeatMode,
                      }))
                    }
                    className="min-h-[40px] px-3 rounded-xl bg-black border border-white/15 text-sm text-white"
                  >
                    <option value="off">Off</option>
                    <option value="all">Repeat All</option>
                    <option value="one">Repeat One</option>
                  </select>
                </div>
              </div>
            )}

            {section === 'appearance' && (
              <div className="space-y-5">
                <div className="flex items-center justify-between gap-3">
                  <h3 className="text-base font-semibold text-white">Appearance & Theme</h3>
                  <span className="text-xs text-zinc-400">
                    {FONT_PROFILE_CONFIG[settings.fontStyle].label} · {CORNER_SHAPE_CONFIG[settings.cornerStyle].label}
                  </span>
                </div>

                {/* Live Theme & Surface Preview Card */}
                <div className="p-4 rounded-2xl bg-white/[0.04] border border-white/10 flex items-center justify-between gap-4">
                  <div className="flex items-center gap-3 min-w-0">
                    <div
                      className="w-12 h-12 rounded-xl overflow-hidden border border-white/15 shrink-0 flex items-center justify-center"
                      style={{
                        backgroundColor:
                          settings.accentColor === 'adaptive'
                            ? adaptivePalette?.vibrantAccent ?? '#8b5cf6'
                            : settings.accentColor === 'blue'
                              ? '#0ea5e9'
                              : settings.accentColor === 'silver'
                                ? '#f4f4f5'
                                : '#8b5cf6',
                      }}
                    >
                      {currentSong?.artwork ? (
                        <img
                          src={currentSong.artwork}
                          alt={currentSong.album}
                          referrerPolicy="no-referrer"
                          className="w-full h-full object-cover"
                        />
                      ) : (
                        <span className="font-display font-bold text-sm text-white">Aa</span>
                      )}
                    </div>
                    <div className="min-w-0">
                      <p className="font-display text-sm font-semibold text-white truncate">
                        {currentSong ? currentSong.title : 'Studio Reference Preview'}
                      </p>
                      <p className="text-xs text-zinc-400 truncate">
                        {currentSong ? `${currentSong.artist} · Live Theme` : 'Typography, shape & accent preview'}
                      </p>
                    </div>
                  </div>
                  <div className="flex items-center gap-2 shrink-0">
                    <span
                      aria-hidden="true"
                      className={`w-3.5 h-3.5 rounded-full ${accent.bar}`}
                    />
                    <span className={`px-3 py-1.5 rounded-xl text-xs font-semibold ${accent.bg}`}>
                      Sample CTA
                    </span>
                  </div>
                </div>

                <label className="flex items-center justify-between gap-4 p-4 rounded-2xl bg-white/[0.03] border border-white/8 cursor-pointer">
                  <div>
                    <p className="text-sm text-zinc-200">Pure Black AMOLED Canvas</p>
                    <p className="text-xs text-zinc-400">Uses #000000 background instead of charcoal</p>
                  </div>
                  <input
                    type="checkbox"
                    checked={settings.pureBlackAmoled}
                    onChange={(e) =>
                      onUpdateSettings((prev) => ({ ...prev, pureBlackAmoled: e.target.checked }))
                    }
                    className="w-5 h-5 accent-white"
                  />
                </label>

                <label className="flex items-center justify-between gap-4 p-4 rounded-2xl bg-white/[0.03] border border-white/8 cursor-pointer">
                  <span className="text-sm text-zinc-200">Dynamic Album Artwork Background</span>
                  <input
                    type="checkbox"
                    checked={settings.dynamicArtworkBackground}
                    onChange={(e) =>
                      onUpdateSettings((prev) => ({
                        ...prev,
                        dynamicArtworkBackground: e.target.checked,
                      }))
                    }
                    className="w-5 h-5 accent-white"
                  />
                </label>

                <label className="flex items-center justify-between gap-4 p-4 rounded-2xl bg-white/[0.03] border border-white/8 cursor-pointer">
                  <span className="text-sm text-zinc-200">Smooth Vinyl, Reel & Motion Animations</span>
                  <input
                    type="checkbox"
                    checked={settings.animationsEnabled}
                    onChange={(e) =>
                      onUpdateSettings((prev) => ({ ...prev, animationsEnabled: e.target.checked }))
                    }
                    className="w-5 h-5 accent-white"
                  />
                </label>

                <div className="p-4 rounded-2xl bg-white/[0.03] border border-white/8 space-y-2">
                  <div className="flex justify-between text-sm">
                    <span className="text-zinc-200">Glass Surface Intensity</span>
                    <span className="font-mono tabular-nums text-zinc-400">{settings.glassIntensity}%</span>
                  </div>
                  <input
                    type="range"
                    min={20}
                    max={100}
                    value={settings.glassIntensity}
                    onChange={(e) =>
                      onUpdateSettings((prev) => ({
                        ...prev,
                        glassIntensity: Number(e.target.value),
                      }))
                    }
                    aria-label="Glass Surface Intensity"
                    className="w-full accent-white"
                  />
                </div>

                {/* Accent Color Theme including Adaptive Album Cover */}
                <div className="p-4 rounded-2xl bg-white/[0.03] border border-white/8 space-y-3">
                  <div>
                    <p className="text-sm text-zinc-200">Accent Color</p>
                    <p className="text-xs text-zinc-400">
                      Adaptive automatically matches the playing song&apos;s cover art
                    </p>
                  </div>
                  <div className="flex flex-wrap gap-2">
                    {(
                      [
                        { id: 'violet', label: 'Violet', dot: '#8b5cf6' },
                        { id: 'blue', label: 'Blue', dot: '#0ea5e9' },
                        { id: 'silver', label: 'Silver', dot: '#e4e4e7' },
                        {
                          id: 'adaptive',
                          label: 'Adaptive',
                          dot: adaptivePalette?.vibrantAccent ?? '#f43f5e',
                        },
                      ] as { id: AccentColor; label: string; dot: string }[]
                    ).map((c) => (
                      <button
                        key={c.id}
                        type="button"
                        onClick={() => onUpdateSettings((prev) => ({ ...prev, accentColor: c.id }))}
                        className={`min-h-[42px] px-4 rounded-xl text-xs font-semibold inline-flex items-center gap-2 whitespace-nowrap ${
                          settings.accentColor === c.id
                            ? 'bg-white text-black'
                            : 'bg-white/[0.06] text-zinc-300 hover:bg-white/10'
                        }`}
                      >
                        <span
                          aria-hidden="true"
                          className="w-3 h-3 rounded-full border border-black/30 shrink-0"
                          style={{ backgroundColor: c.dot }}
                        />
                        <span>{c.label}</span>
                      </button>
                    ))}
                  </div>
                </div>

                {/* Custom Typography Profile */}
                <div className="p-4 rounded-2xl bg-white/[0.03] border border-white/8 space-y-3">
                  <div>
                    <p className="text-sm text-zinc-200">Font Style</p>
                    <p className="text-xs text-zinc-400">
                      Switches heading display voice and body legibility
                    </p>
                  </div>
                  <div className="grid grid-cols-2 gap-2">
                    {(['modern', 'editorial', 'geometric', 'mono'] as FontStyleProfile[]).map((f) => {
                      const meta = FONT_PROFILE_CONFIG[f];
                      const selected = settings.fontStyle === f;
                      return (
                        <button
                          key={f}
                          type="button"
                          onClick={() => onUpdateSettings((prev) => ({ ...prev, fontStyle: f }))}
                          className={`min-h-[52px] px-3.5 py-2.5 rounded-xl text-left border transition-colors ${
                            selected
                              ? 'bg-white text-black border-white'
                              : 'bg-white/[0.05] text-zinc-200 border-white/8 hover:bg-white/10'
                          }`}
                        >
                          <p
                            className="text-xs font-semibold truncate"
                            style={{ fontFamily: meta.display }}
                          >
                            {meta.label}
                          </p>
                          <p
                            className={`text-[11px] truncate ${
                              selected ? 'text-zinc-700' : 'text-zinc-400'
                            }`}
                          >
                            {meta.description}
                          </p>
                        </button>
                      );
                    })}
                  </div>
                </div>

                {/* Card & Artwork Corner Geometry */}
                <div className="p-4 rounded-2xl bg-white/[0.03] border border-white/8 space-y-3">
                  <div>
                    <p className="text-sm text-zinc-200">Card &amp; Cover Corners</p>
                    <p className="text-xs text-zinc-400">
                      Adjusts corner roundness across cards, artwork, and buttons
                    </p>
                  </div>
                  <div className="grid grid-cols-2 sm:grid-cols-4 gap-2">
                    {(['sharp', 'balanced', 'rounded', 'ultra'] as CornerShapeStyle[]).map((cs) => {
                      const meta = CORNER_SHAPE_CONFIG[cs];
                      const selected = settings.cornerStyle === cs;
                      return (
                        <button
                          key={cs}
                          type="button"
                          onClick={() =>
                            onUpdateSettings((prev) => ({ ...prev, cornerStyle: cs }))
                          }
                          className={`min-h-[44px] px-3 py-2 text-xs font-semibold inline-flex items-center justify-center gap-2 border transition-colors whitespace-nowrap ${
                            selected
                              ? 'bg-white text-black border-white'
                              : 'bg-white/[0.06] text-zinc-300 border-white/8 hover:bg-white/10'
                          }`}
                          style={{ borderRadius: meta.xxl }}
                        >
                          <span
                            aria-hidden="true"
                            className={`w-3.5 h-3.5 border-2 ${
                              selected ? 'border-black' : 'border-zinc-400'
                            }`}
                            style={{ borderRadius: meta.xl }}
                          />
                          <span>{meta.label}</span>
                        </button>
                      );
                    })}
                  </div>
                </div>

                {/* Expanded 5-Mode Player Appearance */}
                <div className="p-4 rounded-2xl bg-white/[0.03] border border-white/8 space-y-3">
                  <p className="text-sm text-zinc-200">Player Appearance</p>
                  <div className="flex flex-wrap gap-2">
                    {(
                      [
                        { id: 'classic', label: 'Classic Immersion' },
                        { id: 'vinyl', label: 'Vinyl Play' },
                        { id: 'cassette', label: 'Retro Cassette' },
                        { id: 'minimal', label: 'Minimal Focus' },
                        { id: 'fullscreen', label: 'Full-Screen Dynamic' },
                      ] as { id: NowPlayingLayout; label: string }[]
                    ).map((l) => (
                      <button
                        key={l.id}
                        type="button"
                        onClick={() =>
                          onUpdateSettings((prev) => ({ ...prev, nowPlayingLayout: l.id }))
                        }
                        className={`min-h-[42px] px-4 rounded-xl text-xs font-semibold whitespace-nowrap ${
                          settings.nowPlayingLayout === l.id
                            ? 'bg-white text-black'
                            : 'bg-white/[0.06] text-zinc-300 hover:bg-white/10'
                        }`}
                      >
                        {l.label}
                      </button>
                    ))}
                  </div>
                </div>

                {/* Vinyl Disc Skins */}
                <div className="p-4 rounded-2xl bg-white/[0.03] border border-white/8 space-y-3">
                  <div>
                    <p className="text-sm text-zinc-200">Vinyl Disc Skin</p>
                    <p className="text-xs text-zinc-400">
                      Choose the platter &amp; disc finish used in Vinyl Play
                    </p>
                  </div>
                  <div className="grid grid-cols-2 sm:grid-cols-4 gap-2">
                    {(
                      [
                        { id: 'black', label: 'Studio Black', swatch: '#141118' },
                        { id: 'gold', label: 'Gold Edition', swatch: '#D4AF37' },
                        { id: 'ice', label: 'Frosted Ice', swatch: '#BAE6FD' },
                        { id: 'neon', label: 'Neon Rim', swatch: '#FF2E93' },
                      ] as { id: VinylSkin; label: string; swatch: string }[]
                    ).map((skin) => (
                      <button
                        key={skin.id}
                        type="button"
                        onClick={() =>
                          onUpdateSettings((prev) => ({ ...prev, vinylSkin: skin.id }))
                        }
                        className={`min-h-[42px] px-3 rounded-xl text-xs font-semibold inline-flex items-center justify-center gap-2 whitespace-nowrap ${
                          settings.vinylSkin === skin.id
                            ? 'bg-white text-black'
                            : 'bg-white/[0.06] text-zinc-300 hover:bg-white/10'
                        }`}
                      >
                        <span
                          aria-hidden="true"
                          className="w-3 h-3 rounded-full border border-white/30 shrink-0"
                          style={{ backgroundColor: skin.swatch }}
                        />
                        <span>{skin.label}</span>
                      </button>
                    ))}
                  </div>
                </div>
              </div>
            )}

            {section === 'local' && (
              <div className="space-y-5">
                <div className="flex items-center justify-between">
                  <div>
                    <h3 className="text-base font-semibold text-white">Local Music Library</h3>
                    <p className="text-xs text-zinc-400">{songsCount} tracks indexed</p>
                  </div>
                  <button
                    type="button"
                    onClick={onRescanLocal}
                    className={`min-h-[40px] px-4 rounded-xl text-xs font-semibold inline-flex items-center gap-2 ${accent.bg}`}
                  >
                    <RotateCcw className="w-3.5 h-3.5" />
                    <span>Open Local Scanner</span>
                  </button>
                </div>

                <div className="p-4 rounded-2xl bg-white/[0.03] border border-white/8 space-y-3">
                  <p className="text-sm font-medium text-white">Excluded Folders</p>
                  <div className="flex gap-2">
                    <input
                      type="text"
                      value={folderInput}
                      onChange={(e) => setFolderInput(e.target.value)}
                      placeholder="e.g. Podcasts, WhatsApp Audio"
                      className="flex-1 min-h-[40px] px-3 rounded-xl bg-black border border-white/15 text-sm text-white"
                    />
                    <button
                      type="button"
                      onClick={addExcludedFolder}
                      className="min-h-[40px] px-4 rounded-xl bg-white/10 hover:bg-white/15 text-xs font-medium text-white inline-flex items-center gap-1.5"
                    >
                      <FolderPlus className="w-4 h-4" />
                      <span>Exclude</span>
                    </button>
                  </div>
                  {settings.excludedFolders.length === 0 ? (
                    <p className="text-xs text-zinc-500">No excluded folders configured.</p>
                  ) : (
                    <div className="space-y-1.5">
                      {settings.excludedFolders.map((folder) => (
                        <div
                          key={folder}
                          className="flex items-center justify-between px-3 py-2 rounded-xl bg-black/50 text-xs text-zinc-200"
                        >
                          <span>{folder}</span>
                          <button
                            type="button"
                            onClick={() =>
                              onUpdateSettings((prev) => ({
                                ...prev,
                                excludedFolders: prev.excludedFolders.filter((f) => f !== folder),
                              }))
                            }
                            aria-label={`Remove excluded folder ${folder}`}
                            className="text-zinc-400 hover:text-rose-400"
                          >
                            <Trash2 className="w-3.5 h-3.5" />
                          </button>
                        </div>
                      ))}
                    </div>
                  )}
                </div>
              </div>
            )}

            {section === 'storage' && (
              <div className="space-y-4">
                <h3 className="text-base font-semibold text-white">Storage & Cache</h3>
                <div className="p-5 rounded-2xl bg-white/[0.03] border border-white/8 flex items-center justify-between">
                  <div>
                    <p className="text-sm font-medium text-white">Local App Data & History</p>
                    <p className="text-xs text-zinc-400 mt-0.5">
                      Includes playlists, preferences, and playback telemetry
                    </p>
                  </div>
                  <span className="font-mono tabular-nums text-sm font-semibold text-white">
                    {formatBytes(storageBytes)}
                  </span>
                </div>
                <button
                  type="button"
                  onClick={onClearCache}
                  className="min-h-[44px] px-5 rounded-xl border border-rose-500/30 bg-rose-500/10 hover:bg-rose-500/20 text-sm font-medium text-rose-300"
                >
                  Clear Search & Temporary Cache
                </button>
              </div>
            )}

            {section === 'backup' && (
              <div className="space-y-5">
                <h3 className="text-base font-semibold text-white">Backup & Restore</h3>
                <p className="text-xs text-zinc-400">
                  Export your playlists, favorites, and equalizer settings to JSON, or restore from a previous backup.
                </p>

                <div className="flex flex-wrap gap-3">
                  <button
                    type="button"
                    onClick={onExportBackup}
                    className={`min-h-[44px] px-5 rounded-xl text-sm font-semibold inline-flex items-center gap-2 ${accent.bg}`}
                  >
                    <Download className="w-4 h-4" />
                    <span>Export Backup JSON</span>
                  </button>

                  <input
                    ref={importInputRef}
                    type="file"
                    accept="application/json,.json"
                    className="hidden"
                    onChange={(e) => {
                      const file = e.target.files?.[0];
                      if (file) void handleImportFile(file);
                      e.target.value = '';
                    }}
                  />
                  <button
                    type="button"
                    onClick={() => importInputRef.current?.click()}
                    className="min-h-[44px] px-5 rounded-xl border border-white/15 bg-white/[0.06] hover:bg-white/12 text-sm font-medium text-white inline-flex items-center gap-2"
                  >
                    <Upload className="w-4 h-4" />
                    <span>Import Backup JSON</span>
                  </button>
                </div>

                {backupFeedback && (
                  <p role="status" className="text-xs text-zinc-200 p-3 rounded-xl bg-white/[0.05] border border-white/10">
                    {backupFeedback}
                  </p>
                )}
              </div>
            )}

            {section === 'about' && (
              <div className="space-y-4 text-sm text-zinc-300">
                <h3 className="text-base font-semibold text-white">About ReSic</h3>
                <div className="p-4 rounded-2xl bg-white/[0.03] border border-white/8 space-y-2">
                  <p className="text-white font-medium">ReSic Music Player · v1.0.0</p>
                  <p className="text-xs text-zinc-400">
                    Minimalist dark-glass music experience engineered with local file scanning, hardware-grade EQ, 3 Now Playing layouts, and policy-compliant YouTube Data API v3 discovery.
                  </p>
                </div>
                <div className="p-4 rounded-2xl bg-white/[0.03] border border-white/8 space-y-1 text-xs text-zinc-400">
                  <p className="text-zinc-200 font-medium">Privacy & Media Policy</p>
                  <p>
                    Local audio files stay strictly on your device. Online video discovery uses official YouTube Data API v3 metadata and embedded players without extracting or downloading streams.
                  </p>
                </div>
              </div>
            )}
          </div>
        </div>
      </div>
    </div>
  );
};

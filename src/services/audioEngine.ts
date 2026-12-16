import type { EqualizerSettings, Song } from '../types/music';
import { EQ_FREQUENCIES } from '../utils/musicEngine';

type TimeCallback = (currentTimeSec: number, durationSec: number) => void;
type EndedCallback = () => void;
type StreamErrorCallback = (song: Song, reason: string) => void;

function usesHtmlAudio(song: Song | null): boolean {
  if (!song) return false;
  return (
    song.sourceKind === 'local-file' ||
    song.sourceKind === 'audius' ||
    song.sourceKind === 'jamendo' ||
    song.sourceKind === 'licensed-stream'
  );
}

function isRemoteAudioStream(song: Song | null): boolean {
  if (!song) return false;
  return (
    song.sourceKind === 'audius' ||
    song.sourceKind === 'jamendo' ||
    song.sourceKind === 'licensed-stream'
  );
}

export class ReSicAudioEngine {
  private ctx: AudioContext | null = null;
  private audioEl: HTMLAudioElement | null = null;
  /** Standard <audio> element without crossOrigin/WebAudio tainting for reliable remote & lockscreen playback */
  private directAudioEl: HTMLAudioElement | null = null;
  private usingDirectAudio = false;
  private triedDirectFallbackForSrc: string | null = null;

  private mediaSource: MediaElementAudioSourceNode | null = null;
  private eqNodes: BiquadFilterNode[] = [];
  private bassNode: BiquadFilterNode | null = null;
  private virtualizerDelay: DelayNode | null = null;
  private virtualizerGain: GainNode | null = null;
  private pannerNode: StereoPannerNode | null = null;
  private analyserNode: AnalyserNode | null = null;
  private analyserBins: Uint8Array<ArrayBuffer> | null = null;
  private masterGain: GainNode | null = null;
  private synthGain: GainNode | null = null;

  private currentSong: Song | null = null;
  private isPlayingState = false;
  private wantsPlayback = false;
  private synthPositionSec = 0;
  private synthTimer: number | null = null;
  private synthStepIndex = 0;
  private lastTickMs = 0;

  private onTimeUpdate: TimeCallback = () => {};
  private onEnded: EndedCallback = () => {};
  private onStreamError: StreamErrorCallback = () => {};
  private eqSettings: EqualizerSettings;
  private volumeLevel = 0.85;

  constructor(initialEq: EqualizerSettings) {
    this.eqSettings = initialEq;
  }

  public setCallbacks(
    onTimeUpdate: TimeCallback,
    onEnded: EndedCallback,
    onStreamError?: StreamErrorCallback
  ) {
    this.onTimeUpdate = onTimeUpdate;
    this.onEnded = onEnded;
    if (onStreamError) {
      this.onStreamError = onStreamError;
    }
  }

  private directUnlocked = false;

  private isWebAudioDspActive(): boolean {
    return this.eqSettings.enabled || Math.abs(this.eqSettings.balance) > 0.01;
  }

  /**
   * Synchronously warm up AudioContext and prime directAudioEl inside the user's tap/click
   * BEFORE any async stream lookup runs so mobile browsers never drop audio permissions.
   */
  public unlock() {
    if (typeof window === 'undefined') return;
    const direct = this.ensureDirectAudioElement();
    if (!this.directUnlocked && !this.usingDirectAudio && !direct.src) {
      this.directUnlocked = true;
      // 1-sample silent PCM WAV (44 bytes) unlocks HTMLAudioElement on Chrome/Safari during user tap
      const silentWav =
        'data:audio/wav;base64,UklGRiQAAABXQVZFZm10IBAAAAABAAEAQB8AAEAfAAABAAgAZGF0YQAAAAA=';
      direct.src = silentWav;
      void direct
        .play()
        .then(() => {
          if (direct.src === silentWav && !this.wantsPlayback) {
            direct.pause();
          }
        })
        .catch(() => {});
    }
    try {
      const ctx = this.ensureContext();
      if (ctx.state === 'suspended') {
        void ctx.resume().catch(() => {});
      }
    } catch {
      // ignore unlock errors if AudioContext is unavailable
    }
  }

  private ensureDirectAudioElement(): HTMLAudioElement {
    if (this.directAudioEl) return this.directAudioEl;
    const el = new Audio();
    el.preload = 'auto';
    el.volume = this.volumeLevel;
    el.muted = false;
    el.playbackRate = this.eqSettings.playbackSpeed;

    el.addEventListener('timeupdate', () => {
      if (this.usingDirectAudio && usesHtmlAudio(this.currentSong)) {
        const dur =
          Number.isFinite(el.duration) && el.duration > 0
            ? el.duration
            : this.currentSong?.duration ?? 0;
        this.onTimeUpdate(el.currentTime, dur);
      }
    });

    el.addEventListener('loadedmetadata', () => {
      if (this.usingDirectAudio && usesHtmlAudio(this.currentSong)) {
        const dur =
          Number.isFinite(el.duration) && el.duration > 0
            ? el.duration
            : this.currentSong?.duration ?? 0;
        this.onTimeUpdate(el.currentTime, dur);
      }
    });

    el.addEventListener('ended', () => {
      if (this.usingDirectAudio && usesHtmlAudio(this.currentSong)) {
        this.isPlayingState = false;
        this.wantsPlayback = false;
        this.onEnded();
      }
    });

    el.addEventListener('error', () => {
      if (el.src.startsWith('data:')) return;
      if (this.usingDirectAudio && this.currentSong) {
        this.isPlayingState = false;
        this.wantsPlayback = false;
        this.onStreamError(
          this.currentSong,
          'Stream link expired or became temporarily unreachable.'
        );
      }
    });

    this.directAudioEl = el;
    return el;
  }

  private getActiveAudioElement(): HTMLAudioElement | null {
    return this.usingDirectAudio ? this.directAudioEl : this.audioEl;
  }

  private async resumeContextSafely(): Promise<boolean> {
    if (!this.ctx) return false;
    if (this.ctx.state === 'running') return true;
    try {
      await Promise.race([
        this.ctx.resume(),
        new Promise<void>((resolve) => window.setTimeout(resolve, 250)),
      ]);
    } catch {
      // ignore resume errors
    }
    return (this.ctx.state as AudioContextState) === 'running';
  }

  private async switchToDirectAudioFallback(
    src: string,
    resumeSec: number,
    shouldPlay: boolean
  ): Promise<boolean> {
    if (this.triedDirectFallbackForSrc === src && this.usingDirectAudio) {
      return false;
    }
    this.triedDirectFallbackForSrc = src;
    this.audioEl?.pause();
    this.usingDirectAudio = true;

    const direct = this.ensureDirectAudioElement();
    const sameSource = direct.src === src;
    if (!sameSource) {
      direct.src = src;
    }
    direct.muted = false;
    direct.volume = this.volumeLevel;
    direct.playbackRate = this.eqSettings.playbackSpeed;
    if (!sameSource || Math.abs((direct.currentTime || 0) - resumeSec) > 0.75) {
      if (resumeSec > 0 || sameSource) {
        try {
          direct.currentTime = Math.max(0, resumeSec);
        } catch {
          // ignore seek before metadata
        }
      }
    }

    if (!shouldPlay) {
      direct.pause();
      this.isPlayingState = false;
      return true;
    }

    try {
      await direct.play();
      this.isPlayingState = true;
      this.syncMediaSessionPlaybackState();
      return true;
    } catch {
      this.isPlayingState = false;
      this.wantsPlayback = false;
      this.syncMediaSessionPlaybackState();
      if (this.currentSong) {
        this.onStreamError(
          this.currentSong,
          'Tap Play to allow audio playback in your browser.'
        );
      }
      return false;
    }
  }

  private ensureContext(): AudioContext {
    if (!this.ctx) {
      const AudioCtx =
        window.AudioContext ||
        (window as unknown as { webkitAudioContext: typeof AudioContext }).webkitAudioContext;
      this.ctx = new AudioCtx();

      // If browser suspends AudioContext (for example when locking phone screen),
      // immediately hand off active playback to standalone directAudioEl so sound continues!
      this.ctx.addEventListener('statechange', () => {
        if (
          this.ctx &&
          this.ctx.state !== 'running' &&
          this.wantsPlayback &&
          !this.usingDirectAudio &&
          this.currentSong?.audioUrl &&
          usesHtmlAudio(this.currentSong)
        ) {
          const resumeAt = this.audioEl?.currentTime ?? 0;
          void this.switchToDirectAudioFallback(this.currentSong.audioUrl, resumeAt, true);
        }
      });

      this.eqNodes = EQ_FREQUENCIES.map((freq, idx) => {
        const filter = this.ctx!.createBiquadFilter();
        filter.type =
          idx === 0
            ? 'lowshelf'
            : idx === EQ_FREQUENCIES.length - 1
            ? 'highshelf'
            : 'peaking';
        filter.frequency.value = freq;
        filter.Q.value = 1.1;
        filter.gain.value = 0;
        return filter;
      });

      this.bassNode = this.ctx.createBiquadFilter();
      this.bassNode.type = 'lowshelf';
      this.bassNode.frequency.value = 85;
      this.bassNode.gain.value = 0;

      this.virtualizerDelay = this.ctx.createDelay(0.1);
      this.virtualizerDelay.delayTime.value = 0.014;
      this.virtualizerGain = this.ctx.createGain();
      this.virtualizerGain.gain.value = 0;

      this.pannerNode = this.ctx.createStereoPanner();
      this.analyserNode = this.ctx.createAnalyser();
      this.analyserNode.fftSize = 64;
      this.analyserNode.smoothingTimeConstant = 0.78;
      this.analyserBins = new Uint8Array(this.analyserNode.frequencyBinCount);

      this.masterGain = this.ctx.createGain();
      this.masterGain.gain.value = this.volumeLevel;

      this.synthGain = this.ctx.createGain();
      this.synthGain.gain.value = 0.45;

      for (let i = 0; i < this.eqNodes.length - 1; i += 1) {
        this.eqNodes[i].connect(this.eqNodes[i + 1]);
      }
      this.eqNodes[this.eqNodes.length - 1].connect(this.bassNode);
      this.bassNode.connect(this.pannerNode);
      this.bassNode.connect(this.virtualizerDelay);
      this.virtualizerDelay.connect(this.virtualizerGain);
      this.virtualizerGain.connect(this.pannerNode);

      this.pannerNode.connect(this.analyserNode);
      this.analyserNode.connect(this.masterGain);
      this.masterGain.connect(this.ctx.destination);

      this.synthGain.connect(this.eqNodes[0]);

      this.audioEl = new Audio();
      this.audioEl.crossOrigin = 'anonymous';
      this.audioEl.preload = 'auto';
      this.audioEl.volume = 1;
      this.audioEl.muted = false;

      this.audioEl.addEventListener('timeupdate', () => {
        if (!this.usingDirectAudio && usesHtmlAudio(this.currentSong) && this.audioEl) {
          const dur =
            Number.isFinite(this.audioEl.duration) && this.audioEl.duration > 0
              ? this.audioEl.duration
              : this.currentSong?.duration ?? 0;
          this.onTimeUpdate(this.audioEl.currentTime, dur);
        }
      });

      this.audioEl.addEventListener('loadedmetadata', () => {
        if (!this.usingDirectAudio && usesHtmlAudio(this.currentSong) && this.audioEl) {
          const dur =
            Number.isFinite(this.audioEl.duration) && this.audioEl.duration > 0
              ? this.audioEl.duration
              : this.currentSong?.duration ?? 0;
          this.onTimeUpdate(this.audioEl.currentTime, dur);
        }
      });

      this.audioEl.addEventListener('ended', () => {
        if (!this.usingDirectAudio && usesHtmlAudio(this.currentSong)) {
          this.isPlayingState = false;
          this.wantsPlayback = false;
          this.onEnded();
        }
      });

      this.audioEl.addEventListener('error', () => {
        if (this.usingDirectAudio || !this.currentSong) return;
        const src = this.currentSong.audioUrl;
        if (
          src &&
          src.startsWith('https://') &&
          this.triedDirectFallbackForSrc !== src
        ) {
          const resumeSec = this.audioEl?.currentTime ?? 0;
          const shouldPlay = this.wantsPlayback || this.isPlayingState;
          void this.switchToDirectAudioFallback(src, resumeSec, shouldPlay);
          return;
        }
        this.isPlayingState = false;
        this.wantsPlayback = false;
        this.onStreamError(
          this.currentSong,
          'Stream link expired or became temporarily unreachable.'
        );
      });

      this.mediaSource = this.ctx.createMediaElementSource(this.audioEl);
      this.mediaSource.connect(this.eqNodes[0]);

      this.applyEqualizer(this.eqSettings);
    }
    if (this.ctx.state === 'suspended') {
      void this.ctx.resume().catch(() => {});
    }
    return this.ctx;
  }

  public applyEqualizer(eq: EqualizerSettings) {
    this.eqSettings = eq;
    if (this.directAudioEl) {
      this.directAudioEl.playbackRate = eq.playbackSpeed;
    }
    if (!this.ctx) return;

    this.eqNodes.forEach((node, idx) => {
      node.gain.setTargetAtTime(eq.enabled ? eq.bands[idx] ?? 0 : 0, this.ctx!.currentTime, 0.03);
    });

    if (this.bassNode) {
      const bassDb = eq.enabled ? (eq.bassBoost / 100) * 10 : 0;
      this.bassNode.gain.setTargetAtTime(bassDb, this.ctx.currentTime, 0.03);
    }

    if (this.virtualizerGain) {
      const wet = eq.enabled ? (eq.virtualizer / 100) * 0.28 : 0;
      this.virtualizerGain.gain.setTargetAtTime(wet, this.ctx.currentTime, 0.03);
    }

    if (this.pannerNode) {
      this.pannerNode.pan.setTargetAtTime(eq.balance, this.ctx.currentTime, 0.03);
    }

    if (this.audioEl) {
      this.audioEl.playbackRate = eq.playbackSpeed;
    }
  }

  public setVolume(volume0to1: number) {
    const clamped = Math.max(0, Math.min(1, volume0to1));
    this.volumeLevel = clamped;
    if (this.ctx && this.masterGain) {
      this.masterGain.gain.setTargetAtTime(clamped, this.ctx.currentTime, 0.02);
    }
    if (this.directAudioEl) {
      this.directAudioEl.volume = clamped;
    }
  }

  public getVolume(): number {
    return this.volumeLevel;
  }

  public getFrequencyBands(barCount: number): number[] | null {
    if (!this.analyserNode || !this.analyserBins || !this.isPlayingState) return null;
    if (this.currentSong?.sourceKind === 'youtube-music' || this.usingDirectAudio) return null;
    this.analyserNode.getByteFrequencyData(this.analyserBins);
    const len = this.analyserBins.length;
    if (len === 0) return null;
    const bands: number[] = [];
    let energySum = 0;
    for (let i = 0; i < barCount; i += 1) {
      const binIndex = Math.min(len - 1, Math.floor((i / barCount) * (len * 0.72)));
      const level = this.analyserBins[binIndex] / 255;
      energySum += level;
      bands.push(level);
    }
    return energySum > 0.01 ? bands : null;
  }

  public async setOutputDevice(deviceId: string): Promise<boolean> {
    const sinkTarget = deviceId || '';
    try {
      const ctxWithSink = this.ctx as (AudioContext & { setSinkId?: (id: string) => Promise<void> }) | null;
      if (ctxWithSink?.setSinkId) {
        await ctxWithSink.setSinkId(sinkTarget);
        return true;
      }
      const active = this.getActiveAudioElement() as
        | (HTMLAudioElement & { setSinkId?: (id: string) => Promise<void> })
        | null;
      if (active?.setSinkId) {
        await active.setSinkId(sinkTarget);
        return true;
      }
    } catch {
      return false;
    }
    return false;
  }

  public async loadAndPlay(song: Song, startSec = 0, autoPlay = true): Promise<boolean> {
    this.stopSynthLoop();
    this.currentSong = song;
    this.wantsPlayback = autoPlay;
    this.usingDirectAudio = false;
    this.triedDirectFallbackForSrc = null;

    if (song.sourceKind === 'youtube-music') {
      this.audioEl?.pause();
      this.directAudioEl?.pause();
      this.isPlayingState = autoPlay;
      this.updateMediaSession(song);
      return autoPlay;
    }

    if (usesHtmlAudio(song) && song.audioUrl) {
      this.ensureContext();
      const ctxRunning = await this.resumeContextSafely();

      // For remote streams (Audius/Jamendo): play via standalone directAudioEl whenever
      // custom EQ isn't needed OR AudioContext isn't running, avoiding CORS muting & lockscreen cutoffs!
      const preferDirect =
        !ctxRunning || (isRemoteAudioStream(song) && !this.isWebAudioDspActive());

      if (preferDirect) {
        this.audioEl?.pause();
        const started = await this.switchToDirectAudioFallback(song.audioUrl, startSec, autoPlay);
        this.updateMediaSession(song);
        return started;
      }

      this.directAudioEl?.pause();
      if (this.audioEl) {
        if (this.audioEl.src !== song.audioUrl) {
          this.audioEl.src = song.audioUrl;
        }
        this.audioEl.muted = false;
        this.audioEl.volume = 1;
        this.audioEl.currentTime = Math.max(0, startSec);
        this.audioEl.playbackRate = this.eqSettings.playbackSpeed;
        if (autoPlay) {
          try {
            await this.audioEl.play();
            this.isPlayingState = true;
            this.updateMediaSession(song);
            return true;
          } catch {
            // Fall back cleanly to direct <audio> playback if CORS/WebAudio play fails
            if (song.audioUrl.startsWith('https://') || song.audioUrl.startsWith('blob:')) {
              const recovered = await this.switchToDirectAudioFallback(song.audioUrl, startSec, true);
              this.updateMediaSession(song);
              return recovered;
            }
            this.isPlayingState = false;
            this.wantsPlayback = false;
            this.updateMediaSession(song);
            return false;
          }
        } else {
          this.audioEl.pause();
          this.isPlayingState = false;
          this.updateMediaSession(song);
          return false;
        }
      }
    } else {
      this.audioEl?.pause();
      this.directAudioEl?.pause();
      this.synthPositionSec = Math.max(0, Math.min(startSec, song.duration));
      this.synthStepIndex = 0;
      this.onTimeUpdate(this.synthPositionSec, song.duration);
      if (autoPlay) {
        this.ensureContext();
        await this.resumeContextSafely();
        this.isPlayingState = true;
        this.startSynthLoop();
      } else {
        this.isPlayingState = false;
      }
    }

    this.updateMediaSession(song);
    return this.isPlayingState;
  }

  public async play(): Promise<boolean> {
    if (!this.currentSong) return false;
    this.wantsPlayback = true;
    if (this.currentSong.sourceKind === 'youtube-music') {
      this.isPlayingState = true;
      this.syncMediaSessionPlaybackState();
      return true;
    }
    if (!this.usingDirectAudio) {
      this.ensureContext();
      const running = await this.resumeContextSafely();
      if (!running && this.currentSong.audioUrl && usesHtmlAudio(this.currentSong)) {
        return this.switchToDirectAudioFallback(
          this.currentSong.audioUrl,
          this.audioEl?.currentTime ?? 0,
          true
        );
      }
    }
    const activeEl = this.getActiveAudioElement();
    if (usesHtmlAudio(this.currentSong) && activeEl) {
      try {
        await activeEl.play();
        this.isPlayingState = true;
      } catch {
        if (!this.usingDirectAudio && this.currentSong.audioUrl) {
          return this.switchToDirectAudioFallback(
            this.currentSong.audioUrl,
            activeEl.currentTime ?? 0,
            true
          );
        }
        this.isPlayingState = false;
        this.wantsPlayback = false;
      }
    } else {
      this.isPlayingState = true;
      this.startSynthLoop();
    }
    this.syncMediaSessionPlaybackState();
    return this.isPlayingState;
  }

  public pause() {
    this.wantsPlayback = false;
    this.isPlayingState = false;
    this.audioEl?.pause();
    this.directAudioEl?.pause();
    this.stopSynthLoop();
    this.syncMediaSessionPlaybackState();
  }

  public seek(seconds: number) {
    if (!this.currentSong) return;
    if (this.currentSong.sourceKind === 'youtube-music') return;
    const clamped = Math.max(0, Math.min(seconds, this.currentSong.duration));
    const activeEl = this.getActiveAudioElement();
    if (usesHtmlAudio(this.currentSong) && activeEl) {
      activeEl.currentTime = clamped;
    } else {
      this.synthPositionSec = clamped;
      this.onTimeUpdate(this.synthPositionSec, this.currentSong.duration);
    }
  }

  private startSynthLoop() {
    this.stopSynthLoop();
    if (!this.currentSong) return;
    this.lastTickMs = performance.now();
    const bpm = this.currentSong.synthSeed?.tempoBpm ?? 84;
    const stepMs = Math.max(220, Math.round((60 / bpm / 2) * 1000));
    let nextNoteAt = performance.now();

    this.synthTimer = window.setInterval(() => {
      if (!this.isPlayingState || !this.currentSong) return;
      const now = performance.now();
      const deltaSec = ((now - this.lastTickMs) / 1000) * this.eqSettings.playbackSpeed;
      this.lastTickMs = now;
      this.synthPositionSec += deltaSec;

      if (this.synthPositionSec >= this.currentSong.duration) {
        this.synthPositionSec = this.currentSong.duration;
        this.onTimeUpdate(this.synthPositionSec, this.currentSong.duration);
        this.stopSynthLoop();
        this.isPlayingState = false;
        this.wantsPlayback = false;
        this.onEnded();
        return;
      }

      this.onTimeUpdate(this.synthPositionSec, this.currentSong.duration);

      if (now >= nextNoteAt && this.ctx && this.synthGain && this.ctx.state === 'running') {
        nextNoteAt = now + stepMs / Math.max(0.5, this.eqSettings.playbackSpeed);
        this.triggerSynthVoice(this.currentSong);
      }
    }, 100);
  }

  private triggerSynthVoice(song: Song) {
    if (!this.ctx || !this.synthGain) return;
    const seed = song.synthSeed ?? {
      rootHz: 220,
      scale: [0, 3, 7, 10, 14],
      tempoBpm: 84,
      timbre: 'warm-pad',
    };
    const degree = seed.scale[this.synthStepIndex % seed.scale.length];
    const octaveShift = this.synthStepIndex % 8 === 0 ? 0.5 : 1;
    const freq = seed.rootHz * Math.pow(2, degree / 12) * octaveShift;
    this.synthStepIndex += 1;

    const now = this.ctx.currentTime;
    const osc = this.ctx.createOscillator();
    const env = this.ctx.createGain();
    const filter = this.ctx.createBiquadFilter();

    if (seed.timbre === 'sub-pulse') {
      osc.type = 'triangle';
      filter.type = 'lowpass';
      filter.frequency.setValueAtTime(620, now);
    } else if (seed.timbre === 'analog-keys') {
      osc.type = 'sawtooth';
      filter.type = 'lowpass';
      filter.frequency.setValueAtTime(1100, now);
    } else if (seed.timbre === 'glass-arp') {
      osc.type = 'sine';
      filter.type = 'lowpass';
      filter.frequency.setValueAtTime(2400, now);
    } else {
      osc.type = 'sine';
      filter.type = 'lowpass';
      filter.frequency.setValueAtTime(900, now);
    }

    osc.frequency.setValueAtTime(freq, now);
    const dur = seed.timbre === 'warm-pad' ? 1.4 : 0.75;
    env.gain.setValueAtTime(0.0001, now);
    env.gain.linearRampToValueAtTime(0.14, now + 0.06);
    env.gain.exponentialRampToValueAtTime(0.0001, now + dur);

    osc.connect(filter);
    filter.connect(env);
    env.connect(this.synthGain);

    osc.start(now);
    osc.stop(now + dur + 0.05);
  }

  private stopSynthLoop() {
    if (this.synthTimer !== null) {
      window.clearInterval(this.synthTimer);
      this.synthTimer = null;
    }
  }

  private updateMediaSession(song: Song) {
    if (!('mediaSession' in navigator)) return;
    try {
      navigator.mediaSession.metadata = new MediaMetadata({
        title: song.title,
        artist: song.artist,
        album: song.album,
        artwork: [{ src: song.artwork, sizes: '512x512', type: 'image/jpeg' }],
      });
    } catch {
      // ignore unsupported MediaMetadata environments
    }
    this.syncMediaSessionPlaybackState();
  }

  private syncMediaSessionPlaybackState() {
    if (!('mediaSession' in navigator)) return;
    try {
      navigator.mediaSession.playbackState = this.isPlayingState ? 'playing' : 'paused';
    } catch {
      // ignore
    }
  }

  public registerMediaSessionHandlers(handlers: {
    onPlay: () => void;
    onPause: () => void;
    onNext: () => void;
    onPrev: () => void;
    onSeek: (pos: number) => void;
  }) {
    if (!('mediaSession' in navigator)) return;
    try {
      navigator.mediaSession.setActionHandler('play', handlers.onPlay);
      navigator.mediaSession.setActionHandler('pause', handlers.onPause);
      navigator.mediaSession.setActionHandler('nexttrack', handlers.onNext);
      navigator.mediaSession.setActionHandler('previoustrack', handlers.onPrev);
      navigator.mediaSession.setActionHandler('seekto', (details) => {
        if (typeof details.seekTime === 'number') {
          handlers.onSeek(details.seekTime);
        }
      });
    } catch {
      // ignore unsupported actions
    }
  }

  public dispose() {
    this.wantsPlayback = false;
    this.stopSynthLoop();
    this.audioEl?.pause();
    this.directAudioEl?.pause();
    if (this.ctx) {
      void this.ctx.close();
    }
  }
}

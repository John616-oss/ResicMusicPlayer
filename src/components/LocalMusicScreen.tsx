import React, { useMemo, useRef, useState } from 'react';
import {
  ArrowUpDown,
  FolderSearch,
  Heart,
  Info,
  ListPlus,
  Play,
  Plus,
  Search,
  Shuffle,
  Upload,
} from 'lucide-react';
import type { AccentColor, Playlist, Song, SortField } from '../types/music';
import { filterSongs, formatDuration, sortSongs } from '../utils/musicEngine';
import { getAccentTokens, getGlassStyle } from '../utils/themeTokens';

interface LocalMusicScreenProps {
  songs: Song[];
  playlists: Playlist[];
  favoriteIds: string[];
  currentSongId: string | null;
  excludedFolders: string[];
  includedFolders: string[];
  accentColor: AccentColor;
  glassIntensity: number;
  isScanning: boolean;
  scanMessage: string | null;
  onScanFiles: (files: FileList) => void;
  onPlaySong: (song: Song, queue?: Song[]) => void;
  onPlayAll: (songs: Song[], shuffle: boolean) => void;
  onToggleFavorite: (songId: string) => void;
  onAddToQueue: (song: Song) => void;
  onAddToPlaylist: (playlistId: string, songId: string) => void;
  onInspectSong: (song: Song) => void;
}

const SORT_OPTIONS: { id: SortField; label: string }[] = [
  { id: 'title', label: 'Title' },
  { id: 'artist', label: 'Artist' },
  { id: 'album', label: 'Album' },
  { id: 'addedAt', label: 'Recently Added' },
];

export const LocalMusicScreen: React.FC<LocalMusicScreenProps> = ({
  songs,
  playlists,
  favoriteIds,
  currentSongId,
  excludedFolders,
  includedFolders,
  accentColor,
  glassIntensity,
  isScanning,
  scanMessage,
  onScanFiles,
  onPlaySong,
  onPlayAll,
  onToggleFavorite,
  onAddToQueue,
  onAddToPlaylist,
  onInspectSong,
}) => {
  const accent = getAccentTokens(accentColor);
  const glass = getGlassStyle(glassIntensity);

  const fileInputRef = useRef<HTMLInputElement | null>(null);
  const folderInputRef = useRef<HTMLInputElement | null>(null);

  const [query, setQuery] = useState('');
  const [sortField, setSortField] = useState<SortField>('title');
  const [sortAsc, setSortAsc] = useState(true);
  const [playlistMenuSongId, setPlaylistMenuSongId] = useState<string | null>(null);

  const localSongs = useMemo(() => {
    const filtered = filterSongs(songs, query, excludedFolders, includedFolders);
    return sortSongs(filtered, sortField, sortAsc);
  }, [songs, query, excludedFolders, includedFolders, sortField, sortAsc]);

  const favoriteSet = useMemo(() => new Set(favoriteIds), [favoriteIds]);

  return (
    <div className="space-y-6 pb-40">
      <header className="flex flex-wrap items-center justify-between gap-4 pt-2">
        <div>
          <h1 className="font-display text-2xl sm:text-3xl font-semibold tracking-tight text-white">
            Local Music
          </h1>
          <p className="text-sm text-zinc-400 mt-0.5">
            MP3 · FLAC · WAV · M4A · OGG · Opus · {localSongs.length} tracks indexed
          </p>
        </div>

        <div className="flex flex-wrap items-center gap-2">
          <input
            ref={fileInputRef}
            type="file"
            multiple
            accept=".mp3,.flac,.wav,.m4a,.aac,.ogg,.opus,audio/*"
            className="hidden"
            onChange={(e) => {
              if (e.target.files && e.target.files.length > 0) {
                onScanFiles(e.target.files);
                e.target.value = '';
              }
            }}
          />
          <input
            ref={folderInputRef}
            type="file"
            multiple
            webkitdirectory=""
            className="hidden"
            onChange={(e) => {
              if (e.target.files && e.target.files.length > 0) {
                onScanFiles(e.target.files);
                e.target.value = '';
              }
            }}
          />
          <button
            type="button"
            onClick={() => fileInputRef.current?.click()}
            className="min-h-[44px] inline-flex items-center gap-2 px-4 py-2 rounded-full border border-white/12 bg-white/[0.06] hover:bg-white/12 text-xs sm:text-sm font-medium text-white transition-colors whitespace-nowrap"
          >
            <Upload className="w-4 h-4" />
            <span>Add Audio Files</span>
          </button>
          <button
            type="button"
            onClick={() => folderInputRef.current?.click()}
            className={`min-h-[44px] inline-flex items-center gap-2 px-4 py-2 rounded-full text-xs sm:text-sm font-semibold transition-colors whitespace-nowrap ${accent.bg}`}
          >
            <FolderSearch className="w-4 h-4" />
            <span>{isScanning ? 'Scanning...' : 'Scan Music Folder'}</span>
          </button>
        </div>
      </header>

      {scanMessage && (
        <div
          role="status"
          className="rounded-2xl border border-white/12 px-4 py-3 text-xs sm:text-sm text-zinc-200"
          style={glass}
        >
          {scanMessage}
        </div>
      )}

      {/* Search, Sort & Bulk Playback Controls */}
      <div className="flex flex-col lg:flex-row lg:items-center justify-between gap-3">
        <div className="relative flex-1 max-w-xl">
          <Search className="w-4 h-4 text-zinc-400 absolute left-3.5 top-1/2 -translate-y-1/2 pointer-events-none" />
          <input
            type="search"
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            aria-label="Search local songs"
            placeholder="Filter by title, artist, album, or genre..."
            className="w-full min-h-[44px] pl-10 pr-4 rounded-2xl bg-white/[0.05] border border-white/10 text-sm text-white placeholder:text-zinc-500 focus:outline-none focus:border-white/30"
          />
        </div>

        <div className="flex flex-wrap items-center gap-2">
          <div className="flex items-center gap-1 p-1 rounded-xl bg-white/[0.04] border border-white/8">
            {SORT_OPTIONS.map((opt) => {
              const active = sortField === opt.id;
              return (
                <button
                  key={opt.id}
                  type="button"
                  onClick={() => setSortField(opt.id)}
                  className={`min-h-[36px] px-3 py-1 rounded-lg text-xs font-medium transition-colors whitespace-nowrap ${
                    active ? 'bg-white text-black' : 'text-zinc-400 hover:text-white'
                  }`}
                >
                  {opt.label}
                </button>
              );
            })}
          </div>

          <button
            type="button"
            onClick={() => setSortAsc((v) => !v)}
            aria-label={`Sort order: ${sortAsc ? 'Ascending' : 'Descending'}`}
            className="min-h-[44px] px-3 rounded-xl border border-white/10 bg-white/[0.05] hover:bg-white/10 text-xs font-medium text-zinc-200 inline-flex items-center gap-1.5"
          >
            <ArrowUpDown className="w-3.5 h-3.5" />
            <span>{sortAsc ? 'A–Z' : 'Z–A'}</span>
          </button>

          <button
            type="button"
            onClick={() => onPlayAll(localSongs, false)}
            disabled={localSongs.length === 0}
            className="min-h-[44px] px-4 rounded-xl bg-white text-black hover:bg-zinc-200 disabled:opacity-40 text-xs font-semibold inline-flex items-center gap-1.5 whitespace-nowrap"
          >
            <Play className="w-3.5 h-3.5 fill-current" />
            <span>Play All</span>
          </button>

          <button
            type="button"
            onClick={() => onPlayAll(localSongs, true)}
            disabled={localSongs.length === 0}
            className="min-h-[44px] px-4 rounded-xl border border-white/12 bg-white/[0.06] hover:bg-white/12 disabled:opacity-40 text-xs font-medium text-white inline-flex items-center gap-1.5 whitespace-nowrap"
          >
            <Shuffle className="w-3.5 h-3.5" />
            <span>Shuffle</span>
          </button>
        </div>
      </div>

      {/* Track List */}
      {songs.length === 0 ? (
        <div className="rounded-3xl border border-white/10 p-10 text-center space-y-4" style={glass}>
          <div className="space-y-1.5">
            <p className="text-base font-semibold text-white">No local music imported yet</p>
            <p className="text-sm text-zinc-400 max-w-md mx-auto">
              Import MP3, FLAC, WAV, M4A, or OGG audio files from your device or scan a music folder to listen offline.
            </p>
          </div>
          <div className="flex flex-wrap items-center justify-center gap-2.5 pt-1">
            <button
              type="button"
              onClick={() => fileInputRef.current?.click()}
              className="min-h-[44px] inline-flex items-center gap-2 px-4 py-2 rounded-full border border-white/12 bg-white/[0.06] hover:bg-white/12 text-xs sm:text-sm font-medium text-white transition-colors whitespace-nowrap"
            >
              <Upload className="w-4 h-4" />
              <span>Add Audio Files</span>
            </button>
            <button
              type="button"
              onClick={() => folderInputRef.current?.click()}
              className={`min-h-[44px] inline-flex items-center gap-2 px-4 py-2 rounded-full text-xs sm:text-sm font-semibold transition-colors whitespace-nowrap ${accent.bg}`}
            >
              <FolderSearch className="w-4 h-4" />
              <span>{isScanning ? 'Scanning...' : 'Scan Music Folder'}</span>
            </button>
          </div>
        </div>
      ) : localSongs.length === 0 ? (
        <div className="rounded-3xl border border-white/8 p-10 text-center space-y-3" style={glass}>
          <p className="text-base font-medium text-white">No matching local songs</p>
          <p className="text-sm text-zinc-400">
            Clear your filter or adjust excluded folders in Settings to see your imported tracks.
          </p>
        </div>
      ) : (
        <div className="divide-y divide-white/8 rounded-3xl border border-white/10 overflow-visible" style={glass}>
          {localSongs.map((song) => {
            const isCurrent = song.id === currentSongId;
            const isFav = favoriteSet.has(song.id);
            const showPlMenu = playlistMenuSongId === song.id;

            return (
              <div
                key={song.id}
                className="relative flex items-center gap-3 px-4 py-3 hover:bg-white/[0.04] transition-colors"
              >
                <button
                  type="button"
                  onClick={() => onPlaySong(song, localSongs)}
                  aria-label={`Play ${song.title} by ${song.artist}`}
                  className="flex items-center gap-3.5 flex-1 min-w-0 text-left"
                >
                  <img
                    src={song.artwork}
                    alt={song.album}
                    referrerPolicy="no-referrer"
                    className="w-12 h-12 rounded-xl object-cover border border-white/10 shrink-0"
                  />
                  <div className="min-w-0 flex-1">
                    <p className={`text-sm font-medium truncate ${isCurrent ? accent.text : 'text-white'}`}>
                      {song.title}
                    </p>
                    <p className="text-xs text-zinc-400 truncate mt-0.5">
                      {song.artist} · {song.album} · {song.format}
                    </p>
                  </div>
                </button>

                <span className="hidden sm:inline text-xs font-mono tabular-nums text-zinc-500 mr-1">
                  {formatDuration(song.duration)}
                </span>

                <div className="flex items-center gap-1 shrink-0">
                  <button
                    type="button"
                    onClick={() => onToggleFavorite(song.id)}
                    aria-label={isFav ? `Remove ${song.title} from Favorites` : `Favorite ${song.title}`}
                    className={`min-h-[40px] min-w-[40px] flex items-center justify-center rounded-xl transition-colors ${
                      isFav ? 'text-rose-400 hover:bg-white/10' : 'text-zinc-400 hover:text-white hover:bg-white/10'
                    }`}
                  >
                    <Heart className={`w-4 h-4 ${isFav ? 'fill-current' : ''}`} />
                  </button>

                  <button
                    type="button"
                    onClick={() => onAddToQueue(song)}
                    aria-label={`Add ${song.title} to Queue`}
                    className="min-h-[40px] min-w-[40px] flex items-center justify-center rounded-xl text-zinc-400 hover:text-white hover:bg-white/10 transition-colors"
                  >
                    <ListPlus className="w-4 h-4" />
                  </button>

                  <button
                    type="button"
                    onClick={() => setPlaylistMenuSongId(showPlMenu ? null : song.id)}
                    aria-label={`Add ${song.title} to Playlist`}
                    className="min-h-[40px] min-w-[40px] flex items-center justify-center rounded-xl text-zinc-400 hover:text-white hover:bg-white/10 transition-colors"
                  >
                    <Plus className="w-4 h-4" />
                  </button>

                  <button
                    type="button"
                    onClick={() => onInspectSong(song)}
                    aria-label={`File info for ${song.title}`}
                    className="min-h-[40px] min-w-[40px] flex items-center justify-center rounded-xl text-zinc-400 hover:text-white hover:bg-white/10 transition-colors"
                  >
                    <Info className="w-4 h-4" />
                  </button>
                </div>

                {showPlMenu && (
                  <div className="absolute right-4 top-14 z-30 w-56 rounded-2xl border border-white/15 bg-zinc-950/95 backdrop-blur-2xl p-2 shadow-2xl space-y-1">
                    <p className="px-2.5 py-1 text-[11px] font-medium text-zinc-400">Add to Playlist</p>
                    {playlists.length === 0 ? (
                      <p className="px-2.5 py-2 text-xs text-zinc-500">Create a playlist in Library first.</p>
                    ) : (
                      playlists.map((pl) => (
                        <button
                          key={pl.id}
                          type="button"
                          onClick={() => {
                            onAddToPlaylist(pl.id, song.id);
                            setPlaylistMenuSongId(null);
                          }}
                          className="w-full text-left px-2.5 py-2 rounded-xl text-xs text-white hover:bg-white/10 truncate"
                        >
                          {pl.name}
                        </button>
                      ))
                    )}
                  </div>
                )}
              </div>
            );
          })}
        </div>
      )}
    </div>
  );
};

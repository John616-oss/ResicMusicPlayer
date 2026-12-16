import React from 'react';
import { Play, Trash2, X } from 'lucide-react';
import type { AccentColor, Playlist, Song } from '../types/music';
import { formatBytes, formatDuration } from '../utils/musicEngine';
import { getAccentTokens } from '../utils/themeTokens';

interface PlaylistDetailModalProps {
  playlist: Playlist | null;
  songs: Song[];
  accentColor: AccentColor;
  onClose: () => void;
  onPlaySong: (song: Song, queue: Song[]) => void;
  onRemoveSong: (playlistId: string, songId: string) => void;
}

export const PlaylistDetailModal: React.FC<PlaylistDetailModalProps> = ({
  playlist,
  songs,
  accentColor,
  onClose,
  onPlaySong,
  onRemoveSong,
}) => {
  if (!playlist) return null;

  const accent = getAccentTokens(accentColor);
  const songMap = new Map(songs.map((s) => [s.id, s]));
  const playlistSongs = playlist.songIds
    .map((id) => songMap.get(id))
    .filter((s): s is Song => Boolean(s));

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-label={`Playlist: ${playlist.name}`}
      className="fixed inset-0 z-50 bg-black/80 backdrop-blur-xl flex items-center justify-center p-4"
    >
      <div className="w-full max-w-xl max-h-[82vh] rounded-3xl border border-white/15 bg-zinc-950 flex flex-col overflow-hidden shadow-2xl">
        <div className="flex items-start justify-between gap-4 p-5 border-b border-white/10">
          <div className="min-w-0">
            <h3 className="font-display text-xl font-semibold text-white truncate">{playlist.name}</h3>
            <p className="text-xs text-zinc-400 mt-1">
              {playlistSongs.length} songs · {playlist.description || 'Custom playlist'}
            </p>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close playlist details"
            className="min-h-[40px] min-w-[40px] flex items-center justify-center rounded-full hover:bg-white/10 text-zinc-300"
          >
            <X className="w-5 h-5" />
          </button>
        </div>

        <div className="px-5 py-3 border-b border-white/10 flex items-center justify-between">
          <button
            type="button"
            disabled={playlistSongs.length === 0}
            onClick={() => onPlaySong(playlistSongs[0], playlistSongs)}
            className={`min-h-[40px] px-4 rounded-full text-xs font-semibold inline-flex items-center gap-2 disabled:opacity-40 ${accent.bg}`}
          >
            <Play className="w-3.5 h-3.5 fill-current" />
            <span>Play All</span>
          </button>
        </div>

        <div className="overflow-y-auto divide-y divide-white/8">
          {playlistSongs.length === 0 ? (
            <p className="p-8 text-center text-sm text-zinc-400">
              This playlist is empty. Add songs from Local Music or Now Playing.
            </p>
          ) : (
            playlistSongs.map((song) => (
              <div key={song.id} className="flex items-center gap-3 px-5 py-3 hover:bg-white/[0.04]">
                <button
                  type="button"
                  onClick={() => onPlaySong(song, playlistSongs)}
                  className="flex items-center gap-3 flex-1 min-w-0 text-left"
                >
                  <img
                    src={song.artwork}
                    alt={song.album}
                    referrerPolicy="no-referrer"
                    className="w-10 h-10 rounded-lg object-cover border border-white/10 shrink-0"
                  />
                  <div className="min-w-0">
                    <p className="text-sm font-medium text-white truncate">{song.title}</p>
                    <p className="text-xs text-zinc-400 truncate">
                      {song.artist} · {formatDuration(song.duration)}
                    </p>
                  </div>
                </button>
                <button
                  type="button"
                  onClick={() => onRemoveSong(playlist.id, song.id)}
                  aria-label={`Remove ${song.title} from ${playlist.name}`}
                  className="min-h-[38px] min-w-[38px] flex items-center justify-center rounded-lg text-zinc-400 hover:text-rose-400 hover:bg-white/10"
                >
                  <Trash2 className="w-4 h-4" />
                </button>
              </div>
            ))
          )}
        </div>
      </div>
    </div>
  );
};

interface SongInfoModalProps {
  song: Song | null;
  onClose: () => void;
}

export const SongInfoModal: React.FC<SongInfoModalProps> = ({ song, onClose }) => {
  if (!song) return null;

  const rows = [
    ['Title', song.title],
    ['Artist', song.artist],
    ['Album', song.album],
    ['Genre', song.genre],
    ['Format', song.format],
    ['Duration', formatDuration(song.duration)],
    ['Bitrate', song.bitrate ?? 'Variable / Native'],
    ['Sample Rate', song.sampleRate ?? '44.1 kHz / 48 kHz'],
    ['File Size', formatBytes(song.fileSizeBytes)],
    ['Location', song.folderPath ?? 'Device MediaStore'],
  ];

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-label={`File information for ${song.title}`}
      className="fixed inset-0 z-50 bg-black/80 backdrop-blur-xl flex items-center justify-center p-4"
    >
      <div className="w-full max-w-md rounded-3xl border border-white/15 bg-zinc-950 p-5 space-y-4 shadow-2xl">
        <div className="flex items-center justify-between">
          <h3 className="font-display text-base font-semibold text-white">Audio File Information</h3>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close file info"
            className="min-h-[36px] min-w-[36px] flex items-center justify-center rounded-full hover:bg-white/10 text-zinc-300"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        <div className="divide-y divide-white/8 text-xs">
          {rows.map(([label, value]) => (
            <div key={label} className="flex items-center justify-between gap-4 py-2.5">
              <span className="text-zinc-400">{label}</span>
              <span className="text-zinc-100 font-mono text-right truncate max-w-[230px]">
                {value}
              </span>
            </div>
          ))}
        </div>
      </div>
    </div>
  );
};

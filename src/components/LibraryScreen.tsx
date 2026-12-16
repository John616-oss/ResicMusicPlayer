import React, { useMemo, useState } from 'react';
import { Disc3, Heart, ListMusic, Play, Plus, Trash2 } from 'lucide-react';
import type { AccentColor, ListeningStats, Playlist, Song } from '../types/music';
import { formatDuration } from '../utils/musicEngine';
import { getAccentTokens, getGlassStyle } from '../utils/themeTokens';

type LibrarySectionTab =
  | 'overview'
  | 'favorites'
  | 'playlists'
  | 'recent'
  | 'artists'
  | 'albums'
  | 'genres'
  | 'downloads';

interface LibraryScreenProps {
  songs: Song[];
  playlists: Playlist[];
  favoriteIds: string[];
  recentlyPlayedIds: string[];
  stats: ListeningStats;
  accentColor: AccentColor;
  glassIntensity: number;
  onPlaySong: (song: Song, queue?: Song[]) => void;
  onToggleFavorite: (songId: string) => void;
  onCreatePlaylist: (name: string, description: string) => void;
  onDeletePlaylist: (playlistId: string) => void;
  onOpenPlaylist: (playlist: Playlist) => void;
}

const SECTION_TABS: { id: LibrarySectionTab; label: string }[] = [
  { id: 'overview', label: 'Overview' },
  { id: 'favorites', label: 'Favorites' },
  { id: 'playlists', label: 'Playlists' },
  { id: 'recent', label: 'Recently Played' },
  { id: 'artists', label: 'Artists' },
  { id: 'albums', label: 'Albums' },
  { id: 'genres', label: 'Genres' },
  { id: 'downloads', label: 'Downloads' },
];

export const LibraryScreen: React.FC<LibraryScreenProps> = ({
  songs,
  playlists,
  favoriteIds,
  recentlyPlayedIds,
  stats,
  accentColor,
  glassIntensity,
  onPlaySong,
  onToggleFavorite,
  onCreatePlaylist,
  onDeletePlaylist,
  onOpenPlaylist,
}) => {
  const accent = getAccentTokens(accentColor);
  const glass = getGlassStyle(glassIntensity);

  const [tab, setTab] = useState<LibrarySectionTab>('overview');
  const [newPlaylistName, setNewPlaylistName] = useState('');
  const [newPlaylistDesc, setNewPlaylistDesc] = useState('');
  const [showCreateForm, setShowCreateForm] = useState(false);

  const songMap = useMemo(() => new Map(songs.map((s) => [s.id, s])), [songs]);

  const favoriteSongs = useMemo(
    () => favoriteIds.map((id) => songMap.get(id)).filter((s): s is Song => Boolean(s)),
    [favoriteIds, songMap]
  );

  const recentSongs = useMemo(
    () => recentlyPlayedIds.map((id) => songMap.get(id)).filter((s): s is Song => Boolean(s)),
    [recentlyPlayedIds, songMap]
  );

  const groupedByArtist = useMemo(() => {
    const map = new Map<string, Song[]>();
    songs.forEach((s) => {
      const list = map.get(s.artist) ?? [];
      list.push(s);
      map.set(s.artist, list);
    });
    return Array.from(map.entries());
  }, [songs]);

  const groupedByAlbum = useMemo(() => {
    const map = new Map<string, Song[]>();
    songs.forEach((s) => {
      const list = map.get(s.album) ?? [];
      list.push(s);
      map.set(s.album, list);
    });
    return Array.from(map.entries());
  }, [songs]);

  const groupedByGenre = useMemo(() => {
    const map = new Map<string, Song[]>();
    songs.forEach((s) => {
      const list = map.get(s.genre) ?? [];
      list.push(s);
      map.set(s.genre, list);
    });
    return Array.from(map.entries());
  }, [songs]);

  const localDownloadedSongs = useMemo(() => songs.filter((s) => s.isLocal), [songs]);

  const handleCreateSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    const trimmed = newPlaylistName.trim();
    if (!trimmed) return;
    onCreatePlaylist(trimmed, newPlaylistDesc.trim());
    setNewPlaylistName('');
    setNewPlaylistDesc('');
    setShowCreateForm(false);
  };

  return (
    <div className="space-y-8 pb-40">
      <header className="flex flex-wrap items-center justify-between gap-4 pt-2">
        <div>
          <h1 className="font-display text-2xl sm:text-3xl font-semibold tracking-tight text-white">
            Library
          </h1>
          <p className="text-sm text-zinc-400 mt-0.5">
            Personal listening analytics, collections, and saved music
          </p>
        </div>
        <button
          type="button"
          onClick={() => setShowCreateForm((v) => !v)}
          className={`min-h-[44px] inline-flex items-center gap-2 px-4 py-2 rounded-full text-sm font-medium transition-colors whitespace-nowrap ${accent.bg}`}
        >
          <Plus className="w-4 h-4" />
          <span>New Playlist</span>
        </button>
      </header>

      {/* Personal Listening Statistics Card */}
      <section
        aria-label="Listening Statistics"
        className="rounded-3xl border border-white/10 p-6 space-y-5"
        style={glass}
      >
        <div className="flex items-center justify-between gap-2">
          <h2 className="text-sm font-semibold text-zinc-200">Listening Statistics</h2>
          <span className="text-xs text-zinc-400">Stored locally from playback history</span>
        </div>

        <div className="grid grid-cols-2 lg:grid-cols-4 gap-4">
          <div className="p-4 rounded-2xl bg-white/[0.03] border border-white/8">
            <p className="text-xs text-zinc-400">Listening Time</p>
            <p className="font-mono tabular-nums text-2xl sm:text-3xl font-semibold text-white mt-1">
              {stats.totalMinutes} <span className="text-sm font-normal text-zinc-400">min</span>
            </p>
          </div>
          <div className="p-4 rounded-2xl bg-white/[0.03] border border-white/8">
            <p className="text-xs text-zinc-400">Songs Played</p>
            <p className="font-mono tabular-nums text-2xl sm:text-3xl font-semibold text-white mt-1">
              {stats.totalSongsPlayed}
            </p>
          </div>
          <div className="p-4 rounded-2xl bg-white/[0.03] border border-white/8">
            <p className="text-xs text-zinc-400">Top Artist</p>
            <p className="text-lg font-semibold text-white mt-1 truncate">{stats.topArtist}</p>
          </div>
          <div className="p-4 rounded-2xl bg-white/[0.03] border border-white/8">
            <p className="text-xs text-zinc-400">Top Genre</p>
            <p className="text-lg font-semibold text-white mt-1 truncate">{stats.topGenre}</p>
          </div>
        </div>
      </section>

      {/* Create Playlist Form */}
      {showCreateForm && (
        <form
          onSubmit={handleCreateSubmit}
          className="rounded-2xl border border-white/12 p-5 space-y-4"
          style={glass}
        >
          <h3 className="text-base font-semibold text-white">Create Playlist</h3>
          <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
            <div>
              <label htmlFor="playlist-name-input" className="block text-xs text-zinc-400 mb-1">
                Playlist Name
              </label>
              <input
                id="playlist-name-input"
                type="text"
                required
                value={newPlaylistName}
                onChange={(e) => setNewPlaylistName(e.target.value)}
                placeholder="Late Night Vinyl"
                className="w-full min-h-[44px] px-3.5 rounded-xl bg-black/50 border border-white/12 text-sm text-white placeholder:text-zinc-500 focus:outline-none focus:border-white/35"
              />
            </div>
            <div>
              <label htmlFor="playlist-desc-input" className="block text-xs text-zinc-400 mb-1">
                Description (optional)
              </label>
              <input
                id="playlist-desc-input"
                type="text"
                value={newPlaylistDesc}
                onChange={(e) => setNewPlaylistDesc(e.target.value)}
                placeholder="Ambient and acoustic cuts"
                className="w-full min-h-[44px] px-3.5 rounded-xl bg-black/50 border border-white/12 text-sm text-white placeholder:text-zinc-500 focus:outline-none focus:border-white/35"
              />
            </div>
          </div>
          <div className="flex items-center justify-end gap-2">
            <button
              type="button"
              onClick={() => setShowCreateForm(false)}
              className="min-h-[40px] px-4 py-2 rounded-xl text-xs font-medium text-zinc-300 hover:bg-white/10"
            >
              Cancel
            </button>
            <button
              type="submit"
              className={`min-h-[40px] px-4 py-2 rounded-xl text-xs font-semibold ${accent.bg}`}
            >
              Create Playlist
            </button>
          </div>
        </form>
      )}

      {/* Segmented Section Tabs */}
      <div
        role="tablist"
        aria-label="Library categories"
        className="flex items-center gap-1.5 overflow-x-auto pb-1"
      >
        {SECTION_TABS.map((item) => {
          const isActive = tab === item.id;
          return (
            <button
              key={item.id}
              type="button"
              role="tab"
              aria-selected={isActive}
              onClick={() => setTab(item.id)}
              className={`min-h-[40px] px-4 py-2 rounded-xl text-xs font-medium transition-colors whitespace-nowrap shrink-0 ${
                isActive
                  ? 'bg-white text-black'
                  : 'bg-white/[0.05] text-zinc-300 hover:bg-white/10 hover:text-white'
              }`}
            >
              {item.label}
            </button>
          );
        })}
      </div>

      {/* Overview or Playlists */}
      {(tab === 'overview' || tab === 'playlists') && (
        <section className="space-y-4">
          <div className="flex items-center justify-between">
            <h2 className="font-display text-lg font-semibold text-white">Playlists</h2>
            <span className="text-xs font-mono tabular-nums text-zinc-500">{playlists.length} total</span>
          </div>
          {playlists.length === 0 ? (
            <div className="rounded-2xl border border-white/8 p-8 text-center text-sm text-zinc-400" style={glass}>
              No playlists yet. Tap New Playlist above to organize your music.
            </div>
          ) : (
            <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-4">
              {playlists.map((pl) => (
                <div
                  key={pl.id}
                  className="flex items-center justify-between gap-3 p-4 rounded-2xl border border-white/8"
                  style={glass}
                >
                  <button
                    type="button"
                    onClick={() => onOpenPlaylist(pl)}
                    className="flex items-center gap-3.5 min-w-0 flex-1 text-left"
                  >
                    {pl.artwork ? (
                      <img
                        src={pl.artwork}
                        alt={pl.name}
                        referrerPolicy="no-referrer"
                        className="w-14 h-14 rounded-xl object-cover border border-white/10 shrink-0"
                      />
                    ) : (
                      <div className="w-14 h-14 rounded-xl bg-white/5 border border-white/10 flex items-center justify-center shrink-0">
                        <ListMusic className="w-5 h-5 text-zinc-400" />
                      </div>
                    )}
                    <div className="min-w-0">
                      <p className="text-sm font-semibold text-white truncate">{pl.name}</p>
                      <p className="text-xs text-zinc-400 truncate mt-0.5">
                        {pl.songIds.length} songs · {pl.description || 'Custom collection'}
                      </p>
                    </div>
                  </button>
                  <button
                    type="button"
                    onClick={() => onDeletePlaylist(pl.id)}
                    aria-label={`Delete playlist ${pl.name}`}
                    className="min-h-[40px] min-w-[40px] flex items-center justify-center rounded-xl text-zinc-400 hover:text-rose-400 hover:bg-white/10 transition-colors shrink-0"
                  >
                    <Trash2 className="w-4 h-4" />
                  </button>
                </div>
              ))}
            </div>
          )}
        </section>
      )}

      {/* Favorites */}
      {(tab === 'overview' || tab === 'favorites') && (
        <section className="space-y-3">
          <div className="flex items-center justify-between">
            <h2 className="font-display text-lg font-semibold text-white">Favorites</h2>
            <span className="text-xs font-mono tabular-nums text-zinc-500">{favoriteSongs.length} songs</span>
          </div>
          {favoriteSongs.length === 0 ? (
            <div className="rounded-2xl border border-white/8 p-6 text-sm text-zinc-400" style={glass}>
              Tap the heart icon on any track to keep it in Favorites.
            </div>
          ) : (
            <div className="divide-y divide-white/8 rounded-2xl border border-white/8 overflow-hidden" style={glass}>
              {favoriteSongs.map((song) => (
                <div key={song.id} className="flex items-center gap-3 px-4 py-3 hover:bg-white/[0.04]">
                  <button
                    type="button"
                    onClick={() => onPlaySong(song, favoriteSongs)}
                    className="flex items-center gap-3 flex-1 min-w-0 text-left"
                  >
                    <img
                      src={song.artwork}
                      alt={song.album}
                      referrerPolicy="no-referrer"
                      className="w-11 h-11 rounded-lg object-cover border border-white/10 shrink-0"
                    />
                    <div className="min-w-0">
                      <p className="text-sm font-medium text-white truncate">{song.title}</p>
                      <p className="text-xs text-zinc-400 truncate">
                        {song.artist} · {song.album} · {formatDuration(song.duration)}
                      </p>
                    </div>
                  </button>
                  <button
                    type="button"
                    onClick={() => onToggleFavorite(song.id)}
                    aria-label={`Remove ${song.title} from Favorites`}
                    className="min-h-[44px] min-w-[44px] flex items-center justify-center rounded-xl text-rose-400 hover:bg-white/10"
                  >
                    <Heart className="w-4 h-4 fill-current" />
                  </button>
                </div>
              ))}
            </div>
          )}
        </section>
      )}

      {/* Recently Played */}
      {tab === 'recent' && (
        <section className="space-y-3">
          <h2 className="font-display text-lg font-semibold text-white">Recently Played</h2>
          {recentSongs.length === 0 ? (
            <div className="rounded-2xl border border-white/8 p-6 text-sm text-zinc-400" style={glass}>
              No recently played tracks yet. Play any YouTube Music song or imported local track to populate your history.
            </div>
          ) : (
            <div className="divide-y divide-white/8 rounded-2xl border border-white/8 overflow-hidden" style={glass}>
              {recentSongs.map((song) => (
                <button
                  key={song.id}
                  type="button"
                  onClick={() => onPlaySong(song, recentSongs)}
                  className="w-full flex items-center justify-between gap-3 px-4 py-3 text-left hover:bg-white/[0.04]"
                >
                  <div className="flex items-center gap-3 min-w-0">
                    <img
                      src={song.artwork}
                      alt={song.album}
                      referrerPolicy="no-referrer"
                      className="w-11 h-11 rounded-lg object-cover border border-white/10 shrink-0"
                    />
                    <div className="min-w-0">
                      <p className="text-sm font-medium text-white truncate">{song.title}</p>
                      <p className="text-xs text-zinc-400 truncate">{song.artist} · {song.album}</p>
                    </div>
                  </div>
                  <span className="text-xs font-mono tabular-nums text-zinc-500">
                    {formatDuration(song.duration)}
                  </span>
                </button>
              ))}
            </div>
          )}
        </section>
      )}

      {/* Artists */}
      {tab === 'artists' && (
        groupedByArtist.length === 0 ? (
          <div className="rounded-2xl border border-white/8 p-6 text-sm text-zinc-400" style={glass}>
            No artists yet. Import local music or play tracks on YouTube Music to populate Artists.
          </div>
        ) : (
          <section className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-4">
            {groupedByArtist.map(([artist, artistSongs]) => (
              <button
                key={artist}
                type="button"
                onClick={() => onPlaySong(artistSongs[0], artistSongs)}
                className="flex items-center gap-4 p-4 rounded-2xl border border-white/8 text-left hover:bg-white/[0.06]"
                style={glass}
              >
                <img
                  src={artistSongs[0].artwork}
                  alt={artist}
                  referrerPolicy="no-referrer"
                  className="w-14 h-14 rounded-full object-cover border border-white/15 shrink-0"
                />
                <div className="min-w-0">
                  <p className="text-sm font-semibold text-white truncate">{artist}</p>
                  <p className="text-xs text-zinc-400 mt-0.5">{artistSongs.length} tracks</p>
                </div>
              </button>
            ))}
          </section>
        )
      )}

      {/* Albums */}
      {tab === 'albums' && (
        groupedByAlbum.length === 0 ? (
          <div className="rounded-2xl border border-white/8 p-6 text-sm text-zinc-400" style={glass}>
            No albums yet. Import local audio files or play tracks to organize albums here.
          </div>
        ) : (
          <section className="grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-4 gap-4">
            {groupedByAlbum.map(([album, albumSongs]) => (
              <button
                key={album}
                type="button"
                onClick={() => onPlaySong(albumSongs[0], albumSongs)}
                className="text-left p-3 rounded-2xl border border-white/8 hover:bg-white/[0.06]"
                style={glass}
              >
                <img
                  src={albumSongs[0].artwork}
                  alt={album}
                  referrerPolicy="no-referrer"
                  className="w-full aspect-square rounded-xl object-cover border border-white/10 mb-3"
                />
                <p className="text-sm font-semibold text-white truncate">{album}</p>
                <p className="text-xs text-zinc-400 truncate mt-0.5">
                  {albumSongs[0].artist} · {albumSongs.length} tracks
                </p>
              </button>
            ))}
          </section>
        )
      )}

      {/* Genres */}
      {tab === 'genres' && (
        groupedByGenre.length === 0 ? (
          <div className="rounded-2xl border border-white/8 p-6 text-sm text-zinc-400" style={glass}>
            No genres indexed yet. Import local music or play songs to group by genre.
          </div>
        ) : (
          <section className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-4">
            {groupedByGenre.map(([genre, genreSongs]) => (
              <button
                key={genre}
                type="button"
                onClick={() => onPlaySong(genreSongs[0], genreSongs)}
                className="flex items-center justify-between p-5 rounded-2xl border border-white/8 text-left hover:bg-white/[0.06]"
                style={glass}
              >
                <div className="min-w-0">
                  <p className="text-base font-semibold text-white truncate">{genre}</p>
                  <p className="text-xs text-zinc-400 mt-0.5">{genreSongs.length} tracks</p>
                </div>
                <Play className="w-4 h-4 text-zinc-300 shrink-0" />
              </button>
            ))}
          </section>
        )
      )}

      {/* Downloads / Local Storage Files */}
      {tab === 'downloads' && (
        <section className="space-y-3">
          <div className="flex items-center justify-between">
            <h2 className="font-display text-lg font-semibold text-white">Local & Offline Audio</h2>
            <span className="text-xs font-mono tabular-nums text-zinc-500">
              {localDownloadedSongs.length} files
            </span>
          </div>
          {localDownloadedSongs.length === 0 ? (
            <div className="rounded-2xl border border-white/8 p-6 text-sm text-zinc-400" style={glass}>
              No local music imported yet. Open the Local Music tab to add audio files from your device.
            </div>
          ) : (
            <div className="divide-y divide-white/8 rounded-2xl border border-white/8 overflow-hidden" style={glass}>
              {localDownloadedSongs.map((song) => (
                <button
                  key={song.id}
                  type="button"
                  onClick={() => onPlaySong(song, localDownloadedSongs)}
                  className="w-full flex items-center justify-between gap-3 px-4 py-3 text-left hover:bg-white/[0.04]"
                >
                  <div className="flex items-center gap-3 min-w-0">
                    <Disc3 className="w-5 h-5 text-zinc-400 shrink-0" />
                    <div className="min-w-0">
                      <p className="text-sm font-medium text-white truncate">{song.title}</p>
                      <p className="text-xs text-zinc-400 truncate">
                        {song.artist} · {song.format} · {song.folderPath || 'Device Storage'}
                      </p>
                    </div>
                  </div>
                  <span className="text-xs font-mono tabular-nums text-zinc-500">
                    {formatDuration(song.duration)}
                  </span>
                </button>
              ))}
            </div>
          )}
        </section>
      )}
    </div>
  );
};

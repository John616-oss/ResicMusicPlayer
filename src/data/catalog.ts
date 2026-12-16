import type { OnlineVideoResult, Playlist, Song } from '../types/music';

export const ARTWORK = {
  nocturneGlass: '/src/assets/images/album_nocturne_glass_1797350824627.jpg',
  midnightVinyl: '/src/assets/images/album_midnight_vinyl_1797350826001.jpg',
  arcticEcho: '/src/assets/images/album_arctic_echo_1797350825795.jpg',
  velvetStatic: '/src/assets/images/album_velvet_static_1797350825401.jpg',
  solarisDrift: '/src/assets/images/album_solaris_drift_1797350826516.jpg',
  stageBanner: '/src/assets/images/featured_stage_banner_1797350827069.jpg',
} as const;

export const LEGACY_DEMO_SONG_PREFIX = 'resic-track-';

export function isLegacyDemoSongId(id: string): boolean {
  return id.startsWith(LEGACY_DEMO_SONG_PREFIX);
}

export const INITIAL_SONGS: Song[] = [];

export const INITIAL_PLAYLISTS: Playlist[] = [];

export const TRENDING_SEARCHES = [
  'Top Global Hits',
  'Lo-Fi Beats',
  'Acoustic Session',
  'Chill Electronic',
  'Classic Rock',
  'Late Night Pop',
];

export const CURATED_YOUTUBE_DISCOVERY: OnlineVideoResult[] = [
  {
    id: 'yt-1',
    videoId: 'jfKfPfyJRdk',
    title: 'Lofi Hip Hop Radio — Beats to Relax/Study to',
    channelTitle: 'Lofi Girl',
    thumbnail: ARTWORK.stageBanner,
    publishedAt: 'Official Live Stream',
    durationLabel: 'LIVE',
    category: 'Music Video',
    description: 'Official embedded YouTube stream for chill instrumental listening.',
  },
  {
    id: 'yt-2',
    videoId: '4xDzrJKXOOY',
    title: 'Synthwave Radio — Chill Synth / Retro Beats',
    channelTitle: 'Lofi Girl Synthwave',
    thumbnail: ARTWORK.velvetStatic,
    publishedAt: 'Official Live Stream',
    durationLabel: 'LIVE',
    category: 'Playlist',
    description: 'Retro analog synthwave broadcast via official YouTube player.',
  },
  {
    id: 'yt-3',
    videoId: '5qap5aO4i9A',
    title: 'Ambient Space & Deep Focus Soundscapes',
    channelTitle: 'Ambient Worlds',
    thumbnail: ARTWORK.solarisDrift,
    publishedAt: 'HD Audio Visual',
    durationLabel: '1:12:40',
    category: 'Song',
    description: 'Atmospheric nocturnal soundscapes via official YouTube embed.',
  },
  {
    id: 'yt-4',
    videoId: 'lTRiuFIWV54',
    title: '1 A.M Study Session — Late Night Vinyl',
    channelTitle: 'Lofi Records',
    thumbnail: ARTWORK.midnightVinyl,
    publishedAt: 'Album Showcase',
    durationLabel: '54:18',
    category: 'Artist',
    description: 'Curated late night instrumental vinyl mix on YouTube.',
  },
];

import type { OnlineTrackResult, OnlineVideoResult, Song } from '../types/music';

export type HomeContinueMode = 'played' | 'online' | 'local' | 'empty';

export interface HomeHeroState {
  mode: HomeContinueMode;
  continueSong: Song | null;
  onlinePick: OnlineTrackResult | OnlineVideoResult | null;
  featuredLocalSongs: Song[];
}

export function resolveHomeHeroState(params: {
  localSongs: Song[];
  recentSongs: Song[];
  recommendedOnline: Array<OnlineTrackResult | OnlineVideoResult>;
}): HomeHeroState {
  const { localSongs, recentSongs, recommendedOnline } = params;
  const importedLocalSongs = localSongs.filter((s) => s.sourceKind === 'local-file');
  const continueSong = recentSongs[0] ?? null;
  const onlinePick = recommendedOnline[0] ?? null;

  if (continueSong) {
    return {
      mode: 'played',
      continueSong,
      onlinePick,
      featuredLocalSongs: importedLocalSongs.slice(0, 4),
    };
  }

  if (importedLocalSongs.length > 0) {
    return {
      mode: 'local',
      continueSong: null,
      onlinePick,
      featuredLocalSongs: importedLocalSongs.slice(0, 4),
    };
  }

  if (onlinePick) {
    return {
      mode: 'online',
      continueSong: null,
      onlinePick,
      featuredLocalSongs: [],
    };
  }

  return {
    mode: 'empty',
    continueSong: null,
    onlinePick: null,
    featuredLocalSongs: [],
  };
}

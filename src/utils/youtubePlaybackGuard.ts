export type YouTubePlayerLifecycleState =
  | 'unstarted'
  | 'ended'
  | 'playing'
  | 'paused'
  | 'buffering'
  | 'cued'
  | 'error';

export function mapYouTubeStateCode(code: number): YouTubePlayerLifecycleState {
  switch (code) {
    case 0:
      return 'ended';
    case 1:
      return 'playing';
    case 2:
      return 'paused';
    case 3:
      return 'buffering';
    case 5:
      return 'cued';
    default:
      return 'unstarted';
  }
}

export function describeYouTubeErrorCode(code: number): string {
  switch (code) {
    case 2:
      return 'Invalid track ID — try YouTube Music';
    case 5:
      return 'Tap to allow HTML5 playback';
    case 100:
      return 'Track unavailable or private';
    case 101:
    case 150:
      return 'Embed disabled — play on YouTube Music';
    default:
      return 'Tap to verify YouTube audio';
  }
}

export function shouldFlagBlockedPlayback(params: {
  wantsPlay: boolean;
  lifecycleState: YouTubePlayerLifecycleState;
  elapsedMs: number;
  thresholdMs?: number;
}): boolean {
  const threshold = params.thresholdMs ?? 3500;
  if (!params.wantsPlay) return false;
  if (params.lifecycleState === 'error') return true;
  if (params.lifecycleState === 'playing' || params.lifecycleState === 'buffering') {
    return false;
  }
  return params.elapsedMs >= threshold;
}

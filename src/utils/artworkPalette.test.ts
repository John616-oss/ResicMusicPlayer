import assert from 'node:assert/strict';
import test from 'node:test';
import {
  computeContrastSafeAccent,
  deriveFallbackPalette,
  extractPaletteFromRgbSamples,
} from './artworkPalette';

test('extractPaletteFromRgbSamples selects rich mid-tone dominant color and preserves AMOLED depth', () => {
  const palette = extractPaletteFromRgbSamples([
    { r: 10, g: 10, b: 10 },
    { r: 210, g: 90, b: 130 },
    { r: 245, g: 245, b: 245 },
  ]);
  assert.match(palette.primary, /^#[0-9a-f]{6}$/);
  assert.match(palette.secondary, /^#[0-9a-f]{6}$/);
  assert.match(palette.vibrantAccent, /^#[0-9a-f]{6}$/);
  assert.match(palette.vibrantHighlight, /^#[0-9a-f]{6}$/);
  assert.equal(palette.accent, '#F4A6B8');
});

test('deriveFallbackPalette produces consistent hex colors for any track seed', () => {
  const a = deriveFallbackPalette('Take It Away - Tomorrow People');
  const b = deriveFallbackPalette('Take It Away - Tomorrow People');
  assert.deepEqual(a, b);
  assert.match(a.primary, /^#[0-9A-Fa-f]{6}$/);
  assert.match(a.vibrantAccent, /^#[0-9A-Fa-f]{6}$/);
});

test('computeContrastSafeAccent chooses dark foreground on bright yellow and white on deep violet', () => {
  const brightYellow = computeContrastSafeAccent(250, 225, 40);
  const deepViolet = computeContrastSafeAccent(98, 42, 210);
  assert.equal(brightYellow.onAccent, '#09090b');
  assert.equal(deepViolet.onAccent, '#ffffff');
});


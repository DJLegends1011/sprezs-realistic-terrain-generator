// Block textures as one texture array, read from the user's own Minecraft jar through the
// backend. Without a jar we fall back to generated flat-colour textures.
import * as THREE from 'three';
import { invoke } from '@tauri-apps/api/core';

const LAYERS = [
  'block/grass_block_top',
  'block/grass_block_side_overlay',
  'block/dirt',
  'block/stone',
  'block/snow',
  'block/sand',
  'block/sandstone',
  'block/red_sand',
  'block/terracotta',
  'block/gravel',
  'block/smooth_basalt',
  'block/basalt_side',
  'block/mud',
  'block/podzol_top',
  'block/podzol_side',
  'block/moss_block',
  'block/coarse_dirt',
  'block/andesite',
  'block/tuff',
  'block/water_still',
  'block/red_sandstone',
  'block/red_sandstone_top',
  'block/orange_terracotta',
  'block/red_terracotta',
  'block/brown_terracotta',
  'block/yellow_terracotta',
  'block/white_terracotta',
  'block/light_gray_terracotta',
  'block/calcite',
  'block/granite',
  'block/diorite',
  'block/sandstone_top',
  'block/packed_ice',
  'block/blue_ice',
  'block/brain_coral_block',
];
const L = Object.fromEntries(LAYERS.map((n, i) => [n.slice(6), i]));

// Per material (order matches terrain-core MATERIAL_NAMES):
// top, side of the surface block, tinted overlay on that side (-1 none), soil below, deep rock,
// and whether the top / overlay take the grass colour. BAND (-2) means the canyon's coloured
// bed at that height; `banded` makes everything below the soil follow the beds.
const BAND = -2;
const MATERIALS = {
  grass: { top: L.grass_block_top, side: L.dirt, overlay: L.grass_block_side_overlay, sub: L.dirt, deep: L.stone, tintTop: 1, tintOverlay: 1 },
  stone: { top: L.stone, side: L.stone, overlay: -1, sub: L.stone, deep: L.stone },
  snow: { top: L.snow, side: L.snow, overlay: -1, sub: L.stone, deep: L.stone },
  sand: { top: L.sand, side: L.sand, overlay: -1, sub: L.sand, deep: L.sandstone },
  red_sand: { top: L.red_sand, side: L.red_sand, overlay: -1, sub: L.red_sand, deep: L.terracotta },
  gravel: { top: L.gravel, side: L.gravel, overlay: -1, sub: L.gravel, deep: L.stone },
  basalt: { top: L.smooth_basalt, side: L.basalt_side, overlay: -1, sub: L.basalt_side, deep: L.basalt_side },
  mud: { top: L.mud, side: L.mud, overlay: -1, sub: L.mud, deep: L.stone },
  moor: { top: L.podzol_top, side: L.podzol_side, overlay: -1, sub: L.dirt, deep: L.stone },
  marsh: { top: L.moss_block, side: L.mud, overlay: -1, sub: L.mud, deep: L.stone },
  coarse_dirt: { top: L.coarse_dirt, side: L.coarse_dirt, overlay: -1, sub: L.dirt, deep: L.stone },
  andesite: { top: L.andesite, side: L.andesite, overlay: -1, sub: L.andesite, deep: L.stone },
  tuff: { top: L.tuff, side: L.tuff, overlay: -1, sub: L.tuff, deep: L.stone },
  strata: { top: BAND, side: BAND, overlay: -1, sub: BAND, deep: BAND, banded: 1 },
  caprock: { top: L.red_sandstone_top, side: L.red_sandstone, overlay: -1, sub: L.red_sandstone, deep: BAND, banded: 1 },
  chalk: { top: L.calcite, side: L.calcite, overlay: -1, sub: L.calcite, deep: L.calcite },
  downs: { top: L.grass_block_top, side: L.dirt, overlay: L.grass_block_side_overlay, sub: L.dirt, deep: L.calcite, tintTop: 1, tintOverlay: 1 },
  granite: { top: L.granite, side: L.granite, overlay: -1, sub: L.granite, deep: L.stone },
  dolomite: { top: L.calcite, side: L.diorite, overlay: -1, sub: L.diorite, deep: L.calcite },
  limestone: { top: L.stone, side: L.andesite, overlay: -1, sub: L.andesite, deep: L.stone },
  salt: { top: L.calcite, side: L.sand, overlay: -1, sub: L.sand, deep: L.sandstone },
  ice: { top: L.packed_ice, side: L.blue_ice, overlay: -1, sub: L.blue_ice, deep: L.stone },
  coral: { top: L.brain_coral_block, side: L.brain_coral_block, overlay: -1, sub: L.sandstone, deep: L.stone },
  sandstone: { top: L.sandstone_top, side: L.sandstone, overlay: -1, sub: L.sandstone, deep: L.sandstone },
};
export const WATER_LAYER = L.water_still;

// Flat colours for the no-jar fallback.
const FALLBACK = {
  grass_block_top: [150, 150, 150], grass_block_side_overlay: [150, 150, 150], dirt: [134, 96, 67], stone: [125, 125, 125],
  snow: [242, 246, 248], sand: [219, 207, 163], sandstone: [216, 203, 155], red_sand: [190, 102, 33], terracotta: [152, 94, 67],
  gravel: [136, 126, 126], smooth_basalt: [72, 72, 78], basalt_side: [80, 80, 86], mud: [60, 57, 60], podzol_top: [92, 63, 24],
  podzol_side: [122, 87, 57], moss_block: [89, 109, 45], coarse_dirt: [119, 85, 59], andesite: [136, 136, 137],
  tuff: [108, 109, 102], water_still: [180, 180, 180], red_sandstone: [186, 99, 29], red_sandstone_top: [181, 97, 31],
  orange_terracotta: [162, 84, 38], red_terracotta: [143, 61, 47], brown_terracotta: [77, 51, 36],
  yellow_terracotta: [186, 133, 35], white_terracotta: [210, 178, 161], light_gray_terracotta: [135, 107, 98],
  calcite: [223, 224, 220], granite: [149, 103, 85], diorite: [188, 188, 188], sandstone_top: [223, 214, 170],
  packed_ice: [141, 180, 250], blue_ice: [116, 167, 253], brain_coral_block: [207, 91, 159],
};

async function decode(bytes) {
  const bmp = await createImageBitmap(new Blob([new Uint8Array(bytes)], { type: 'image/png' }));
  const c = new OffscreenCanvas(16, 16);
  const g = c.getContext('2d');
  // Animated textures are vertical strips; the first 16×16 frame is enough.
  g.drawImage(bmp, 0, 0, 16, 16, 0, 0, 16, 16);
  return g.getImageData(0, 0, 16, 16).data;
}

function fallbackLayer(name) {
  const [r, g, b] = FALLBACK[name] ?? [255, 0, 255];
  const out = new Uint8ClampedArray(16 * 16 * 4);
  for (let i = 0; i < 256; i++) {
    const n = 0.9 + 0.2 * (((i * 2654435761) >>> 0) / 4294967296);
    const overlay = name === 'grass_block_side_overlay';
    out.set([r * n, g * n, b * n, overlay ? (i < 16 * 4 ? 255 : 0) : 255], i * 4);
  }
  return out;
}

// Minecraft's grass colormap is indexed by temperature and downfall. Approximate it when no jar.
function fallbackColormap() {
  const out = new Uint8ClampedArray(256 * 256 * 4);
  for (let y = 0; y < 256; y++)
    for (let x = 0; x < 256; x++) {
      const t = 1 - x / 255, d = 1 - y / 255;
      out.set([110 + 80 * t - 60 * d, 170 + 10 * t - 10 * d, 60 + 20 * (1 - d), 255], (y * 256 + x) * 4);
    }
  return out;
}

export async function loadTextures() {
  const bundle = await invoke('load_textures', { names: [...LAYERS, 'colormap/grass'] }).catch(() => ({ jar: null, textures: {} }));
  const data = new Uint8Array(16 * 16 * 4 * LAYERS.length);
  let found = 0;
  for (let i = 0; i < LAYERS.length; i++) {
    const bytes = bundle.textures[LAYERS[i]];
    let px = null;
    if (bytes) {
      try { px = await decode(bytes); found++; } catch { px = null; }
    }
    data.set(px ?? fallbackLayer(LAYERS[i].slice(6)), i * 1024);
  }
  const array = new THREE.DataArrayTexture(data, 16, 16, LAYERS.length);
  array.magFilter = THREE.NearestFilter;
  array.minFilter = THREE.NearestMipmapLinearFilter;
  array.generateMipmaps = true;
  array.needsUpdate = true;

  let cmap = null;
  if (bundle.textures['colormap/grass']) {
    try {
      const bmp = await createImageBitmap(new Blob([new Uint8Array(bundle.textures['colormap/grass'])], { type: 'image/png' }));
      const c = new OffscreenCanvas(256, 256);
      c.getContext('2d').drawImage(bmp, 0, 0, 256, 256);
      cmap = c.getContext('2d').getImageData(0, 0, 256, 256).data;
    } catch { cmap = null; }
  }
  const colormap = new THREE.DataTexture(cmap ?? fallbackColormap(), 256, 256);
  colormap.magFilter = THREE.LinearFilter;
  colormap.minFilter = THREE.LinearFilter;
  colormap.needsUpdate = true;

  return { array, colormap, jar: bundle.jar, found, total: LAYERS.length };
}

/** Material table packed for the shader: vec4(top, side, overlay, sub) and vec4(deep, tintTop, tintOverlay, banded). */
export function materialUniforms(names) {
  const a = [], b = [];
  for (let i = 0; i < 32; i++) {
    const m = MATERIALS[names[i]] ?? MATERIALS.stone;
    a.push(new THREE.Vector4(m.top, m.side, m.overlay, m.sub));
    b.push(new THREE.Vector4(m.deep, m.tintTop ?? 0, m.tintOverlay ?? 0, m.banded ?? 0));
  }
  return { a, b };
}

/** Texture layer of each canyon bed, by height: `bands` is the schema's { names, table }. */
export function bandLayers(bands) {
  const layer = bands.names.map((n) => L[n] ?? L.terracotta);
  return bands.table.map((k) => layer[k]);
}

// Writes docs/FAUNA.md from the animal catalogue (fauna/fauna.json) and the built-in biomes'
// fauna lists (biomes/*.json): what lives where, what's in the game and what's still to make.
// usage: node fauna/fauna_doc.mjs
import fs from 'fs';
import path from 'path';
import { fileURLToPath } from 'url';

const root = path.join(path.dirname(fileURLToPath(import.meta.url)), '..');
const animals = JSON.parse(fs.readFileSync(path.join(root, 'fauna/fauna.json'), 'utf8'));
const byId = Object.fromEntries(animals.map((a) => [a.id, a]));
const biomes = fs.readdirSync(path.join(root, 'biomes'))
  .filter((f) => f.endsWith('.json'))
  .map((f) => ({ id: f.replace('.json', ''), ...JSON.parse(fs.readFileSync(path.join(root, 'biomes', f), 'utf8')) }))
  .filter((b) => b.biome?.fauna?.length);

// What each animal gives a player (vanilla's drops, or the mod's own loot tables).
const GIVES = {
  rabbit: 'meat, leather', sheep: 'meat, wool', cow: 'meat, leather', pig: 'meat', chicken: 'meat, feathers', horse: 'leather',
  donkey: 'leather', llama: 'leather', polar_bear: 'fish', armadillo: 'scutes', parrot: 'feathers', turtle: 'scutes',
  salmon: 'meat', cod: 'meat', tropical_fish: 'meat', pufferfish: 'meat', squid: 'ink', dolphin: '', nautilus: '',
  wolf: '', fox: '', goat: '', camel: '', frog: '',
};
const KINDS = [['meat', /beef|mutton|porkchop|chicken|rabbit$|cod|salmon/], ['leather', /leather|rabbit_hide/], ['wool', /wool/], ['feathers', /feather/]];
const fromLoot = (loot) => KINDS.filter(([, re]) => loot.some(([item]) => re.test(item))).map(([k]) => k).join(', ');
const giveOf = (a) => GIVES[a.id] ?? (a.loot ? fromLoot(a.loot) : '');
const status = (a) => (a.status === 'planned' ? 'planned' : a.status === 'new' ? (a.built ? 'in the mod' : 'to build') : 'vanilla');
const pct = (n, total) => `${Math.round((100 * n) / total)}%`;
const name = (id) => id.split('_').map((w) => w[0].toUpperCase() + w.slice(1)).join(' ');

let md = `# Fauna

Each continent has its own animals: the real ones of the place it stands for, as near as the game can show them. A biome's \`fauna\` (in \`biomes/<id>.json\`) lists animals of the catalogue (\`fauna/fauna.json\`) with weights; in the game they replace vanilla's spawns by biome for animals of the land and water (spawn categories creature, water creature, water ambient), at generation and after (the mod's \`Fauna\`, the generator's \`getMobsAt\` and \`spawnOriginalMobs\`). Monsters, bats and glow squid stay vanilla's, as does everything on the open sea between continents. A continent's water animals live in its rivers, lakes and the sea over its shelf. Weights count against the others of a category: vanilla's are about 5 to 12 a kind.

The catalogue's animals are **vanilla** mobs standing in for the real animal (vanilla wolves for grey wolves, its white fox for the Arctic fox, its chickens for red junglefowl) and the mod's own animals. An animal the game doesn't have is skipped.

A survival player's wool can also be crafted from spiders' string (vanilla's recipe), so continents without wild sheep still give beds.

Edit \`fauna/fauna.json\` and the biomes' \`fauna\`, then run \`node fauna/fauna_doc.mjs\` to rewrite this file.

## Animals

| Animal | Real | In game | Status | Body | Group | Gives | Continents |
|---|---|---|---|---|---|---|---|
`;
const where = (id) => biomes.filter((b) => b.biome.fauna.some((f) => f.animal === id)).map((b) => b.name ?? name(b.id));
for (const a of animals) {
  md += `| ${a.name} | *${a.real}* | \`${a.entity}\` | ${status(a)} | ${a.base ?? '—'} | ${a.group[0]}–${a.group[1]} | ${giveOf(a) || '—'} | ${where(a.id).join(', ') || '—'} |\n`;
}
md += `\n## By continent\n\nShares are of each category's weight.\n`;
for (const b of biomes) {
  const cats = {};
  for (const f of b.biome.fauna) {
    const a = byId[f.animal];
    (cats[a.category] ??= []).push({ a, w: f.weight });
  }
  md += `\n### ${b.name ?? name(b.id)}\n\n`;
  const label = { creature: 'Land', water_creature: 'Water', water_ambient: 'Fish' };
  for (const [cat, list] of Object.entries(cats)) {
    const total = list.reduce((s, x) => s + x.w, 0);
    md += `* **${label[cat] ?? cat}:** ${list.sort((p, q) => q.w - p.w).map(({ a, w }) => `${a.name} ${pct(w, total)}${a.status === 'planned' ? ' (planned)' : a.status === 'new' && !a.built ? ' (to build)' : ''}`).join(', ')}\n`;
  }
  // What a survival player finds on it now.
  const have = new Set(b.biome.fauna.map((f) => byId[f.animal]).filter((a) => a.status === 'vanilla' || a.built).flatMap((a) => giveOf(a).split(', ').filter(Boolean)));
  const missing = ['meat', 'leather', 'wool', 'feathers'].filter((r) => !have.has(r));
  md += `* **For a survival player now:** ${[...have].sort().join(', ') || 'nothing'}${missing.length ? `; no ${missing.join(', ')}` : ''}\n`;
}
fs.writeFileSync(path.join(root, 'docs/FAUNA.md'), md);
console.log(`docs/FAUNA.md: ${animals.length} animals, ${biomes.length} biomes`);

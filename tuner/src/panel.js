// Builds the control panel from the schema the Rust core publishes. Add a field to a params
// struct in terrain-core and it shows up here as a slider (a tick box if its unit is "on/off").
import { HEIGHT_IDS, curveEditor } from './curve.js';

// An element with attributes (`on…` ones as listeners) and text. The text is only ever text, never
// markup: names shown in the panel come from files, and a preset someone shares could otherwise
// run script in the app.
const el = (tag, attrs = {}, text = '') => {
  const e = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs)) {
    if (k === 'class') e.className = v;
    else if (k.startsWith('on')) e.addEventListener(k.slice(2), v);
    else e.setAttribute(k, v);
  }
  if (text) e.textContent = text;
  return e;
};

// Biome colours for maps and the legend, by position in the list of all biomes.
export const BIOME_COLOURS = [
  '#5ab45a', '#e65a3c', '#468cdc', '#f0c83c', '#aa5ac8', '#3cc8c8', '#f082be', '#966e3c',
  '#b4b4b4', '#78dc3c', '#28503c', '#fa9a3c', '#8c64e6', '#dcdc8c', '#c83c64', '#3c78a0',
];

export function formatValue(spec, v) {
  if (spec.unit === 'frac') return `${Math.round(v * 100)}%`;
  if (spec.unit === 'on/off') return v >= 0.5 ? 'on' : 'off';
  const dec = spec.step >= 1 ? 0 : spec.step >= 0.1 ? 1 : 2;
  const num = Number(v).toFixed(dec);
  if (spec.id === 'coast') return v < -0.5 ? 'inland' : v > 0.5 ? 'coast only' : 'anywhere';
  if (!spec.unit) return num;
  if (spec.unit === '×') return `×${num}`;
  if (spec.unit === 'Y') return `Y ${num}`;
  if (spec.unit === 'clock') return `${Math.floor(v)}:${String(Math.round((v % 1) * 60)).padStart(2, '0')}`;
  if (spec.unit === '°' && spec.id === 'wind_deg') {
    const names = ['N', 'NNE', 'NE', 'ENE', 'E', 'ESE', 'SE', 'SSE', 'S', 'SSW', 'SW', 'WSW', 'W', 'WNW', 'NW', 'NNW'];
    return `${num}° (${names[Math.round(v / 22.5) % 16]})`;
  }
  return `${num} ${spec.unit}`;
}

/** A collapsible section. */
function section(root, title, { open = false, tier = '' } = {}) {
  const d = el('details');
  if (open) d.open = true;
  const summary = el('summary', {}, title);
  if (tier) summary.append(' ', el('span', { class: 'tier' }, tier));
  d.append(summary);
  const body = el('div', { class: 'body' });
  d.append(body);
  root.append(d);
  return body;
}

// How far a permutation of the continent may vary a setting: { get(key) → [lowest, highest] or
// undefined, set(key, [lowest, highest] or null), drawn(key) → its value in the permutation
// shown }, keys `group.id` as terrain_core::recipe names them. Set by buildPanel.
let ranges = null;

/** The range beside a slider: the ↔ button turns it on and off, two handles set it. */
function rangeControl(box, spec, key, get) {
  const row = box.querySelector('.ctl-row');
  const btn = el('button', { type: 'button', class: 'range-btn', title: 'Give this setting a range: each permutation of the continent draws it from within. Without one it is the same in every permutation' }, '↔');
  row.insertBefore(btn, row.querySelector('output'));
  const wrap = el('div', { class: 'range2' });
  const track = el('div', { class: 'track' }), fill = el('div', { class: 'fill' }), rv = el('output', { class: 'rv' });
  const limits = { type: 'range', min: spec.min, max: spec.max, step: spec.step };
  const lo = el('input', { ...limits, class: 'lo', 'aria-label': 'Lowest for new continents' });
  const hi = el('input', { ...limits, class: 'hi', 'aria-label': 'Highest for new continents' });
  track.append(fill);
  wrap.append(track, lo, hi, rv);
  box.querySelector('input').after(wrap);
  const pct = (v) => ((v - spec.min) / (spec.max - spec.min)) * 100;
  const paint = () => {
    const a = Math.min(+lo.value, +hi.value), b = Math.max(+lo.value, +hi.value);
    fill.style.left = `${pct(a)}%`;
    fill.style.width = `${pct(b) - pct(a)}%`;
    rv.textContent = a === b ? `always ${formatValue(spec, a)}` : `anywhere from ${formatValue(spec, a)} to ${formatValue(spec, b)}`;
  };
  const single = box.querySelector('input'), out = box.querySelector('output');
  const sync = () => {
    const r = ranges.get(key);
    btn.disabled = get() === undefined && !r;
    btn.classList.toggle('on', !!r);
    wrap.hidden = !r;
    // With a range there is no single value: the readout is what this permutation drew.
    single.hidden = !!r;
    out.title = r ? 'What the permutation shown drew from the range' : '';
    if (!r) return;
    const v = ranges.drawn(key);
    out.textContent = v == null ? '–' : `${formatValue(spec, v)} here`;
    lo.value = r[0];
    hi.value = r[1];
    paint();
  };
  for (const h of [lo, hi]) {
    h.addEventListener('input', paint);
    h.addEventListener('change', () => ranges.set(key, [Math.min(+lo.value, +hi.value), Math.max(+lo.value, +hi.value)]));
  }
  btn.addEventListener('click', () => {
    if (ranges.get(key)) ranges.set(key, null);
    else {
      // To start with, the tuned value and a little either side of it.
      const v = get() ?? spec.default, span = 0.15 * (spec.max - spec.min);
      const snap = (x) => Math.min(spec.max, Math.max(spec.min, Math.round(x / spec.step) * spec.step));
      ranges.set(key, [snap(v - span), snap(v + span)]);
    }
    sync();
  });
  return sync;
}

/** A setting that is on or off (unit "on/off": 1 or 0) as a tick box with its hint, bound to
 * `get`/`set`. Returns its sync function. */
function toggle(parent, spec, get, set) {
  const label = el('label', { class: 'toggle' });
  const box = el('input', { type: 'checkbox' });
  label.append(box, el('b', {}, spec.label));
  if (spec.hint) label.append(el('span', {}, spec.hint));
  parent.append(label);
  box.addEventListener('change', () => set(box.checked ? 1 : 0));
  const sync = () => {
    const v = get();
    box.disabled = v === undefined;
    box.checked = v >= 0.5;
  };
  sync();
  return sync;
}

/** A slider bound to `get`/`set`, or a tick box for a setting that is on or off. Returns its
 * sync function. `get` may return undefined when there is nothing to edit (the slider is then
 * disabled). With `rangeKey`, a new continent's range for it can be set beside it. */
export function slider(parent, spec, get, set, rangeKey = null) {
  if (spec.unit === 'on/off') return toggle(parent, spec, get, set);
  const id = `c-${spec.tier}-${spec.id}-${Math.random().toString(36).slice(2, 7)}`;
  // Built from elements, not markup: a species' name and its numbers come from files.
  const box = el('div', { class: 'ctl' });
  const row = el('div', { class: 'ctl-row' });
  const out = el('output', { for: id });
  row.append(el('label', { for: id }, spec.label), out);
  const input = el('input', { type: 'range', id, min: spec.min, max: spec.max, step: spec.step });
  box.append(row, input);
  if (spec.hint) box.append(el('p', { class: 'hint' }, spec.hint));
  parent.append(box);
  const sync = () => {
    const v = get();
    input.disabled = v === undefined;
    if (v === undefined) { out.textContent = '–'; return; }
    input.value = v;
    out.textContent = formatValue(spec, v);
  };
  // Dragging only moves the readout; the value applies when the slider is let go (or
  // clicked, or stepped with the keyboard), which restarts any simulation in progress.
  input.addEventListener('input', () => { out.textContent = formatValue(spec, +input.value); });
  input.addEventListener('change', () => set(+input.value));
  // Double-click resets to the default.
  input.addEventListener('dblclick', () => { set(spec.default); sync(); });
  const syncRange = rangeKey && ranges ? rangeControl(box, spec, rangeKey, get) : null;
  sync();
  if (!syncRange) return sync;
  syncRange();
  return () => { sync(); syncRange(); };
}

function groupLabel(text) {
  return el('div', { class: 'field-label', style: 'color:var(--muted);font-size:11px;text-transform:uppercase;letter-spacing:.06em' }, text);
}

/** Sliders for a list of specs, with group headings; with `group` (where they live, as
 * recipe keys name it), each can have a range for new continents. */
function sliders(parent, specs, get, set, syncers, group = null) {
  let last = null;
  for (const spec of specs) {
    if (spec.group !== last) { parent.append(groupLabel(spec.group)); last = spec.group; }
    syncers.push(slider(parent, spec, () => get(spec), (v) => set(spec, v), group ? `${group}.${spec.id}` : null));
  }
}

export function buildPanel(root, schema, state, hooks) {
  const syncers = [];
  ranges = { get: hooks.getRange, set: hooks.setRange, drawn: hooks.drawnValue };
  const s = state.settings;
  const head = el('div', { class: 'panel-head' });
  head.append(el('h1', {}, 'Sprez\'s Terrain Tuner'), el('button', { type: 'button', class: 'btn', onclick: () => hooks.showAbout() }, 'About'));
  root.append(head);
  const sub = el('p', { class: 'sub' });
  root.append(sub);

  // --- The continent: one biome on a continent of its own, tuned and saved as one ---
  const cur = () => hooks.continentBiome();
  const edit = (fn) => { const b = hooks.editContinent(); if (b) { fn(b); hooks.biomeChanged(); } };
  const selectStyle = 'width:100%;font:12.5px var(--sans, inherit);padding:5px 8px;border:1px solid var(--line);border-radius:6px;background:var(--bg);color:var(--fg)';

  // The card: which continent this is, whether it's saved, and the others to open.
  const card = el('div', { class: 'continent-card' });
  root.append(card);
  const cardName = el('b', { class: 'cc-name' });
  const cardDirty = el('span', { class: 'cc-dirty' }, 'unsaved changes');
  const cardHead = el('div', { class: 'cc-head' });
  cardHead.append(el('span', { class: 'cc-kicker' }, 'Continent'), cardName, cardDirty);
  card.append(cardHead, el('p', { class: 'hint' }, 'A recipe: everything below (shape and scale, terrain, water, forest, ground plants, physics), each setting either one value or a range (↔). Saving keeps the recipe. The view shows one permutation of it: every ranged setting drawn from its range, from the seed below. Reroll as often as you like; the recipe stays as it is.'));
  const saveBtn = el('button', { type: 'button', class: 'btn primary' }, 'Save');
  const saveAsBtn = el('button', { type: 'button', class: 'btn' }, 'Save as…');
  const saveRow = el('div', { class: 'row' });
  saveRow.append(saveBtn, saveAsBtn);
  const asRow = el('div', { class: 'row', hidden: '' });
  const asInput = el('input', { type: 'text', placeholder: 'Name, e.g. Glen Etive', 'aria-label': 'Continent name' });
  const asGo = el('button', { type: 'button', class: 'btn primary' }, 'Save');
  asRow.append(asInput, asGo);
  // Asked before a save would write over another saved continent.
  const replaceRow = el('div', { class: 'replace', hidden: '' });
  const replaceText = el('p', { class: 'note bad' });
  const replaceBtn = el('button', { type: 'button', class: 'btn primary' }, 'Replace it');
  const keepBtn = el('button', { type: 'button', class: 'btn' }, 'Cancel');
  const replaceButtons = el('div', { class: 'row' });
  replaceButtons.append(replaceBtn, keepBtn);
  replaceRow.append(replaceText, replaceButtons);
  const cardNote = el('p', { class: 'note' });
  card.append(saveRow, asRow, replaceRow, cardNote);
  // The permutation shown: its seed, another, or the one before.
  card.append(groupLabel('Permutation shown'));
  const permRow = el('div', { style: 'display:grid;grid-template-columns:1fr auto auto;gap:6px' });
  const seedInput = el('input', { type: 'number', min: 0, max: 4294967295, 'aria-label': 'Seed of the permutation shown', title: 'Its seed: type one to see that permutation' });
  const rerollBtn = el('button', { type: 'button', class: 'btn primary' }, 'Reroll');
  const prevBtn = el('button', { type: 'button', class: 'btn', title: 'The permutation shown before this one' }, 'Previous');
  permRow.append(seedInput, rerollBtn, prevBtn);
  const permDrawn = el('p', { class: 'hint' });
  const permNote = el('p', { class: 'note' });
  card.append(permRow, permDrawn, permNote);
  seedInput.addEventListener('change', () => { permNote.textContent = hooks.setSeed(Math.max(0, Math.floor(+seedInput.value || 0))); syncPerm(); });
  rerollBtn.addEventListener('click', () => { permNote.textContent = hooks.reroll(); syncPerm(); });
  prevBtn.addEventListener('click', () => { permNote.textContent = hooks.previousSeed(); syncPerm(); });
  const syncPerm = () => {
    const p = hooks.permutation();
    seedInput.value = p.seed;
    prevBtn.disabled = !p.canGoBack;
    permDrawn.textContent = p.drawn ? `Drawn here: ${p.drawn}` : 'No setting has a range, so every permutation is the same apart from its seed.';
  };
  syncers.push(syncPerm);
  // Anything else said here (a save, another continent opened) puts away a question still asked.
  const sayCard = (text, bad = false) => {
    if (text) replaceRow.hidden = true;
    cardNote.textContent = text;
    cardNote.classList.toggle('bad', bad);
  };
  // The save waiting on Replace or Cancel: its name (null: the open continent's).
  let pendingSave;
  const save = async (name) => {
    replaceRow.hidden = true;
    try {
      sayCard(await hooks.saveContinent(name));
      asRow.hidden = true;
      asInput.value = '';
    } catch (e) {
      sayCard(String(e), true);
    }
    syncCard();
  };
  // Saves, unless that would write over another saved continent: then asks first.
  const doSave = async (name) => {
    let replaced = null;
    try {
      replaced = await hooks.continentReplaced(name);
    } catch (e) {
      sayCard(String(e), true);
      return;
    }
    if (!replaced) {
      save(name);
      return;
    }
    const { name: wanted, other } = replaced;
    pendingSave = name;
    replaceText.textContent = other === wanted
      ? `You already have a continent called ${other}. Saving replaces it with this one.`
      : `${wanted} would be kept in the same file as your continent ${other}, as their names differ only in capitals or punctuation, so saving replaces ${other}.`;
    replaceBtn.textContent = `Replace ${other}`;
    replaceRow.hidden = false;
    sayCard('');
  };
  replaceBtn.addEventListener('click', () => save(pendingSave));
  keepBtn.addEventListener('click', () => { replaceRow.hidden = true; sayCard('Not saved. Pick another name to keep both.'); });
  saveBtn.addEventListener('click', () => {
    if (hooks.continentStatus().name) doSave(null);
    else { asRow.hidden = false; asInput.focus(); }
  });
  saveAsBtn.addEventListener('click', () => { asRow.hidden = !asRow.hidden; if (!asRow.hidden) { asInput.value = hooks.continentStatus().name ?? ''; asInput.focus(); asInput.select(); } });
  const saveAs = () => { const name = asInput.value.trim(); if (name) doSave(name); else sayCard('Give it a name first.', true); };
  asGo.addEventListener('click', saveAs);
  asInput.addEventListener('keydown', (e) => { if (e.key === 'Enter') saveAs(); });
  // Your continents, and new ones from a built-in biome.
  card.append(groupLabel('Your continents'));
  const library = el('div', { class: 'cc-library' });
  card.append(library);
  const newRow = el('div', { style: 'display:grid;grid-template-columns:1fr auto;gap:6px;margin-top:6px' });
  const newSelect = el('select', { 'aria-label': 'Start a new continent from', style: selectStyle });
  const newBtn = el('button', { type: 'button', class: 'btn' }, 'Start');
  newRow.append(newSelect, newBtn);
  card.append(el('div', { class: 'field-label', style: 'margin-top:6px' }, 'New continent from a built-in biome'), newRow);
  newBtn.addEventListener('click', () => { if (newSelect.value) { sayCard(hooks.newContinent(newSelect.value)); syncAway(); syncCard(); syncPerm(); } });
  const backBtn = el('button', { type: 'button', class: 'btn', hidden: '' });
  card.append(backBtn);
  backBtn.addEventListener('click', () => { sayCard(hooks.backFromAway()); syncAway(); syncCard(); syncPerm(); });
  const syncAway = () => {
    const label = hooks.awayLabel();
    backBtn.hidden = !label;
    backBtn.textContent = label ?? '';
  };
  const syncCard = () => {
    const st = hooks.continentStatus();
    cardName.textContent = st.name ?? 'Untitled continent';
    cardDirty.hidden = !st.dirty;
    saveBtn.textContent = st.name ? `Save ${st.name}` : 'Save…';
    saveBtn.disabled = !!st.name && !st.dirty;
  };
  syncers.push(syncCard, syncAway);
  /** The saved continents: [{ name, recipe, current }], and the built-in biomes [{ key, name, group }]. */
  const setLibrary = ({ saved, builtins }) => {
    library.replaceChildren();
    if (!saved.length) library.append(el('p', { class: 'hint' }, 'None saved yet.'));
    for (const r of saved) {
      const row = el('div', { class: `cc-row${r.current ? ' current' : ''}`, title: r.recipe ? '' : 'Saved before continents were kept with their biome: opens on the shape you have now. Save it to keep a shape with it.' });
      const name = el('span', { class: 'cc-row-name' });
      name.append(document.createTextNode(r.name));
      if (!r.recipe) name.append(el('span', { class: 'cc-old' }, ' biome only'));
      const open = el('span', { role: 'button', class: 'open-link' }, r.current ? 'open now' : 'open');
      if (!r.current) open.addEventListener('click', () => { sayCard(hooks.openContinent(r.name)); syncAway(); syncCard(); syncPerm(); });
      const x = el('span', { class: 'x', role: 'button', 'aria-label': `Delete ${r.name}`, title: 'Delete', style: 'cursor:pointer;color:var(--muted)' }, '×');
      x.addEventListener('click', () => {
        if (x.dataset.armed) sayCard(hooks.deleteContinent(r.name));
        else { x.dataset.armed = '1'; x.textContent = 'delete?'; setTimeout(() => { delete x.dataset.armed; x.textContent = '×'; }, 2500); }
      });
      row.append(name, open, x);
      library.append(row);
    }
    const v = newSelect.value;
    // In sections: the starter continents, the Natural Wonders (alphabetically), single biomes.
    const ORDER = ['Starter continents', 'Natural Wonders', 'Biomes'];
    const groups = new Map(ORDER.map((g) => [g, []]));
    for (const b of builtins) {
      const g = b.group || 'Biomes';
      if (!groups.has(g)) groups.set(g, []);
      groups.get(g).push(b);
    }
    newSelect.replaceChildren(...[...groups].filter(([, bs]) => bs.length).map(([g, bs]) => {
      const list = g === 'Natural Wonders' ? [...bs].sort((a, b) => a.name.localeCompare(b.name)) : bs;
      const og = el('optgroup', { label: g });
      og.append(...list.map((b) => el('option', { value: b.key }, b.name)));
      return og;
    }));
    if (v) newSelect.value = v;
  };

  // --- Shape ---
  let body = section(root, 'Shape', { open: true, tier: 'the land' });
  body.append(el('p', { class: 'lead' }, 'The continent itself: how big, how much of it is land and how ragged its coast, and its scale.'));
  // One biome to a continent: region size and transitions only matter between biomes.
  const shapeSpecs = schema.continent.filter((p) => !['region_km', 'blend_m'].includes(p.id));
  sliders(body, shapeSpecs, (p) => hooks.recipe().continent[p.id], (p, v) => {
    hooks.recipe().continent[p.id] = v;
    hooks.continentChanged(p.id);
  }, syncers, 'continent');
  const layoutNote = el('p', { class: 'note' });
  body.append(layoutNote);
  const scaleD = el('details');
  scaleD.append(el('summary', {}, 'Scale'));
  const scaleBody = el('div', { class: 'body' });
  scaleD.append(scaleBody);
  scaleBody.append(el('p', { class: 'lead' }, 'Metres per block, sea level and how high the world reaches.'));
  sliders(scaleBody, schema.world, (p) => hooks.recipe().world[p.id], (p, v) => { hooks.recipe().world[p.id] = v; hooks.continentChanged(p.id); }, syncers, 'world');
  body.append(scaleD);

  // --- Terrain: the landform and the physical inputs ---
  body = section(root, 'Terrain', { open: true, tier: 'the biome' });
  const LANDFORMS = [
    ['ranges', 'Ranges: ridges and valleys', null],
    ['canyon', 'Canyon: mesas, buttes, spires', 'canyon'],
    ['dunes', 'Dunes: a sand sea', 'dunes'],
    ['savanna', 'Savanna: plains and outcrops', 'savanna'],
    ['peatland', 'Peatland: a bog full of pools', 'peat'],
    ['chalk_coast', 'Chalk coast: downs and white cliffs', 'chalk'],
    ['fjords', 'Fjords: drowned glacial troughs', 'fjords'],
    ['keys', 'Keys: low islands on shallow flats', 'keys'],
    ['lagoon', 'Lagoon: a high island in a reef lagoon', 'lagoon'],
    ['plateau', 'Plateau: high ground cut by gorges', 'plateau'],
  ];
  const landSelect = el('select', { 'aria-label': 'Landform', style: selectStyle });
  for (const [v, label] of LANDFORMS) landSelect.append(el('option', { value: v }, label));
  landSelect.addEventListener('change', () => edit((b) => { b.landform = landSelect.value; }));
  body.append(el('div', { class: 'field-label' }, 'Landform'), landSelect);
  const landBoxes = {};
  for (const [v, , key] of LANDFORMS) {
    if (!key) continue;
    const box = el('div');
    body.append(box);
    sliders(box, schema[key], (p) => cur()?.[key][p.id], (p, val) => edit((b) => { b[key][p.id] = val; }), syncers, key);
    landBoxes[v] = box;
  }
  sliders(body, schema.biome, (p) => cur()?.inputs[p.id], (p, v) => edit((b) => { b.inputs[p.id] = v; }), syncers, 'inputs');
  syncers.push(() => {
    const b = cur();
    if (!b) return;
    landSelect.value = b.landform;
    for (const [v, box] of Object.entries(landBoxes)) box.hidden = v !== b.landform;
  });

  // --- Water ---
  body = section(root, 'Water', { tier: 'rivers and lakes' });
  sliders(body, schema.water, (p) => cur()?.water[p.id], (p, v) => edit((b) => { b.water[p.id] = v; }), syncers, 'water');
  // River width is one of the physics constants, but it's tuned like the water: shown here.
  const WATER_ENGINE = ['river_width'];
  for (const spec of schema.engine.filter((p) => WATER_ENGINE.includes(p.id))) {
    syncers.push(slider(body, spec, () => cur()?.engine[spec.id], (v) => edit((b) => { b.engine[spec.id] = v; }), `engine.${spec.id}`));
  }

  // --- Forest: how dense, how tall where, and which species in what shares ---
  const forestBody = section(root, 'Forest', { tier: 'trees' });
  forestBody.append(el('p', { class: 'lead' }, 'The continent\'s trees, planted when you export (with SRTG 0.6 or later) and drawn in the 3D view as the game does.'));
  const editForest = (fn) => edit((b) => {
    b.flora ??= structuredClone(schema.defaultBiome.flora);
    b.trees ??= [];
    fn(b);
  });
  sliders(forestBody, schema.flora.filter((p) => !HEIGHT_IDS.includes(p.id)), (p) => cur()?.flora?.[p.id], (p, v) => editForest((b) => { b.flora[p.id] = v; }), syncers, 'flora');
  // The tree height curve: six of the flora settings, drawn and dragged as one.
  forestBody.append(groupLabel('Tree height by altitude'));
  forestBody.append(el('p', { class: 'hint' }, 'How tall trees grow, as a share of Tree size, from the continent\'s lowest land (left) to its highest (right). Drag the points up and down; the curve between them is what exports plant. In the shaded band, under a quarter of full height, trees thin out as they shrink, and at 0% none grow. Double-click a point to put it back to 100%.'));
  syncers.push(curveEditor(forestBody, {
    get: () => {
      const f = cur()?.flora;
      return f ? HEIGHT_IDS.map((id) => f[id] ?? 1) : undefined;
    },
    set: (v) => editForest((b) => { HEIGHT_IDS.forEach((id, k) => { b.flora[id] = v[k]; }); }),
    band: () => hooks.continentLand(),
  }));
  forestBody.append(groupLabel('Species'));
  forestBody.append(el('p', { class: 'hint' }, 'Shares are relative. Each tree is also picked by how well its species suits the temperature where it stands, and grows smaller near its limits. Make your own species in the Tree lab.'));
  const speciesBox = el('div', { class: 'body', style: 'padding:0' });
  forestBody.append(speciesBox);
  let speciesSyncers = [];
  const FORMS = { conifer: 'Conifer', broadleaf: 'Broadleaf', cactus: 'Cactus', palm: 'Palm', mangrove: 'Mangrove' };
  /** One share slider per species: [{ id, name, form, shape, mine }]. */
  const buildSpecies = (list) => {
    speciesBox.replaceChildren();
    speciesSyncers = [];
    for (const sp of list) {
      const spec = {
        id: sp.id, tier: 'species', label: sp.mine ? `${sp.name} (yours)` : sp.name, min: 0, max: 1, step: 0.05, default: 0, unit: 'frac',
        hint: `${FORMS[sp.form] ?? 'Broadleaf'}, about ${sp.shape.height_m} m; grows between ${sp.shape.cold_c} and ${sp.shape.warm_c} °C mean temperature.`,
      };
      const share = () => {
        const b = cur();
        return b ? (b.trees ?? []).find((t) => t.species === sp.id)?.share ?? 0 : undefined;
      };
      speciesSyncers.push(slider(speciesBox, spec, share, (v) => editForest((b) => {
        b.trees = b.trees.filter((t) => t.species !== sp.id);
        if (v > 0) b.trees.push({ species: sp.id, share: v });
      })));
    }
  };
  buildSpecies(hooks.allSpecies());

  // --- Ground plants: how much ground they cover, and which in what shares ---
  const groundBody = section(root, 'Ground plants', { tier: 'grass, ferns, flowers' });
  groundBody.append(el('p', { class: 'lead' }, 'Grass, ferns, flowers, leaf litter, heather and the like, planted when you export (with SRTG 0.6 or later). Each spot gets the plant that suits its light (the trees above), moisture (rain, water table, nearby water, hollows) and warmth.'));
  const editGround = (fn) => edit((b) => {
    b.ground ??= structuredClone(schema.defaultBiome.ground);
    b.plants ??= [];
    fn(b);
  });
  sliders(groundBody, schema.ground, (p) => cur()?.ground?.[p.id], (p, v) => editGround((b) => { b.ground[p.id] = v; }), syncers, 'ground');
  groundBody.append(groupLabel('Plants'));
  groundBody.append(el('p', { class: 'hint' }, 'Shares are relative; each plant also has to suit the spot.'));
  const range = ([lo, hi]) => (lo <= 0 && hi >= 1 ? 'any' : `${Math.round(lo * 100)}–${Math.round(hi * 100)}%`);
  for (const pl of schema.plants) {
    const spec = {
      id: pl.id, tier: 'plant', label: pl.name, min: 0, max: 1, step: 0.01, default: 0, unit: 'frac',
      hint: pl.form === 'floating'
        ? `On still, shallow fresh water; ${pl.cold_c} to ${pl.warm_c} °C.`
        : `Light ${range(pl.light)}, moisture ${range(pl.moisture)}, ${pl.cold_c} to ${pl.warm_c} °C${pl.under ? `, only under ${pl.under} trees` : ''}; on ${pl.soils.join(', ').replaceAll('_', ' ')}.`,
    };
    const share = () => {
      const b = cur();
      return b ? (b.plants ?? []).find((t) => t.plant === pl.id)?.share ?? 0 : undefined;
    };
    syncers.push(slider(groundBody, spec, share, (v) => editGround((b) => {
      b.plants = b.plants.filter((t) => t.plant !== pl.id);
      if (v > 0) b.plants.push({ plant: pl.id, share: v });
    })));
  }

  // --- Caves: how riddled the rock is, and what kinds ---
  const cavesBody = section(root, 'Caves', { tier: 'under the ground' });
  cavesBody.append(el('p', { class: 'lead' }, 'Tunnels, caverns and lava lakes under every continent, in the game and in exports; the kinds this continent has besides. They don\'t change the land, so the 3D view doesn\'t show them.'));
  const editCaves = (fn) => edit((b) => {
    b.caves ??= structuredClone(schema.defaultBiome.caves ?? Object.fromEntries(schema.caves.map((p) => [p.id, p.default])));
    fn(b);
  });
  sliders(cavesBody, schema.caves, (p) => (cur() ? cur().caves?.[p.id] ?? p.default : undefined), (p, v) => editCaves((b) => { b.caves[p.id] = v; }), syncers, 'caves');

  // --- Physics ---
  const physicsBody = section(root, 'Physics', { tier: 'the constants' });
  physicsBody.append(el('p', { class: 'lead' }, 'The constants the continent\'s biome was tuned with. Double-click any slider to reset it.'));
  for (const g of [...new Set(schema.engine.map((p) => p.group))]) {
    const d = el('details');
    d.append(el('summary', {}, g));
    const gb = el('div', { class: 'body' });
    d.append(gb);
    physicsBody.append(d);
    for (const spec of schema.engine.filter((p) => p.group === g && !WATER_ENGINE.includes(p.id))) {
      syncers.push(slider(gb, spec, () => cur()?.engine[spec.id], (v) => edit((b) => { b.engine[spec.id] = v; }), `engine.${spec.id}`));
    }
  }

  // --- View ---
  body = section(root, 'View', { open: true });
  const sizeSeg = el('div', { class: 'seg', role: 'group', 'aria-label': 'View detail' });
  for (const [size, label] of [[512, 'Normal'], [1024, 'High']]) {
    sizeSeg.append(el('button', { type: 'button', 'data-size': size, onclick: () => { state.view.size = size; syncSize(); hooks.viewChanged(); } }, label));
  }
  const syncSize = () => sizeSeg.querySelectorAll('button').forEach((b) => b.setAttribute('aria-pressed', String(+b.dataset.size === (state.view.size >= 1024 ? 1024 : 512))));
  syncSize();
  syncers.push(syncSize);
  body.append(
    el('div', { class: 'field-label' }, 'Detail'),
    sizeSeg,
    el('p', { class: 'hint' }, 'The view follows the camera: real blocks around it (within 256 blocks, or 512 on High), then rings of coarser columns, each twice as wide as the last, so a column is never more than a few pixels across, out to the whole continent. The ground is drawn smooth where the game draws it smooth. High takes longer after each change and uses more of the graphics card.'),
  );
  syncers.push(slider(body, {
    id: 'view_time', label: 'Time of day', tier: 'view', group: '', min: 0, max: 24, step: 0.25, default: 14, unit: 'clock',
    hint: 'Where the sun is: low and warm in the morning and evening, high at midday, the moon at night. Light, shadows, sky and haze follow it, as with a shader pack like Bliss.',
  }, () => state.view.time ?? 14, (v) => { state.view.time = v; hooks.timeChanged(); }));
  {
    // The sun follows the slider as it's dragged, not only when it's let go.
    const input = body.querySelector('.ctl:last-of-type input');
    input.addEventListener('input', () => { state.view.time = +input.value; hooks.timeChanged(); });
  }
  const floraLabel = el('label', { class: 'toggle' });
  const floraBox = el('input', { type: 'checkbox' });
  floraBox.addEventListener('change', () => { state.view.showFlora = floraBox.checked; hooks.floraToggled(); });
  floraLabel.append(floraBox, el('b', {}, 'Show trees, plants and structures'), el('span', {}, 'Where real blocks are drawn, as the game draws them from its own block models: trees whole near you and as leaf cubes further off, plants and structures near you, all casting shadows'));
  body.append(floraLabel);
  syncers.push(() => { floraBox.checked = state.view.showFlora !== false; });
  body.append(el('button', { type: 'button', class: 'btn', onclick: () => hooks.recentre() }, 'Look at the main river'));

  // --- Tree lab ---
  body = section(root, 'Tree lab', { tier: 'species' });
  const labDetails = body.parentElement;
  labDetails.addEventListener('toggle', () => hooks.labOpen(labDetails.open));
  body.append(el('p', { class: 'lead' }, 'Tune a tree species and watch it grow as exports grow it, block by block. Save it and continents can plant it (under Forest); saving a built-in species changes it everywhere it grows.'));
  const lab = () => state.lab;
  const labSelect = el('select', { 'aria-label': 'Species', style: selectStyle });
  labSelect.addEventListener('change', () => hooks.labPick(labSelect.value));
  body.append(el('div', { class: 'field-label' }, 'Species'), labSelect);
  const labNameInput = el('input', { type: 'text', 'aria-label': 'Species name', style: selectStyle });
  labNameInput.addEventListener('change', () => { lab().working.name = labNameInput.value.trim() || lab().working.name; hooks.labChanged(false); });
  const formSelect = el('select', { 'aria-label': 'Form', style: selectStyle });
  for (const [v, label] of Object.entries(FORMS)) formSelect.append(el('option', { value: v }, label));
  formSelect.addEventListener('change', () => { lab().working.form = formSelect.value; hooks.labChanged(true); });
  const woodSelect = el('select', { 'aria-label': 'Wood', style: selectStyle });
  for (const w of schema.woods) woodSelect.append(el('option', { value: w }, w.replaceAll('_', ' ')));
  woodSelect.addEventListener('change', () => { lab().working.wood = woodSelect.value; hooks.labChanged(true); });
  const leafSelect = el('select', { 'aria-label': 'Foliage', style: selectStyle });
  for (const l of schema.leaves) leafSelect.append(el('option', { value: l }, l.replaceAll('_', ' ')));
  leafSelect.addEventListener('change', () => { lab().working.leaf = leafSelect.value; hooks.labChanged(true); });
  const labGrid = el('div', { style: 'display:grid;grid-template-columns:1fr 1fr;gap:6px 8px' });
  const cell = (label, ctl) => { const d = el('div', { style: 'display:grid;gap:3px' }); d.append(el('div', { class: 'field-label', style: 'font-weight:500' }, label), ctl); return d; };
  labGrid.append(cell('Name', labNameInput), cell('Form', formSelect), cell('Bark', woodSelect), cell('Foliage', leafSelect));
  body.append(labGrid);
  // How to grow them: age, setting, how many, foliage shown.
  const seg = (label, options, get, set) => {
    const row = el('div', { class: 'seg', role: 'group', 'aria-label': label });
    for (const [v, text] of options) row.append(el('button', { type: 'button', 'data-v': String(v), onclick: () => { set(v); syncSeg(); } }, text));
    const syncSeg = () => row.querySelectorAll('button').forEach((b) => b.setAttribute('aria-pressed', String(b.dataset.v === String(get()))));
    syncers.push(syncSeg);
    body.append(el('div', { class: 'field-label' }, label), row);
  };
  seg('Grown', [[0, 'Young'], [1, 'Half-grown'], [2, 'Grown']], () => lab().class, (v) => { lab().class = v; hooks.labChanged(true); });
  seg('Setting', [[false, 'In a forest'], [true, 'In the open']], () => lab().open, (v) => { lab().open = v; hooks.labChanged(true); });
  seg('Variants', [[1, '1'], [2, '2'], [4, '4'], [6, '6']], () => lab().count, (v) => { lab().count = v; hooks.labChanged(true); });
  seg('Foliage', [['solid', 'Solid'], ['see-through', 'See-through'], ['hidden', 'Hidden']], () => lab().foliage, (v) => { lab().foliage = v; hooks.labFoliage(); });
  syncers.push(slider(body, {
    id: 'lab_size', label: 'Biome tree size', tier: 'lab', group: '', min: 0.5, max: 1.6, step: 0.05, default: 1, unit: '×',
    hint: 'A biome\'s Forest scales its trees by this (Tree size); 1 grows the species as described.',
  }, () => lab().size, (v) => { lab().size = v; hooks.labChanged(true); }));
  const labInfo = el('p', { class: 'note' });
  body.append(labInfo);
  sliders(body, schema.tree, (p) => lab().working.shape[p.id], (p, v) => { lab().working.shape[p.id] = v; hooks.labChanged(true); }, syncers);
  body.append(el('div', { class: 'field-label', style: 'margin-top:8px' }, 'Keep it'));
  const labSaveBtn = el('button', { type: 'button', class: 'btn primary' }, 'Save');
  const labRevertBtn = el('button', { type: 'button', class: 'btn' }, 'Discard changes');
  const labDeleteBtn = el('button', { type: 'button', class: 'btn' });
  const labRow = el('div', { class: 'row' });
  labRow.append(labSaveBtn, labRevertBtn);
  const asNewRow = el('div', { class: 'row' });
  const asNewInput = el('input', { type: 'text', placeholder: 'Name, e.g. Wind-bent pine', 'aria-label': 'New species name' });
  const asNewBtn = el('button', { type: 'button', class: 'btn' }, 'Save as new species');
  asNewRow.append(asNewInput, asNewBtn);
  const labNote = el('p', { class: 'note' });
  body.append(labRow, asNewRow, labDeleteBtn, labNote);
  const say = (text, bad = false) => { labNote.textContent = text; labNote.classList.toggle('bad', bad); };
  labSaveBtn.addEventListener('click', () => say(hooks.labSave()));
  labRevertBtn.addEventListener('click', () => say(hooks.labRevert()));
  labDeleteBtn.addEventListener('click', () => say(hooks.labDelete()));
  const saveAsNew = () => {
    const name = asNewInput.value.trim();
    if (!name) { say('Give the new species a name first.', true); return; }
    say(hooks.labSaveAs(name));
    asNewInput.value = '';
  };
  asNewBtn.addEventListener('click', saveAsNew);
  asNewInput.addEventListener('keydown', (e) => { if (e.key === 'Enter') saveAsNew(); });
  const syncLab = () => {
    const l = lab();
    if (!l?.working) return;
    const list = hooks.allSpecies();
    labSelect.replaceChildren(...list.map((sp) => el('option', { value: sp.id }, `${sp.name}${sp.mine ? ' (yours)' : sp.edited ? ' (edited)' : ''}`)));
    labSelect.value = l.id;
    labNameInput.value = l.working.name;
    formSelect.value = l.working.form;
    woodSelect.value = l.working.wood;
    leafSelect.value = l.working.leaf;
    const status = hooks.labStatus();
    labSaveBtn.disabled = !status.dirty;
    labRevertBtn.disabled = !status.dirty;
    labDeleteBtn.hidden = !status.mine && !status.edited;
    labDeleteBtn.textContent = status.mine ? `Delete ${l.working.name}` : 'Back to the built-in species';
  };

  // --- Reference photos ---
  body = section(root, 'Reference photos', { tier: 'tune toward' });
  body.append(el('p', { class: 'lead' }, 'Photos of the place you are after. Add your own (they stay on this computer, in the tuner\'s data folder; paste one with Ctrl+V while this section is open), then click one to lay it over the 3D view and turn the camera until the land lines up.'));
  const refInput = el('input', { type: 'file', accept: 'image/*', multiple: '', hidden: '' });
  refInput.addEventListener('change', async () => { refNote.textContent = await hooks.refAdd([...refInput.files]); refInput.value = ''; });
  const refAddBtn = el('button', { type: 'button', class: 'btn' }, 'Add photos…');
  refAddBtn.addEventListener('click', () => refInput.click());
  const refGrid = el('div', { class: 'refs' });
  const refNote = el('p', { class: 'note' });
  const refModes = el('div', { class: 'seg', role: 'group', 'aria-label': 'Photo shown' });
  for (const [v, label] of [['over', 'Over the view'], ['beside', 'In a corner']]) {
    refModes.append(el('button', { type: 'button', 'data-v': v, onclick: () => { state.view.refMode = v; hooks.refShow(state.view.refShown); syncRefs(); } }, label));
  }
  body.append(refAddBtn, refInput, refGrid, refNote, el('div', { class: 'field-label' }, 'Shown'), refModes);
  syncers.push(slider(body, {
    id: 'ref_opacity', label: 'Photo opacity', tier: 'refs', group: '', min: 0.1, max: 1, step: 0.05, default: 0.5, unit: 'frac',
    hint: 'Over the view: how much of the photo shows over the terrain.',
  }, () => state.view.refOpacity ?? 0.5, (v) => { state.view.refOpacity = v; hooks.refShow(state.view.refShown); }));
  syncers.push(slider(body, {
    id: 'view_fov', label: 'View angle', tier: 'refs', group: '', min: 20, max: 100, step: 1, default: 70, unit: '°',
    hint: 'The camera\'s field of view, top to bottom. A phone photo is about 50°, a telephoto shot 10–25°; match it to line the land up.',
  }, () => state.view.fov ?? 70, (v) => { state.view.fov = v; hooks.fovChanged(); }));
  const keepViewBtn = el('button', { type: 'button', class: 'btn' }, 'Keep this view with the photo');
  keepViewBtn.addEventListener('click', () => { refNote.textContent = hooks.refKeepView(); });
  body.append(keepViewBtn);
  const refsDetails = body.parentElement;
  addEventListener('paste', async (e) => {
    if (!refsDetails.open) return;
    const files = [...(e.clipboardData?.items ?? [])].filter((i) => i.type.startsWith('image/')).map((i) => i.getAsFile()).filter(Boolean);
    if (files.length) { e.preventDefault(); refNote.textContent = await hooks.refAdd(files); }
  });
  const syncRefs = () => {
    refModes.querySelectorAll('button').forEach((b) => b.setAttribute('aria-pressed', String(b.dataset.v === (state.view.refMode ?? 'over'))));
  };
  syncers.push(syncRefs);
  /** Thumbnails: [{ name, url }]. */
  const setRefs = (list) => {
    refGrid.replaceChildren(...list.map(({ name, url }) => {
      const fig = el('figure', { title: name });
      if (name === state.view.refShown) fig.classList.add('on');
      const img = el('img', { src: url, alt: name });
      const x = el('span', { class: 'x', role: 'button', 'aria-label': `Remove ${name}` }, '×');
      x.addEventListener('click', async (e) => { e.stopPropagation(); refNote.textContent = await hooks.refDelete(name); });
      fig.addEventListener('click', () => { hooks.refShow(state.view.refShown === name ? null : name); });
      fig.append(img, x);
      return fig;
    }));
    if (!list.length) refGrid.append(el('p', { class: 'hint', style: 'grid-column: 1 / -1' }, 'No photos yet.'));
  };

  // --- Stages ---
  body = section(root, 'Pipeline stages', { tier: 'see what each adds' });
  for (const st of schema.stages) {
    const label = el('label', { class: 'toggle' });
    const cb = el('input', { type: 'checkbox' });
    cb.addEventListener('change', () => { s.stages[st.id] = cb.checked; hooks.changed(true); });
    label.append(cb, el('b', {}, st.label), el('span', {}, st.hint));
    body.append(label);
    syncers.push(() => { cb.checked = !!s.stages[st.id]; });
  }

  // --- Export to Minecraft ---
  body = section(root, 'Export to Minecraft', { tier: 'play it' });
  const exportDetails = body.parentElement;
  const mcNote = el('p', { class: 'lead' }, 'Looking for Minecraft…');
  body.append(mcNote);
  body.append(el('div', { class: 'field-label' }, 'World name'));
  const exportName = el('input', { type: 'text', 'aria-label': 'World name', style: 'width:100%;font:12.5px var(--mono);padding:5px 8px;border:1px solid var(--line);border-radius:6px;background:var(--bg);color:var(--fg)' });
  body.append(exportName);
  const EXPORT_SIZES = [[1024, '~17 MB · seconds'], [2048, '~70 MB · ~5 s'], [4096, '~280 MB · ~15 s'], [8192, '~1.1 GB · ~1 min']];
  // The exporter writes at most this many blocks across.
  const MAX_EXPORT = 16384;
  let exportSize = 2048, creative = true;
  // Whether exports can plant trees and ground plants (the mod 0.6 or later is installed).
  let treesPossible = false, plantsPossible = false;
  const sizeRow = el('div', { class: 'seg', role: 'group', 'aria-label': 'Export size' });
  const sizeHint = el('p', { class: 'hint' });
  // Rough cost of a square export: ~17 MB and ~1 s per 1024².
  const cost = (size) => {
    const k = (size / 1024) ** 2;
    const mb = 17 * k;
    const secs = Math.max(1, Math.round(0.9 * k));
    return `~${mb >= 1000 ? `${(mb / 1000).toFixed(1)} GB` : `${Math.round(mb)} MB`} · ~${secs >= 90 ? `${Math.round(secs / 60)} min` : `${secs} s`}`;
  };
  const syncExportSize = () => {
    const world = hooks.worldSize();
    const whole = sizeRow.querySelector('[data-size="world"]');
    whole.textContent = world ? `Whole world (${world / 1024}k)` : 'Whole world';
    whole.disabled = !world || world > MAX_EXPORT;
    if (exportSize === 'world' && whole.disabled) exportSize = 2048;
    sizeRow.querySelectorAll('button').forEach((b) => b.setAttribute('aria-pressed', String(b.dataset.size === String(exportSize))));
    sizeHint.textContent = exportSize === 'world'
      ? `The whole simulated square, ${world} × ${world} blocks. ${cost(world)}.`
      : `${exportSize} × ${exportSize} blocks, centred where the view looks. ${EXPORT_SIZES.find(([sz]) => sz === exportSize)[1]}.${world > MAX_EXPORT ? ` This world is ${world} blocks across, too big to export whole (up to ${MAX_EXPORT}).` : ''}`;
    if (exportDetails.open) hooks.exportPreview(exportSize);
  };
  for (const [size] of EXPORT_SIZES) {
    sizeRow.append(el('button', { type: 'button', 'data-size': size, onclick: () => { exportSize = size; syncExportSize(); } }, `${size / 1024}k`));
  }
  sizeRow.append(el('button', { type: 'button', 'data-size': 'world', onclick: () => { exportSize = 'world'; syncExportSize(); } }, 'Whole world'));
  body.append(el('div', { class: 'field-label' }, 'Area'), sizeRow, sizeHint);
  const modeRow = el('div', { class: 'seg', role: 'group', 'aria-label': 'Game mode' });
  for (const [c, label] of [[true, 'Creative'], [false, 'Survival']]) {
    modeRow.append(el('button', { type: 'button', 'data-c': String(c), onclick: () => { creative = c; syncGameMode(); } }, label));
  }
  const syncGameMode = () => modeRow.querySelectorAll('button').forEach((b) => b.setAttribute('aria-pressed', String((b.dataset.c === 'true') === creative)));
  syncGameMode();
  body.append(el('div', { class: 'field-label' }, 'Game mode'), modeRow);
  const exportBtn = el('button', { type: 'button', class: 'btn primary' }, 'Export world');
  const exportProgress = el('progress', { max: 1, value: 0, style: 'width:100%', hidden: '' });
  const exportNote = el('p', { class: 'note' });
  body.append(exportBtn, exportProgress, exportNote);
  exportBtn.addEventListener('click', async () => {
    exportBtn.disabled = true;
    exportProgress.hidden = false;
    exportProgress.value = 0;
    exportNote.classList.remove('bad');
    exportNote.textContent = 'Exporting…';
    try {
      const r = await hooks.exportWorld({ name: exportName.value.trim() || 'Terrain', size: exportSize, creative });
      const tall = r.worldHeight > 384
        ? [` The terrain reaches Y ${r.maxY}, so the save includes a datapack raising the world to ${r.worldHeight} blocks tall. Open it in Minecraft ${r.version}; if the game ever offers `, el('b', {}, 'Safe Mode'), ' for this world, cancel, because Safe Mode drops the datapack and cuts everything above Y 320 off for good.']
        : [];
      const flora = [r.trees && `${r.trees.toLocaleString()} trees`, r.plants && `${r.plants.toLocaleString()} ground plants`].filter(Boolean).join(' and ');
      const builds = r.structures ? ` It has ${r.structures} structure${r.structures === 1 ? '' : 's'}.` : '';
      const layers = r.layerBlocks
        ? ` It uses SRTG's ${flora ? `layer blocks and has ${flora}` : 'layer blocks'}, so keep the mod installed to play it.`
        : '';
      const noTrees = treesPossible && !r.trees
        ? ' No trees were planted: the forest has no species (see Forest).'
        : '';
      const noPlants = plantsPossible && !r.plants
        ? ' No ground plants were placed: the continent has no ground plants (see Ground plants).'
        : '';
      // Set as text: the world's name is the player's and the version comes from the game's jar.
      exportNote.replaceChildren('Saved ', el('b', {}, r.name), ` (${r.chunks.toLocaleString()} chunks, ${r.megabytes.toFixed(0)} MB, ${r.seconds.toFixed(1)} s).`, ...tall,
        `${layers}${builds}${noTrees}${noPlants}`, el('br'), `Open Minecraft ${r.version} → Singleplayer. You spawn at ${r.spawn.join(' ')}; beyond the exported area is flat ocean.`);
    } catch (e) {
      exportNote.textContent = `Export failed: ${e}`;
      exportNote.classList.add('bad');
    }
    exportBtn.disabled = false;
    exportProgress.hidden = true;
  });
  exportDetails.addEventListener('toggle', () => hooks.exportPreview(exportDetails.open ? exportSize : null));
  syncExportSize();

  // --- Settings JSON ---
  // The settings of the permutation on screen, as the 3D view and exports are made from them. The
  // game reads world.json instead, which Use in Minecraft writes from the saved continents.
  body = section(root, 'Settings JSON', { tier: 'what the view and exports use' });
  const ta = el('textarea', { class: 'export', readonly: '', 'aria-label': 'Current settings as JSON' });
  ta.addEventListener('focus', () => ta.select());
  body.append(ta);
  body.parentElement.addEventListener('toggle', () => { ta.value = JSON.stringify(s, null, 2); });

  return {
    sync() { syncers.forEach((f) => f()); speciesSyncers.forEach((f) => f()); syncLab(); },
    /** Species were saved or deleted: the Forest sliders list them again. */
    speciesChanged() { buildSpecies(hooks.allSpecies()); speciesSyncers.forEach((f) => f()); syncLab(); },
    setRefs(list) { setRefs(list); },
    /** What the lab grew: heights and reaches of the variants. */
    setLabInfo(text) { labInfo.textContent = text; },
    setSubtitle(text) { sub.textContent = text; },
    setLayoutNote(text, bad = false) { layoutNote.textContent = text; layoutNote.classList.toggle('bad', bad); },
    /** What the backend found: { found, version, savesDir, … }, or { found, tooOld } when every
     * release installed is older than the exporter can write for. */
    setMinecraft(info, defaultName) {
      exportName.value ||= defaultName;
      treesPossible = !!info.trees;
      plantsPossible = !!info.plants;
      if (info.tooOld) {
        mcNote.textContent = info.tooOld;
        mcNote.classList.add('bad');
        exportBtn.disabled = true;
      } else if (info.found) {
        const how = info.native ? `in ${info.version}'s own save format` : `in 1.21.5's format, which ${info.version} upgrades on first load`;
        const trees = info.trees
          ? ' Biomes get their trees and ground plants.'
          : info.layerMod ? ' Trees and ground plants need version 0.6 of the mod or later, so this export has neither.' : '';
        const partial = info.layerMod
          ? `Partial heights use SRTG's layer blocks (${info.layerMod} is in your mods folder), so these worlds need the mod.${trees}`
          : 'Partial heights round to whole blocks (snow keeps its layers) and there are no trees; install SRTG for smooth layers and forests.';
        mcNote.textContent = `Writes a new save for Minecraft ${info.version} (the newest release installed) ${how}, into ${info.savesDir}. ${partial}`;
      } else {
        mcNote.textContent = 'No Minecraft installation found, so there is nowhere to export to. Install the game with the official launcher and run it once.';
        mcNote.classList.add('bad');
        exportBtn.disabled = true;
      }
    },
    /** The world's size changed (a new continent): refresh the whole-world export option. */
    worldResized() { syncExportSize(); },
    setExportProgress(done, total) {
      exportProgress.max = total;
      exportProgress.value = done;
      exportNote.textContent = `Writing region ${Math.min(done + 1, total)} of ${total}…`;
    },
    /** The saved continents and the built-in biomes to start one from (see setLibrary). */
    setLibrary(lib) { setLibrary(lib); syncCard(); },
  };
}

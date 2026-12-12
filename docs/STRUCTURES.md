# Structures

Each continent may hold a structure or two of its place: a Mediterranean village, a research station on the ice, an abandoned mine in the hills. There are 63 kinds, built from 202 templates: villages laid out anew at every site, hamlets and camps, and single buildings from castles to bird hides.

* New worlds have them. The Customize screen's *SRTG Structures…* page turns them off, or any one kind off, rarer or commoner. A world whose definition has no `structures` has none, and must stay that way: its chunks still to come have to match those already made.
* Kinds marked `since: 1` (the rope bridge, the ice cave, the shipwrecks) are only in worlds of generation 1 or later, so older worlds plan their continents as they always did.
* Vanilla's own structures are off by default. The *Vanilla Structures…* page turns them all on, or each set on or off at a rate. They come in the vanilla biomes the continents' ground has.
* The tuner plans a continent's structures as the game would and draws them in its 3D view. Its exports build them into the save.
* Each kind's picture on the Customize screen is drawn by `python -I structures/thumbs.py`. `python -I structures/preview.py <world>` writes a flat world with every template on its own plot, which is the quickest way to look at them all.

## How they're made

**The builds** (Python, `structures/`): `kit.py` is a grid of block states (y 0 is the ground floor's feet; cells left empty keep the terrain, air carves it) with walls, roofs (gable, hip, shed, cone, flat), doors, windows with shutters and sills, beds, stairs and spiral stairs, ladders, turning by quarter turns, and joining of fences, panes, bars and walls as the game would; every state is checked against the game's block list (`blocks_26_3.json`, its data report). `decor.py` is the furniture (tables and chairs, kitchens, beds and nightstands, shelves of books and pots, chandeliers and lamps, rugs, banners, flower boxes, crops, pergolas of vines). The pieces are in `structures/pieces/`: `medi*.py` the Mediterranean village (28 houses in 6 colour schemes, the church and campanile, osteria, bakery, loggia, olive press, windmill, palazzo, fountain, well, shrine, quay and fish store), `parts.py` shared ones (log cabins, tents, huts, fences, trees), and a module for each part of the world (`classic`, `nordic`, `americas`, `asia`, `south`, `europe`); `medi_set.py` and `more_sets.py` list the templates and the kinds.

**The checker** (`checks.py`) runs on every template, and one with an error doesn't go in: everywhere a player is meant to go must be reachable on foot from the door (steps of 0.6, jumps of 1.25, drops of 3, ladders and vines, 1.8 blocks of headroom), no block may float (unattached to the ground), doors must open onto floor, the inside must be lit (block light by flood fill, unless it's a ruin or a mine), and rooms open to the sky are found by flooding the outdoor air in from the box's edges. `render.py` draws a template from above and from its corners for review. `library.py` builds and checks them all and writes `crates/mc-export/src/structures/library.bin` (a palette of block states, each with its quarter turn, then the templates' cells, block entities, entities, anchors, and the kinds as JSON), which the generator embeds.

**Builds made by people** (`builds/`, read by `builds.py`): structure files saved in the game by structure blocks, in the builders' preview world (`preview.py --builders`; [BUILDING.md](BUILDING.md) says how). Each keeps the box of the template it replaces and takes the rest from it (where its ground is levelled, the hill it is cut into, its foundation); structure void keeps the land, air carves it, and structure blocks in Data mode mark its door, its posts and stilts carried down (`pile`). `library.py` writes a build beside the template it replaces, with the generation `builds/builds.json` gives it, and the planning takes it in place of that template only in worlds of that generation or later (`Kind::in_generation`), so older worlds plan as they always did. Builds are judged by eye: the checks are shown for them and never keep one out. `test_builds.py` saves every template as its structure blocks would and reads it back unchanged.

**Placing them** (Rust, `crates/mc-export/src/structures/`): each continent plans its structures once, when it is first built, from the world's seed, so a world always has the same ones (`plan.rs`). For each kind whose continents include the recipe's name or one of its regions' biomes (`*` is any, less an `exclude` list) it rolls how many (below), scores the continent's grid for the kind's site, refines steep sites (cliffs, headlands, hillsides, gorges) by sampling the ground itself every 4 blocks round each candidate, and fits the structure there. On a continent of mixed biomes (Customize's *Biomes: Mixed*) a kind named for one of its biomes stands only in that biome's regions, centre and corners, and a kind of any continent stands anywhere but in the regions of a biome it excludes; how many it gets comes from those regions' share of the land and coast. So a Nordic farmstead stays among the lakes and a Mediterranean village by the Mediterranean coast. A continent of one biome plans as it always has (`kind_regions` in `plan.rs`):

| Fit | How it sits |
|---|---|
| `pad` | Turned the way that suits the ground best, levelled to the middle height of the ground under it and eased back into the land (on a headland, the high ground rather than a ledge at its foot). |
| `summit` | On the highest ground, its foundations going down where the ground falls away. |
| `cut` | Into a hillside, its door downhill: the yard in front levelled, the hill kept behind its face. Over what it runs into (a mine's tunnel, a monastery's rock, terraces) the ground stands at least as high as the build needs: raised where the land is lower, falling away round it a block in a block, sloping down beside its yard. Sites where the land drops away under the yard (a ridge) are passed over. |
| `brink` | On a cliff's edge or a bluff: high ground, its front over the drop or the sea, its foundations down the drop rather than ground filled out over it. |
| `shore`, `waterfront` | Its front over the sea (or over any water), its back on land, stilts and piles down to the bed. |
| `span` | A bridge over a gorge: its two pads (the abutments) on ground of about one height (within 8), levelled to it, and the ground under everything between them lower than its floor (5 or more under its middle third; by the banks the floor may run into the lip), the deeper the better and a river under it better still. Looked for 48 blocks round the spot, each of its lengths tried; the gorge between the abutments is left as it is. |
| `seabed` | On the sea floor as it lies (all of it under the sea, deep enough to cover it), sunk into it to its waterline; void cells keep the sea (and the sand in its bilge). Only the sea's plants are kept off it. |

Villages (`village.rs`) are laid out at each site from their parts, so no two are alike: a plaza with its fountain and benches, the landmark facing it (a church, an ermita), main roads walked out from the plaza (steering round water and steep ground, climbing a block at a time), lanes off them, houses from a shuffled bag along every road with their doors to it, the special buildings near the plaza, a harbour on the shore, outlying farms, street lamps and trees, things on the outskirts, animals. Levelled ground two or more blocks above its neighbour gets a terrace wall; roads get their paving and steps. Hamlets and camps (`cluster`) put their landmark at the centre and their huts round it, doors facing in, paths between.

**The land's own ground.** A template's lawns, yards of earth, terrace fills, pads of snow and desert floors aren't laid as blocks: the export takes out every column that is only grass, dirt, snow block or sand from its foot up and keeps its height instead, and the generator levels the land itself to it. So the ground under and round a structure is the continent's own (its smooth layers, its colours, its plants: the Andes' yellow grass grows on the Inca terraces), and where the land there is bare rock (a terrace on a crag) it takes the soil of the land round it. Levelled ground is eased back into the land over a width that grows with the height it bridges (filled ground falls away as an embankment, never more than 8 blocks deep and less farther out, so a gully beside it stays a gully; cut ground slopes back over up to 12 blocks), its edge wavering a little, so no levelling leaves a sheer face but a cut's own; faces a cut or a hill leaves show rock under a lip of turf, not bands of soil. Structures cut into slopes are set only where the land rises behind them: a site's cost counts the fill it would need (its worst tenth, and its yard's deepest) and how deep it would dig. Plants grow up to a block from a structure's walls.

**In the chunks:** a site's ground is applied first (levelled, raised, water dried), trees and caves are kept off what it covers and plants off what it stands on, then its blocks are laid over everything but bedrock; foundations and stilts go down to the ground. Block entities (chests and barrels with vanilla loot tables, signs, lecterns with books, decorated pots, banners, suspicious gravel with archaeology loot) are set as the chunk is built; entities (horses, llamas, sheep, cats, boats, minecarts) are spawned once, when the chunk is first generated. Each structure also carries *anchors*: named places in it (its door, a post and a role such as `harbour_master` or `monk`, a counter, a store). The door's places and turns the structure; nothing uses the others yet.

## How many, and where

Each kind has its own rules, so it can be rare, certain, or common by area:

| Setting | Meaning |
|---|---|
| `chance` | The chance a continent gets one at all (0 to 1). With `min` 0, a continent may have none. |
| `min` | How many it always has (1 guarantees one). |
| `per_km2` | More by land area: on average this many more per km² of land (a Poisson draw, so the count varies). |
| `per_km_coast` | The same by coastline length, for coastal things (lighthouses, stilt shacks, watchtowers). |
| `max` | At most this many. |
| `spacing` | The least distance (blocks) between two of the kind; from other kinds, the lesser of the two kinds' spacings, kept between 120 and 260. |
| `site` | Where one may stand (below). |

At the default scale (×0.85) continents are about 3.5 to 9 km across, 5 to 60 km² of land, so most continents get one or two of each of their kinds and some none. On the Customize screen each kind is *None*, *Rare*, *Uncommon*, *Normal*, *Common* or *Very common*: ×¼, ½, 1, 2 or 4 its chance and its numbers by area (above Normal its `max` grows with it). The world's definition keeps them as `structures: {enabled, rates: {kind: rate}}`.

**Sites** are rules over the continent's grid (32 blocks a cell): `coast_town` (land near the sea, gently sloping), `town`, `riverside`, `lakeside`, `shore`, `wetland`, `headland` (high ground with the sea round it), `cliff` (a drop to the sea), `summit` (the highest ground around), `slope_view` (high slopes), `hillside`, `gorge`, `glacier` (on thick ice), `ice_shore`, `islet`, `forest`, `flat`, `high_flat`, `peak_camp` (the highest tenth of the land), `any`, `open_sea` (sea 100 blocks or more out from the coast, 10 to 70 deep).

## The kinds in the game

| Kind | Continents | Site, fit | How many: chance; more by area; at most |
|---|---|---|---|
| **Mediterranean Village** | Mediterranean Coast, Cape Formentor | coast_town, village | 0.95; 0.025 per km²; 3 |
| **Fire Lookout** | Blue Ridge, Mountain Forest | summit, summit | 0.85; 0.006 per km²; 2 |
| **Alpine Rifugio** | Dolomites | slope_view, pad | 0.9; 0.008 per km²; 2 |
| **Alpine Chapel** | Dolomites | high_flat, pad | 0.75; 0.006 per km²; 2 |
| **Highland Castle** | Highland Glens | lakeside, pad | 0.9; none; 1 |
| **Highland Bothy** | Highland Glens, Ben Nevis | any, pad | 0.8; 0.008 per km²; 2 |
| **Summit Observatory Ruins** | Ben Nevis | summit, summit | 1; none; 1 |
| **Mountain Shrine** | Cherry Valleys | slope_view, pad | 0.9; 0.006 per km²; 2 |
| **Arctic Research Station** | The Arctic | ice_shore, pad | 0.95; none; 1 |
| **Abandoned Whaling Station** | The Arctic | shore, pad | 0.7; none; 1 |
| **Abandoned Mine** | any (not Bora Bora, Moorea, Florida Keys, Everglades, Las Marismas, The Arctic, Muldrow Glacier) | hillside, cut | 0.5; 0.006 per km²; 2 |
| **Lighthouse** | any (not Cape Formentor, Big Sur, Dells of the Wisconsin, Lake Country, Lakes of Killarney, Lake Kivu, Lena Pillars, Everglades) | headland, pad | 0.45; 0.008 per km of coast; 2 |
| **Formentor Lighthouse** | Cape Formentor | headland, pad | 1; none; 1 |
| **Watchtower** | Cape Formentor, Mediterranean Coast | headland, pad | 0.7; 0.01 per km of coast; 2 |
| **Lakeside Sauna** | Lake Country | lakeside, pad | 0.9; 0.015 per km²; 3 |
| **Tower House** | Lakes of Killarney | lakeside, pad | 0.9; none; 1 |
| **Abbey Ruins** | Lakes of Killarney | flat, pad | 0.75; none; 1 |
| **Sea Fort** | Florida Keys | shore, pad | 0.8; none; 1 |
| **Stilt Shacks** | Florida Keys | shore, shore | 0.85; 0.01 per km of coast; 2 |
| **Log Chapel** | Grand Tetons | flat, pad | 0.85; none; 1 |
| **Point Sur Light** | Big Sur | headland, pad | 0.95; none; 1 |
| **Cliff Cabin** | Big Sur | slope_view, brink | 0.8; 0.008 per km²; 2 |
| **Borax Works** | Death Valley | flat, pad | 0.85; none; 1 |
| **River Mill** | Dells of the Wisconsin, Mountain Forest | riverside, pad | 0.8; 0.006 per km²; 2 |
| **Riverboat Landing** | Dells of the Wisconsin | riverside, waterfront | 0.8; none; 1 |
| **Ranger Station** | Everglades | wetland, waterfront | 0.85; none; 1 |
| **Gold Claim Cabin** | Muldrow Glacier | riverside, pad | 0.8; 0.008 per km²; 2 |
| **Karst Pagoda** | Kweilin Karst | summit, summit | 0.9; 0.006 per km²; 2 |
| **Cliff Monastery** | Himalayas | slope_view, pad | 0.9; none; 1 |
| **River Ferry** | Lena Pillars | riverside, waterfront | 0.8; none; 1 |
| **Marae** | Bora Bora, Moorea | flat, pad | 0.85; none; 1 |
| **Ghoufi Cliff Houses** | Abiod Valley | hillside, cut | 0.9; none; 1 |
| **Fortified Granary** | Abiod Valley, Ahaggar Mountains | flat, pad | 0.75; none; 1 |
| **Assekrem Hermitage** | Ahaggar Mountains | summit, summit | 1; none; 1 |
| **Colchian Fortress** | Colchis | slope_view, pad | 0.85; none; 1 |
| **Swallow's Nest** | Crimean Peninsula | cliff, brink | 0.9; none; 1 |
| **Cave Monastery** | Crimean Peninsula | cliff, cut | 0.8; none; 1 |
| **Wooden Church** | Apuseni Mountains | any, pad | 0.85; 0.006 per km²; 2 |
| **Sheepfold** | Apuseni Mountains | high_flat, pad | 0.8; 0.008 per km²; 2 |
| **Bird Hide** | Las Marismas | wetland, waterfront | 0.8; 0.006 per km²; 2 |
| **Inca Ruins** | Andes: the Apurímac | hillside, cut | 0.9; none; 2 |
| **Rope Bridge** (Q'eswachaka) | Andes: the Apurímac | gorge, span (floors of 20, 28, 36 or 44 blocks) | 1.0; none; 2 |
| **Ice Cave** (Scărișoara) | Apuseni Mountains | high_flat, pad | 1.0; none; 1 |
| **Shipwreck** | any with a coast (not the lake continents) | open_sea, seabed | 0.5; 0.006 per km of coast; 2 |
| **Nordic Farmstead** | Lake Country | flat, cluster | 0.8; 0.008 per km²; 2 |
| **Mountain Homestead** | Blue Ridge, Mountain Forest | flat, cluster | 0.8; 0.008 per km²; 2 |
| **Logging Camp** | Redwood Coast | forest, cluster | 0.8; 0.008 per km²; 2 |
| **Rice Hamlet** | Cherry Valleys | flat, cluster | 0.8; 0.008 per km²; 2 |
| **River Village** | Kweilin Karst | riverside, cluster | 0.8; 0.008 per km²; 2 |
| **Base Camp** | Himalayas | peak_camp, cluster | 0.8; 0.008 per km²; 2 |
| **Yakut Village** | Lena Pillars | flat, cluster | 0.8; 0.008 per km²; 2 |
| **Polynesian Village** | Bora Bora, Moorea | shore, cluster | 0.8; 0.008 per km²; 2 |
| **Savanna Village** | Bateke Plateaus | flat, cluster | 0.8; 0.008 per km²; 2 |
| **Field Research Camp** | Bateke Plateaus | any, cluster | 0.6; 0.008 per km²; 1 |
| **Tuareg Camp** | Ahaggar Mountains, Dunes | flat, cluster | 0.8; 0.008 per km²; 2 |
| **Gorilla Research Camp** | Lake Kivu | forest, cluster | 0.85; 0.008 per km²; 1 |
| **Fishing Village** | Lake Kivu | lakeside, cluster | 0.8; 0.008 per km²; 2 |
| **Tea Hamlet** | Colchis | high_flat, cluster | 0.8; 0.008 per km²; 2 |
| **Mormon Row** | Grand Tetons | flat, cluster | 0.9; 0.008 per km²; 2 |
| **Glacier Base Camp** | Muldrow Glacier | glacier, cluster | 0.9; 0.008 per km²; 1 |
| **Chickee Camp** | Everglades | flat, cluster | 0.85; 0.008 per km²; 2 |
| **Ghost Town** | Death Valley, Sonoran Desert, Canyons | flat, village | 0.85; 0.01 per km²; 2 |
| **El Rocio** | Las Marismas | town, village | 0.95; none; 1 |

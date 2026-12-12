//! Every tunable number lives here. Each struct is declared once through `params!`, which
//! produces the struct, its defaults and the schema the tuner turns into sliders, so adding
//! a field is all it takes to get a new control.
//!
//! A **biome** is a complete recipe for one kind of terrain: its landform, rock, climate,
//! water and the physics constants it was tuned with. A continent is cut into **regions**,
//! each simulated from its own copy of a biome, so tuning one region never changes another.

use serde::{Deserialize, Serialize};

/// UI metadata for one numeric parameter.
#[derive(Clone, Debug, Serialize)]
pub struct ParamSpec {
    /// The field's name in its struct, which is also its key in saved settings.
    pub id: &'static str,
    /// The name its control shows.
    pub label: &'static str,
    /// Which struct it belongs to: "biome", "engine", "water", "placement", "caves", "flora",
    /// "ground" or "tree", or a landform's own ("canyon", "dunes", "savanna", "peat", "chalk",
    /// "fjords", "keys", "lagoon", "plateau"), all per biome; or "continent", "world" or
    /// "worldgen".
    pub tier: &'static str,
    /// The heading its control is listed under.
    pub group: &'static str,
    /// The lowest value its slider goes to.
    pub min: f32,
    /// The highest value its slider goes to.
    pub max: f32,
    /// The slider's step: values are whole multiples of it.
    pub step: f32,
    /// The value it has unless set.
    pub default: f32,
    /// Display unit. "frac" means a 0–1 value shown as a percentage, and "on/off" a setting that
    /// is on or off (1 or 0), shown as a switch.
    pub unit: &'static str,
    /// What the value does, in a sentence or two, shown under its control.
    pub hint: &'static str,
}

macro_rules! params {
    (
        $(#[$meta:meta])*
        pub struct $name:ident in $tier:literal {
            $( $field:ident : $label:literal, $group:literal, [$min:literal, $max:literal, $step:literal],
               $def:literal, $unit:literal, $hint:literal; )*
        }
    ) => {
        $(#[$meta])*
        #[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
        #[serde(default)]
        pub struct $name { $(
            // (Each field's doc is its label and hint; its range, unit and default are in `schema()`.)
            #[doc = concat!($label, ": ", $hint, ".")]
            pub $field: f32, )* }

        impl Default for $name {
            fn default() -> Self { Self { $( $field: $def, )* } }
        }

        impl $name {
            /// What a control for each field needs, in the order the fields are declared: its
            /// id, label, tier, group, range, step, default, unit and hint.
            pub fn schema() -> Vec<ParamSpec> {
                vec![ $( ParamSpec {
                    id: stringify!($field), label: $label, tier: $tier, group: $group,
                    min: $min, max: $max, step: $step, default: $def, unit: $unit, hint: $hint,
                }, )* ]
            }

            /// Weighted mean of every field (weights should sum to 1): how a column between
            /// biomes blends their values.
            pub fn mix<'a>(parts: impl IntoIterator<Item = (&'a Self, f32)> + Clone) -> Self {
                Self { $( $field: parts.clone().into_iter().map(|(p, w)| p.$field * w).sum(), )* }
            }
        }
    };
}

pub(crate) use params;

params! {
    /// The physical knobs that describe one biome.
    pub struct BiomeInputs in "biome" {
        relief_m: "Relief", "Shape", [0.0, 2500.0, 10.0], 700.0, "m",
            "Typical summit height above the lowland around the biome";
        valley_spacing_m: "Valley spacing", "Shape", [100.0, 6000.0, 10.0], 1500.0, "m",
            "Distance between neighbouring valleys. With relief, this sets how steep slopes are: tropical ridges ~400 m, Scottish glens ~3 km";
        hardness: "Rock hardness", "Geology", [0.0, 1.0, 0.01], 0.6, "frac",
            "Soft sediment up to granite. Hard rock holds cliffs, bands and bare slopes";
        volcanism: "Volcanism", "Geology", [0.0, 1.0, 0.01], 0.0, "frac",
            "Hotspot shield volcanoes. They are built first, then eroded like everything else";
        glaciation: "Glaciation", "Climate", [0.0, 1.0, 0.01], 0.0, "frac",
            "How hard past ice sheets worked this ground: U-shaped valleys and scoured basins that hold lakes";
        temperature_c: "Temperature", "Climate", [-15.0, 35.0, 0.5], 10.0, "°C",
            "Mean at sea level. Falls with altitude by the lapse rate";
        precipitation_mm: "Precipitation", "Climate", [0.0, 4000.0, 10.0], 1200.0, "mm/yr",
            "Drives rivers, plant cover and grass colour";
        wind_deg: "Prevailing wind from", "Climate", [0.0, 345.0, 15.0], 270.0, "°",
            "Compass direction the wind blows from (270 is a westerly). Dune crests form across it";
        water_table: "Water table", "Hydrology", [0.0, 1.0, 0.01], 0.5, "frac",
            "How close groundwater sits to the surface. High values turn flats near water into marsh";
        smoothness: "Partial-block smoothing", "Surface", [0.0, 1.0, 0.01], 0.7, "frac",
            "Steepest soil slope that still gets 1/8-block layers instead of whole-block steps (100% = 45°)";
    }
}

params! {
    /// The physics constants a biome was tuned with.
    pub struct EngineConstants in "engine" {
        erosion_steps: "Erosion steps", "Erosion", [0.0, 400.0, 5.0], 120.0, "",
            "Iterations of the stream-power solver. More lets river networks mature";
        concavity: "River concavity", "Erosion", [0.3, 0.7, 0.01], 0.45, "",
            "m/n in the stream power law. Higher makes long rivers flatter toward the coast";
        belt_scale_km: "Range spacing", "Erosion", [0.3, 20.0, 0.1], 2.5, "km",
            "Wavelength of the uplift pattern that becomes ridges and ranges";
        uplift_contrast: "Uplift contrast", "Erosion", [0.0, 1.0, 0.01], 0.6, "frac",
            "0 lifts the whole biome evenly, 1 concentrates uplift in ranges";
        lithology: "Rock variation", "Erosion", [0.0, 1.0, 0.01], 0.4, "frac",
            "Patchiness of rock hardness. Hard patches erode slower and stand up as knobs and ridges";
        detail_amp: "Surface roughness", "Detail", [0.0, 3.0, 0.05], 1.0, "×",
            "Block-scale relief added on top of the simulation";
        detail_scale: "Roughness scale", "Detail", [4.0, 128.0, 1.0], 28.0, "blocks",
            "Size of the largest roughness features";
        gullies: "Gully erosion", "Detail", [0.0, 3.0, 0.05], 1.0, "×",
            "Second erosion pass at 8-block resolution in the full-detail area: gullies and spurs between the simulation grid and single blocks";
        strata: "Strata thickness", "Detail", [2.0, 16.0, 1.0], 6.0, "blocks",
            "Height of each cliff band on hard rock";
        banding: "Cliff banding", "Detail", [0.0, 1.5, 0.05], 0.8, "×",
            "How strongly hard rock steps into bands on steep ground";
        u_valley: "U-valley shaping", "Glaciation", [0.0, 2.0, 0.05], 1.0, "×",
            "How strongly ice widens valley floors and steepens their walls";
        basin_depth: "Basin scour", "Glaciation", [0.0, 40.0, 1.0], 14.0, "blocks",
            "Depth of ice-carved hollows that later fill as lakes";
        river_area_km2: "River threshold", "Water", [0.02, 5.0, 0.01], 0.35, "km²",
            "Upstream area a channel needs to hold a river, at 1000 mm/yr. Wetter climates start rivers sooner";
        river_width: "River width", "Water", [0.2, 10.0, 0.05], 1.0, "×",
            "How wide rivers run for the water they carry: 2× doubles every river's width, small streams and big rivers alike. Wider rivers also swing in wider bends where they meander";
        lake_min_depth: "Minimum lake depth", "Water", [0.0, 6.0, 0.1], 1.0, "blocks",
            "Shallower depressions are left dry";
        meander: "Meandering", "Water", [0.0, 2.0, 0.05], 1.0, "×",
            "Size of river bends on gentle gradients, with a floodplain around them. Steep rivers stay straight";
        sea_cliffs: "Sea cliffs", "Landforms", [0.0, 2.0, 0.05], 1.0, "×",
            "Where hard rock meets the sea, the shore rises as a cliff instead of a beach";
        dunes: "Dunes", "Landforms", [0.0, 2.0, 0.05], 1.0, "×",
            "Wind-built sand ridges on warm, dry, flat ground, crests across the prevailing wind";
        lapse_c_per_km: "Lapse rate", "Climate", [2.0, 12.0, 0.1], 6.5, "°C/km",
            "Cooling with altitude. Real air averages about 6.5";
        snowline_c: "Snowline", "Climate", [-15.0, 5.0, 0.1], -3.0, "°C",
            "Mean temperature below which snow lies all year";
        alpine_c: "Alpine band", "Climate", [0.0, 12.0, 0.1], 4.0, "°C",
            "Degrees above the snowline where wet ground turns to moorland";
        bare_slope_deg: "Bare-rock slope", "Surface", [10.0, 70.0, 1.0], 42.0, "°",
            "Slopes steeper than this lose their soil. Softer rock holds soil a little steeper. Low for desert ranges, which keep little soil anywhere";
        soil_depth: "Soil depth", "Surface", [1.0, 8.0, 1.0], 3.0, "blocks",
            "Soil above stone on gentle ground. Thins on steep slopes";
        sand_red: "Desert sand", "Surface", [0.0, 1.0, 0.01], 1.0, "frac",
            "Colour of a hot desert's sand: 1 red sand, 0 pale; between, red in patches on pale";
    }
}

params! {
    /// How much fresh water a biome holds.
    pub struct WaterRules in "water" {
        rivers: "Rivers", "Rivers", [0.25, 4.0, 0.05], 1.0, "×",
            "How readily channels become rivers. At 2× a river starts on half the upstream area, so there are more of them and they reach further up the valleys";
        lake_density: "Lakes", "Lakes", [0.0, 20.0, 0.1], 1.0, "per km²",
            "Lakes per square kilometre of the biome, on top of the hollows that fill by themselves. Each sits in a valley behind a natural dam, dug deeper where the valley is too steep to dam. Wet, once-glaciated, gentle valleys get them first";
        lake_size_m: "Lake size", "Lakes", [50.0, 3000.0, 25.0], 400.0, "m",
            "Typical width of those lakes; each is within a fifth of it. Steep or cramped ground makes them smaller, and the stats say how many. Also the size of lakes along rivers, which grow as wide as their valley lets them";
        river_lakes: "Lakes along rivers", "Lakes", [0.0, 1.0, 0.01], 0.0, "frac",
            "Share of the main rivers' length that runs through long lakes, so a river flows from lake to lake: the valley floor dug out along the river as glaciers leave it, the water spreading as wide as the valley lets it (up to about Lake size) and up to two and a half times as long. Gentle reaches get them first and longest; steep ones shorter lakes or none, as do lakes that would spill out sideways";
        source_lakes: "Lakes at river sources", "Lakes", [0.0, 1.0, 0.05], 1.0, "frac",
            "Share of rivers that start from a small lake instead of appearing out of the ground";
        glaciers: "Glaciers", "Ice", [0.0, 3.0, 0.05], 0.0, "×",
            "How much ice the cold heights gather: above the snowline (Physics) snow builds into ice that flows down the valleys as glaciers, as far as melt lets it, to the sea if it gets there. 0: none";
        icebergs: "Icebergs", "Ice", [0.0, 1.0, 0.01], 0.0, "frac",
            "How many icebergs float in the sea";
        salt_flats: "Salt flats", "Lakes", [0.0, 1.0, 0.01], 0.0, "frac",
            "Share of lakes that have dried out to flat white salt pans (desert basins)";
    }
}

params! {
    /// Canyon country: flat-lying rock with a hard caprock, worn back into mesas, buttes
    /// and spires standing over a sandy floor (Monument Valley), or, with high coverage, a
    /// plateau cut by canyons.
    pub struct CanyonRules in "canyon" {
        formation_m: "Formation size", "Formations", [20.0, 2000.0, 10.0], 250.0, "m",
            "Width of the large formations: mesas and big buttes. The small ones are about an eighth as wide, buttes and spires. Wider than tall makes a mesa, about as wide a butte, much narrower a spire";
        large_share: "Large ones", "Formations", [0.0, 1.0, 0.01], 0.12, "frac",
            "Share of the formations that are large. 0: all small. Low: mostly small with some large. High: mostly large. 100%: all large";
        variety: "Size variety", "Formations", [0.0, 1.0, 0.01], 0.35, "frac",
            "How much sizes spread around those two. 0: every large one alike and every small one alike";
        coverage: "Coverage", "Formations", [0.02, 0.9, 0.01], 0.18, "frac",
            "Share of the ground under formations. Low gives scattered buttes on an open floor; high, a plateau cut by canyons";
        height_m: "Formation height", "Formations", [10.0, 400.0, 5.0], 90.0, "m",
            "Height of the caprock above the floor. Smaller formations stand a little lower";
        talus: "Talus slopes", "Formations", [0.0, 0.9, 0.01], 0.35, "frac",
            "Share of each formation's height that is a sloping skirt of rubble below the cliff";
        rock: "Rock", "Formations", [0.0, 3.0, 1.0], 0.0, "",
            "What they are made of. 0: red sandstone in coloured beds over a red desert floor (Monument Valley). 1: pale dolomite (the Dolomites). 2: grey limestone (karst towers). 3: dark volcanic rock (the Ahaggar's plugs). Apart from sandstone the floor between them is the biome's own ground";
        green_tops: "Green tops", "Formations", [0.0, 1.0, 0.01], 0.0, "frac",
            "How much of the formations' tops carry soil, plants and trees (karst towers under forest); 0 bare rock";
        riverside: "Along rivers", "Formations", [0.0, 2000.0, 10.0], 0.0, "m",
            "If set, formations stand only this near a river, lining its banks (the Lena Pillars); 0 everywhere";
        dome: "Domes", "Formations", [0.0, 1.0, 0.01], 0.0, "frac",
            "0: flat caprock tops. Higher: tops rounded into domes and sugarloaves (karst towers), steep but not sheer at their shoulders";
        pinnacles: "Pinnacles", "Formations", [0.0, 1.0, 0.01], 0.0, "frac",
            "How much the tops break into pinnacles, notches and spiky crests (the Dolomites)";
    }
}

params! {
    /// A sand sea: dunes with long gentle windward slopes and shorter lee slopes, rounded
    /// crests across the prevailing wind (see `landforms.rs`).
    pub struct DuneRules in "dunes" {
        height_m: "Dune height", "Dunes", [2.0, 120.0, 1.0], 9.0, "m",
            "Height of the crests above the hollows between them. A dune can't be taller than about an eighth of its spacing, so every slope can be walked";
        spacing_m: "Dune spacing", "Dunes", [20.0, 3000.0, 10.0], 140.0, "m",
            "Distance from one crest to the next, like the period of a wave";
        variety: "Height variety", "Dunes", [0.0, 1.0, 0.01], 0.35, "frac",
            "0: every dune the same height. Higher: big dunes beside small ones, crests rising and falling along their length";
        pattern: "Crest pattern", "Dunes", [0.0, 1.0, 0.01], 0.35, "frac",
            "0: long straight ridges across the wind. Middle: crests broken into crescents. 1: star dunes, built by winds from several directions";
        cover: "Sand cover", "Dunes", [0.2, 1.0, 0.01], 1.0, "frac",
            "1: a sea of sand. Lower: dunes stand apart on a flat gravel floor";
        red: "Sand colour", "Dunes", [0.0, 1.0, 0.01], 0.1, "frac",
            "0: pale yellow sand. 1: orange-red sand";
    }
}

params! {
    /// Savanna: a dry grassy plain with granite outcrops (kopjes) and the odd bare dome.
    pub struct SavannaRules in "savanna" {
        outcrops: "Rock outcrops", "Outcrops", [0.0, 20.0, 0.1], 3.0, "per km²",
            "Granite kopjes and inselbergs rising from the plain";
        outcrop_m: "Outcrop size", "Outcrops", [10.0, 1500.0, 10.0], 120.0, "m",
            "Typical width. Small ones are heaps of boulders, large ones bare domes";
        outcrop_height_m: "Outcrop height", "Outcrops", [2.0, 300.0, 1.0], 25.0, "m",
            "Height of a typical outcrop above the plain";
        bare: "Bare earth", "Ground", [0.0, 1.0, 0.01], 0.15, "frac",
            "Share of the plain that is bare red earth instead of grass";
    }
}

params! {
    /// Peatland: a flat, waterlogged bog of moss and heather full of pools.
    pub struct PeatRules in "peat" {
        pools: "Pools", "Pools", [0.0, 0.7, 0.01], 0.3, "frac",
            "Share of the bog under open water";
        pool_m: "Pool size", "Pools", [3.0, 300.0, 1.0], 25.0, "m",
            "Typical length of a pool";
        pattern: "Pool pattern", "Pools", [0.0, 1.0, 0.01], 0.4, "frac",
            "0: round pools scattered at random. 1: long pools lined up in strings across the slope, as in patterned bogs";
        hummocks: "Hummocks", "Surface", [0.0, 2.0, 0.05], 0.6, "blocks",
            "Height of the tussocks and hummocks between the pools";
    }
}

params! {
    /// A chalk coast: rolling downs ending in white cliffs, with coves, stacks and beaches.
    pub struct ChalkRules in "chalk" {
        cliff_m: "Cliff height", "Cliffs", [5.0, 200.0, 1.0], 70.0, "m",
            "Height of the cliffs where the downs meet the sea. Lower where a valley reaches the coast";
        jagged: "Jagged coast", "Cliffs", [0.0, 1.0, 0.01], 0.45, "frac",
            "0: a smooth line of cliffs. Higher: coves, headlands and sea stacks";
        beaches: "Beaches", "Cliffs", [0.0, 1.0, 0.01], 0.4, "frac",
            "Share of the cliffs with a beach of shingle and sand at their foot; the rest drop straight into the sea";
        beach_m: "Beach width", "Cliffs", [3.0, 120.0, 1.0], 25.0, "m",
            "How far a beach reaches from the foot of the cliff to the water";
    }
}

params! {
    /// Keys: low islands of old reef rock on wide shallow flats, cut by tidal channels.
    pub struct KeysRules in "keys" {
        islands: "Islands", "Keys", [0.05, 1.0, 0.01], 0.35, "frac",
            "Share of the land that stands above the water as keys, strung out in chains along the wind; the rest is flats and lagoons";
        chain_m: "Key length", "Keys", [100.0, 4000.0, 50.0], 900.0, "m",
            "How long the keys run along their chains; they are about a quarter as wide";
        island_m: "Island height", "Keys", [0.5, 10.0, 0.5], 2.5, "m",
            "How high the keys rise above the sea: a few metres of old reef rock, flat on top";
        flats_m: "Flats depth", "Keys", [0.5, 8.0, 0.25], 1.5, "m",
            "Depth of the shallow banks around the islands, where the water shows the sand below";
        flats_km: "Flats reach", "Keys", [0.05, 4.0, 0.05], 0.8, "km",
            "How far the flats reach out from the islands before the sea floor falls away";
        channels: "Channels", "Keys", [0.0, 1.0, 0.01], 0.4, "frac",
            "Tidal channels winding across the flats, a few metres deeper than them";
        beach_m: "Beach width", "Keys", [0.0, 40.0, 1.0], 6.0, "m",
            "Sand along the shore before the island's scrub and forest begin";
        mangroves: "Mangrove forest", "Keys", [0.0, 1.0, 0.01], 0.0, "frac",
            "Share of the lagoons between the keys that is mangrove swamp: mud just under the water, mudbanks breaking it, tidal creeks, and trees that stand in water";
    }
}

params! {
    /// Plateau country: high, flat-lying ground cut by its rivers into gorges with sheer
    /// walls, bitten back into amphitheatres (see `plateau.rs`).
    pub struct PlateauRules in "plateau" {
        height_m: "Plateau height", "Gorges", [10.0, 500.0, 5.0], 80.0, "m",
            "How high the plateau stands above its rivers: the depth of their gorges. Every river cuts one; fewer rivers (Water) leave more plateau";
        floor_m: "Gorge floor", "Gorges", [0.0, 1000.0, 5.0], 60.0, "m",
            "Width of a big river's gorge at the bottom, between the feet of its walls. Small streams' gorges are narrower";
        talus: "Talus slopes", "Gorges", [0.0, 0.9, 0.01], 0.3, "frac",
            "Share of the walls' height that is a slope of rubble at their foot; the rest is cliff";
        ledges: "Ledges", "Gorges", [0.0, 8.0, 1.0], 0.0, "",
            "Ledges stepping the cliffs where the rock is bedded; 0 one sheer wall";
        amphitheatres: "Amphitheatres", "Gorges", [0.0, 1.0, 0.01], 0.5, "frac",
            "How much the walls are bitten back into rounded amphitheatres and bays, gullied as they go";
        pillars: "Pillars", "Gorges", [0.0, 1.0, 0.01], 0.0, "frac",
            "Pillars of rock standing off the walls where they were worn apart (Stand Rock at the Dells, the Lena Pillars)";
        rock: "Rock", "Gorges", [0.0, 4.0, 1.0], 4.0, "",
            "What the walls are made of. 0: red sandstone in coloured beds. 1: pale dolomite. 2: grey limestone. 3: dark volcanic rock. 4: pale yellow sandstone";
        green: "Green ledges", "Gorges", [0.0, 1.0, 0.01], 0.3, "frac",
            "How much of the walls' gentler parts (ledges, talus) carry soil and plants";
        coast: "Sea cliffs", "Gorges", [0.0, 1.0, 0.01], 1.0, "frac",
            "1: the plateau ends at the sea in cliffs as high as itself. 0: it slopes down to the shore";
    }
}

params! {
    /// What lies under the ground: how riddled with caves it is, and what kinds (see
    /// `mc-export`'s `caves.rs`). Only the blocks read it; the land doesn't change.
    pub struct CaveRules in "caves" {
        amount: "Caves", "Caves", [0.0, 2.0, 0.05], 1.0, "",
            "How riddled the rock is with tunnels and caverns: 1 about vanilla's, 0 none";
        karst: "Karst", "Caves", [0.0, 1.0, 0.01], 0.0, "frac",
            "Limestone caves: long passages along the beds, more caverns, stalactites and stalagmites of dripstone, streams on their floors";
        tubes: "Lava tubes", "Caves", [0.0, 1.0, 0.01], 0.0, "frac",
            "Long round tunnels a few blocks under volcanic slopes, lined with basalt, open to the sky where their roofs fell in";
        ice: "Ice caves", "Caves", [0.0, 1.0, 0.01], 0.0, "frac",
            "Meltwater tunnels along the bottom of glaciers, in blue ice, opening at the ice's edge";
        lush: "Lush caves", "Caves", [0.0, 1.0, 0.01], 0.0, "frac",
            "Moss on cave floors and glow berries hanging from their roofs, as under wet forests";
    }
}

params! {
    /// A high island in a reef lagoon: the island as simulated, a lagoon around it, a barrier
    /// reef with islets (motus) on it, and the open ocean beyond.
    pub struct LagoonRules in "lagoon" {
        lagoon_km: "Lagoon width", "Lagoon", [0.1, 4.0, 0.05], 1.0, "km",
            "From the shore to the reef";
        lagoon_m: "Lagoon depth", "Lagoon", [1.0, 30.0, 0.5], 6.0, "m",
            "Depth of the lagoon's sandy floor, shallowing toward the shore and the reef";
        reef_m: "Reef width", "Lagoon", [10.0, 300.0, 5.0], 70.0, "m",
            "Width of the barrier reef's crest, a metre or so under the water";
        motus: "Motus", "Lagoon", [0.0, 1.0, 0.01], 0.35, "frac",
            "Share of the reef standing above the water as islets of sand and palms";
        passes: "Passes", "Lagoon", [0.0, 1.0, 0.01], 0.3, "frac",
            "Deep gaps through the reef between the lagoon and the ocean";
        coral_heads: "Coral heads", "Lagoon", [0.0, 1.0, 0.01], 0.15, "frac",
            "Share of the lagoon floor where coral rises to near the surface";
    }
}

params! {
    /// Fjords: glacial troughs drowned by the sea between steep mountains.
    pub struct FjordRules in "fjords" {
        scale_km: "Scale", "Fjords", [0.5, 20.0, 0.1], 2.0, "km",
            "Distance between neighbouring fjords: the size of the whole landscape. How high the mountains stand is Relief";
        water: "Water", "Fjords", [0.05, 0.6, 0.01], 0.15, "frac",
            "How wide the fjords are relative to the mountains between them";
        reach: "Reach inland", "Fjords", [0.2, 4.0, 0.05], 2.0, "×",
            "How far the sea runs inland, in multiples of the scale";
        depth_m: "Depth", "Fjords", [5.0, 400.0, 5.0], 60.0, "m",
            "Depth of the water at the fjords' mouths";
    }
}

params! {
    /// Where the layout may put a biome.
    pub struct PlacementRules in "placement" {
        coast: "Coast", "Placement", [-1.0, 1.0, 1.0], 0.0, "",
            "-1 keeps it inland, 1 puts it only on the coast, 0 anywhere";
        frequency: "Frequency", "Placement", [0.0, 4.0, 0.05], 1.0, "×",
            "How often the layout picks it, relative to the other biomes";
        size: "Region size", "Placement", [0.3, 3.0, 0.05], 1.0, "×",
            "Size of its regions relative to the continent's typical region";
    }
}

params! {
    /// Scale, shared by everything.
    pub struct WorldSettings in "world" {
        meters_per_block: "Metres per block", "Scale", [0.25, 4.0, 0.05], 1.0, "m",
            "Horizontal and vertical scale. Every metre-based input is converted with this";
        sea_level: "Sea level", "Scale", [0.0, 200.0, 1.0], 63.0, "Y",
            "Height of the ocean surface";
        world_top: "World top", "Scale", [320.0, 2032.0, 16.0], 1024.0, "Y",
            "Build limit the mod would set. The tuner warns instead of clipping";
        warp_amp: "Domain warp", "Detail", [0.0, 96.0, 1.0], 20.0, "blocks",
            "Bends rivers and valleys together, away from the simulation grid";
        warp_scale: "Warp scale", "Detail", [32.0, 1024.0, 8.0], 256.0, "blocks",
            "Size of the bends";
    }
}

params! {
    /// The continent and how it is cut into biome regions.
    pub struct ContinentRules in "continent" {
        size_blocks: "Continent size", "Continent", [1024.0, 65536.0, 512.0], 8192.0, "blocks",
            "Width of the simulated square. The continent fills roughly the middle of it";
        cell_blocks: "Simulation cell", "Continent", [8.0, 128.0, 8.0], 32.0, "blocks",
            "Resolution of the simulation. Halving it quadruples the time. Small worlds use a finer cell automatically, so there are always at least 128 cells across";
        land_fraction: "Land", "Continent", [0.2, 0.9, 0.01], 0.55, "frac",
            "How much of the square is land rather than sea. With Coast shape at 0 the continent can't spread past a round core, so the land comes out well short of this; with Coast shape above 0 it is exactly this";
        coast_shape: "Coast shape", "Continent", [0.0, 1.0, 0.01], 0.0, "frac",
            "0: one compact landmass with a smooth outline. Higher: the coast breaks into bays, sounds, headlands, inland seas and offshore islands, from a few hundred metres to a few kilometres across, while the land stays the share Land asks for";
        region_km: "Region size", "Regions", [0.5, 20.0, 0.25], 2.5, "km",
            "Typical width of one biome region. Each biome can ask for larger or smaller regions";
        blend_m: "Transitions", "Regions", [50.0, 3000.0, 50.0], 600.0, "m",
            "Width of the band where neighbouring biomes give way to each other. Each biome's relief eases down to the lowland across it, and its surface, roughness and climate fade into its neighbour's";
        lowland_m: "Inland lowlands", "Regions", [0.0, 400.0, 5.0], 40.0, "m",
            "Height the lowlands between regions rise to far inland. Water that leaves a region runs along them to the sea";
    }
}

/// Which landform a biome builds on top of the shared simulation.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum Landform {
    /// Uplift worn down by rivers and ice: ridges, valleys, ranges.
    #[default]
    Ranges,
    /// Flat-lying rock worn into mesas, buttes and spires (see [`CanyonRules`]).
    Canyon,
    /// A sand sea (see [`DuneRules`]).
    Dunes,
    /// A dry grassy plain with granite outcrops (see [`SavannaRules`]).
    Savanna,
    /// A flat bog full of pools (see [`PeatRules`]).
    Peatland,
    /// Rolling downs ending in white chalk cliffs (see [`ChalkRules`]).
    #[serde(rename = "chalk_coast")]
    ChalkCoast,
    /// Mountains cut by drowned glacial troughs (see [`FjordRules`]).
    Fjords,
    /// Low islands on wide shallow flats, cut by tidal channels (see [`KeysRules`]).
    Keys,
    /// A high island in a reef lagoon (see [`LagoonRules`]).
    Lagoon,
    /// High ground cut by its rivers into gorges (see [`PlateauRules`]).
    Plateau,
}

impl Landform {
    /// Every landform, each at its [`Landform::index`].
    pub const ALL: [Landform; 10] = [
        Landform::Ranges,
        Landform::Canyon,
        Landform::Dunes,
        Landform::Savanna,
        Landform::Peatland,
        Landform::ChalkCoast,
        Landform::Fjords,
        Landform::Keys,
        Landform::Lagoon,
        Landform::Plateau,
    ];

    /// Its place in [`Landform::ALL`], for arrays with a slot per landform.
    pub fn index(self) -> usize {
        self as usize
    }

    /// Whether it is shaped from the whole continent's coast, so that a biome of it only makes
    /// sense as a continent of its own: keys spread over flats that run from every shore, and a
    /// lagoon and its reef ring the whole island. As one region among others they would ring or
    /// flatten part of a coast. A world of mixed biomes ([`crate::WorldRules::mixed_biomes`])
    /// neither mixes such a biome into a continent nor mixes others into one of it.
    pub fn whole_continent(self) -> bool {
        matches!(self, Landform::Keys | Landform::Lagoon)
    }
}

/// A complete recipe for one kind of terrain.
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(default)]
pub struct Biome {
    /// What it is called. A continent's figures count regions of the same name as one biome.
    pub name: String,
    /// The landform it builds on top of the shared simulation.
    pub landform: Landform,
    /// Its physical description: relief and valley spacing, rock, climate, water table.
    pub inputs: BiomeInputs,
    /// The physics constants it was tuned with.
    pub engine: EngineConstants,
    /// Its rivers, lakes and ice.
    pub water: WaterRules,
    /// Its formations (mesas, buttes, spires): read only if its landform is `Canyon`.
    pub canyon: CanyonRules,
    /// Its sand sea's dunes: read only if its landform is `Dunes`.
    pub dunes: DuneRules,
    /// Its outcrops and bare earth: read only if its landform is `Savanna`.
    pub savanna: SavannaRules,
    /// Its bog's pools and hummocks: read only if its landform is `Peatland`.
    pub peat: PeatRules,
    /// Its chalk cliffs and their beaches: read only if its landform is `ChalkCoast`.
    pub chalk: ChalkRules,
    /// Its fjords' spacing, width, reach and depth: read only if its landform is `Fjords`.
    pub fjords: FjordRules,
    /// Its islands, flats and channels: read only if its landform is `Keys`.
    pub keys: KeysRules,
    /// Its lagoon and barrier reef: read only if its landform is `Lagoon`.
    pub lagoon: LagoonRules,
    /// Its gorges: read only if its landform is `Plateau`.
    pub plateau: PlateauRules,
    /// Its caves.
    pub caves: CaveRules,
    /// Its forests: how dense, and which species in what shares.
    pub flora: crate::flora::FloraRules,
    /// The species of its forests, each with its share of the trees.
    pub trees: Vec<crate::flora::TreeChoice>,
    /// Its ground plants: how much ground they cover, and which in what shares.
    pub ground: crate::flora::GroundRules,
    /// Which plants grow on it, each with its share of the cover.
    pub plants: Vec<crate::flora::PlantChoice>,
    /// Its animals (see `fauna`): which, and how often against each other.
    pub fauna: Vec<crate::fauna::FaunaChoice>,
    /// Where a new layout may put it, how often, and in regions of what size.
    pub placement: PlacementRules,
}

impl Default for Biome {
    fn default() -> Self {
        Self {
            name: "Biome".into(),
            landform: Landform::Ranges,
            inputs: BiomeInputs::default(),
            engine: EngineConstants::default(),
            water: WaterRules::default(),
            canyon: CanyonRules::default(),
            dunes: DuneRules::default(),
            savanna: SavannaRules::default(),
            peat: PeatRules::default(),
            chalk: ChalkRules::default(),
            fjords: FjordRules::default(),
            keys: KeysRules::default(),
            lagoon: LagoonRules::default(),
            plateau: PlateauRules::default(),
            caves: CaveRules::default(),
            flora: crate::flora::FloraRules::default(),
            trees: Vec::new(),
            ground: crate::flora::GroundRules::default(),
            plants: Vec::new(),
            fauna: Vec::new(),
            placement: PlacementRules::default(),
        }
    }
}

impl Biome {
    /// The parts of this biome its region's simulation reads; everything else only shapes
    /// columns. Two biomes with equal keys simulate identically.
    pub fn sim_key(&self) -> Biome {
        let (i, e) = (BiomeInputs::default(), EngineConstants::default());
        let mut k = self.clone();
        k.name.clear();
        k.inputs.wind_deg = i.wind_deg;
        k.inputs.water_table = i.water_table;
        k.inputs.smoothness = i.smoothness;
        k.engine.detail_amp = e.detail_amp;
        k.engine.detail_scale = e.detail_scale;
        k.engine.gullies = e.gullies;
        k.engine.strata = e.strata;
        k.engine.banding = e.banding;
        k.engine.sea_cliffs = e.sea_cliffs;
        k.engine.dunes = e.dunes;
        // The climate only colours columns, unless glaciers are worked out from it.
        if self.water.glaciers <= 0.0 {
            k.inputs.temperature_c = i.temperature_c;
            k.engine.lapse_c_per_km = e.lapse_c_per_km;
            k.engine.snowline_c = e.snowline_c;
        }
        k.engine.alpine_c = e.alpine_c;
        k.engine.bare_slope_deg = e.bare_slope_deg;
        k.engine.soil_depth = e.soil_depth;
        k.engine.sand_red = e.sand_red;
        // Landform details placed per column; fjords are carved in the simulation.
        k.canyon = CanyonRules::default();
        k.dunes = DuneRules::default();
        k.savanna = SavannaRules::default();
        k.peat = PeatRules::default();
        if k.landform == Landform::ChalkCoast {
            k.chalk = ChalkRules { cliff_m: self.chalk.cliff_m, ..ChalkRules::default() };
        } else {
            k.chalk = ChalkRules::default();
        }
        if k.landform != Landform::Fjords {
            k.fjords = FjordRules::default();
        }
        // Keys and lagoons are shaped per column.
        k.keys = KeysRules::default();
        k.lagoon = LagoonRules::default();
        // Plateaus too, but the continent indexes rivers as far as their gorges reach.
        let reach = (
            self.plateau.height_m,
            self.plateau.floor_m,
            self.plateau.talus,
            self.plateau.ledges,
            self.plateau.amphitheatres,
        );
        k.plateau = PlateauRules::default();
        if k.landform == Landform::Plateau {
            (k.plateau.height_m, k.plateau.floor_m, k.plateau.talus, k.plateau.ledges, k.plateau.amphitheatres) = reach;
        }
        k.caves = CaveRules::default();
        k.flora = crate::flora::FloraRules::default();
        k.trees.clear();
        k.ground = crate::flora::GroundRules::default();
        k.plants.clear();
        k.fauna.clear();
        k.placement = PlacementRules::default();
        k
    }
}

/// One region of a continent: an area simulated from its own copy of a biome.
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(default)]
pub struct Region {
    /// Stable identity: seeds the region's simulation, so it survives edits to others.
    pub id: u32,
    /// Its own copy of its biome: editing it changes this region alone.
    pub biome: Biome,
    /// The region's centre, in blocks.
    pub site: [f32; 2],
    /// Pushes the region's borders outward (positive) or inward, in blocks²: a point belongs
    /// to the region whose site is nearest after subtracting each region's weight from the
    /// squared distance (a power diagram, warped so borders wander).
    pub weight: f32,
}

impl Default for Region {
    fn default() -> Self {
        Self { id: 0, biome: Biome::default(), site: [0.0, 0.0], weight: 0.0 }
    }
}

/// Pipeline stages that can be switched off to see what each one contributes.
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(default)]
pub struct Stages {
    /// Rivers and hillslopes wearing each region's uplift down. Off: the uplift pattern itself,
    /// smoothed.
    pub erosion: bool,
    /// The work of past ice: U-shaped valleys, scoured basins, knobby bedrock.
    pub glaciation: bool,
    /// Shield volcanoes, built before erosion runs.
    pub volcanism: bool,
    /// Lakes: those the water rules ask for, and every hollow filled to its spill level.
    pub lakes: bool,
    /// The river network and the channels it cuts.
    pub rivers: bool,
    /// What columns add below the simulation grid: domain warp, roughness, gullies, cliff bands,
    /// sea cliffs, sand drifts, and the landforms shaped per column (formations, gorges, dunes,
    /// outcrops, chalk cliffs, keys, reefs).
    pub detail: bool,
    /// Layers of an eighth of a block on gentle soil slopes. Off: whole blocks everywhere.
    pub partial_blocks: bool,
}

impl Default for Stages {
    fn default() -> Self {
        Self {
            erosion: true,
            glaciation: true,
            volcanism: true,
            lakes: true,
            rivers: true,
            detail: true,
            partial_blocks: true,
        }
    }
}

/// What the tuner needs to show a switch for one pipeline stage.
#[derive(Clone, Debug, Serialize)]
pub struct StageSpec {
    /// The name of the [`Stages`] field it switches.
    pub id: &'static str,
    /// The name its switch shows.
    pub label: &'static str,
    /// What the stage adds, in a few words, shown beside its switch.
    pub hint: &'static str,
}

impl Stages {
    /// What a switch for each stage needs, in the order of the fields.
    pub fn schema() -> Vec<StageSpec> {
        vec![
            StageSpec {
                id: "erosion",
                label: "Fluvial erosion",
                hint: "Stream-power river incision and hillslope creep in each region's simulation",
            },
            StageSpec {
                id: "glaciation",
                label: "Glaciation",
                hint: "U-shaped valleys, scoured basins, knobby bedrock",
            },
            StageSpec { id: "volcanism", label: "Volcanism", hint: "Hotspot shields built before erosion runs" },
            StageSpec { id: "lakes", label: "Lakes", hint: "Depressions fill to their spill level" },
            StageSpec { id: "rivers", label: "Rivers", hint: "The river network carved into the blocks" },
            StageSpec {
                id: "detail",
                label: "Block detail",
                hint: "Domain warp, roughness, cliff bands and landform detail below the simulation grid",
            },
            StageSpec { id: "partial_blocks", label: "Partial blocks", hint: "1/8-block layers on gentle soil slopes" },
        ]
    }
}

/// Everything one generation depends on.
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(default)]
pub struct Settings {
    /// The seed every random choice is drawn from: the same seed and settings give the same
    /// blocks.
    pub seed: u32,
    /// The scale everything is built at: metres per block, sea level, world top, domain warp.
    pub world: WorldSettings,
    /// Which pipeline stages run.
    pub stages: Stages,
    /// The continent's size and coast, and how it is cut into regions.
    pub continent: ContinentRules,
    /// Biomes a new layout chooses from. Empty means the built-in default palette.
    pub palette: Vec<Biome>,
    /// The continent's regions. Empty: laid out from the palette by the rules (the result
    /// is reported back, so a caller can store it and start editing regions).
    pub regions: Vec<Region>,
    /// Tree species of your own (the tuner's tree lab): one with a built-in species' id
    /// replaces it, any other is added. Biomes' forests name species by id.
    pub species: Vec<crate::flora::Species>,
}

impl Default for Settings {
    fn default() -> Self {
        Self {
            seed: 1907,
            world: WorldSettings::default(),
            stages: Stages::default(),
            continent: ContinentRules::default(),
            palette: Vec::new(),
            regions: Vec::new(),
            species: Vec::new(),
        }
    }
}

/// The subset of `settings` the continent pass reads, with every column-only field reset.
/// Two settings with equal keys produce identical continents, so callers can cache on it.
pub fn continent_key(settings: &Settings) -> Settings {
    let mut k = settings.clone();
    let (w, d) = (WorldSettings::default(), Stages::default());
    k.world.world_top = w.world_top;
    k.world.warp_amp = w.warp_amp;
    k.world.warp_scale = w.warp_scale;
    k.stages.detail = d.detail;
    k.stages.partial_blocks = d.partial_blocks;
    // Trees don't shape the land.
    k.species.clear();
    if k.regions.is_empty() {
        // The palette's placement rules decide the layout.
        for b in &mut k.palette {
            let placement = b.placement.clone();
            *b = b.sim_key();
            b.placement = placement;
        }
    } else {
        k.palette.clear();
        for r in &mut k.regions {
            r.biome = r.biome.sim_key();
        }
    }
    k
}

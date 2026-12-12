//! Structures on a continent of mixed biomes stand in the parts of it they belong to: a Nordic
//! farmstead among the lakes, not in the Mediterranean hills beside them.

use mc_export::structures::library;
use mc_export::structures::plan::{kind_regions, plan_continent, Rates};
use terrain_core::{builtin, Continent, Settings};

/// A continent of Lake Country and Mediterranean Coast regions, laid out by their placement rules.
fn mixed() -> Settings {
    let mut s = Settings::default();
    s.continent.size_blocks = 8192.0;
    s.continent.coast_shape = 0.6;
    s.continent.land_fraction = 0.45;
    s.continent.region_km = 2.5;
    s.palette = vec![builtin("lake_country").unwrap(), builtin("mediterranean_coast").unwrap()];
    s
}

#[test]
fn a_kind_named_for_a_biome_stands_only_in_its_regions() {
    let lib = library();
    let kind = |id: &str| lib.kinds.iter().find(|k| k.id == id).unwrap_or_else(|| panic!("no kind {id}"));
    let regions = |n: &[&str]| n.iter().map(|s| s.to_string()).collect::<Vec<_>>();
    let on = regions(&["Lake Country", "Mediterranean Coast", "Lake Country"]);
    let names = ["Lake Country", "Lake Country", "Mediterranean Coast"];
    // Named for one of the biomes: its regions.
    assert_eq!(kind_regions(kind("lake_sauna"), &names, &on), Some(vec![true, false, true]));
    assert_eq!(kind_regions(kind("mediterranean_village"), &names, &on), Some(vec![false, true, false]));
    // On any continent: anywhere, less the regions of biomes it is kept from.
    assert_eq!(kind_regions(kind("abandoned_mine"), &names, &on), Some(vec![true, true, true]));
    let wet = regions(&["Lake Country", "Everglades"]);
    let wet_names = ["Lake Country", "Lake Country", "Everglades"];
    assert_eq!(kind_regions(kind("abandoned_mine"), &wet_names, &wet), Some(vec![true, false]));
    // Named for none of them: nowhere.
    assert_eq!(kind_regions(kind("borax_works"), &names, &on), None);
}

#[test]
fn structures_on_a_mixed_continent_stand_in_their_own_biomes_regions() {
    let s = mixed();
    let c = Continent::build(&s);
    let biomes = c.region_biomes(&s);
    assert!(c.stats.biomes.len() == 2, "{:?}", c.stats.biomes.iter().map(|b| &b.name).collect::<Vec<_>>());
    let mut names: Vec<&str> = vec!["Lake Country"];
    names.extend(biomes.iter().map(|b| b.name.as_str()));
    let rates = Rates { enabled: true, rates: Default::default(), generation: 2 };
    let sites = plan_continent(&c, &s, &names, 1907, c.sea, &rates, &[]);
    let lib = library();
    let (mut lakes, mut coast) = (0, 0);
    for site in &sites {
        let kind = &lib.kinds[site.kind];
        if kind.continents.iter().any(|n| n == "*") {
            continue;
        }
        // All of it, its centre and its corners, in regions of a biome its kind is named for.
        let [x0, z0, x1, z1] = site.bounds;
        for (x, z) in [(site.center[0], site.center[1]), (x0, z0), (x1, z0), (x0, z1), (x1, z1)] {
            let here = &biomes[c.region_at(x as f32, z as f32)].name;
            assert!(kind.continents.contains(here), "a {} at {x},{z} stands in {here}", kind.id);
        }
        lakes += kind.continents.iter().any(|n| n == "Lake Country") as usize;
        coast += kind.continents.iter().any(|n| n == "Mediterranean Coast") as usize;
    }
    assert!(lakes > 0 && coast > 0, "{lakes} of Lake Country's structures, {coast} of the Mediterranean's");
}

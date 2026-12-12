# Fauna

Each continent has its own animals: the real ones of the place it stands for, as near as the game can show them. A biome's `fauna` (in `biomes/<id>.json`) lists animals of the catalogue (`fauna/fauna.json`) with weights; in the game they replace vanilla's spawns by biome for animals of the land and water (spawn categories creature, water creature, water ambient), at generation and after (the mod's `Fauna`, the generator's `getMobsAt` and `spawnOriginalMobs`). Monsters, bats and glow squid stay vanilla's, as does everything on the open sea between continents. A continent's water animals live in its rivers, lakes and the sea over its shelf. Weights count against the others of a category: vanilla's are about 5 to 12 a kind.

The catalogue's animals are **vanilla** mobs standing in for the real animal (vanilla wolves for grey wolves, its white fox for the Arctic fox, its chickens for red junglefowl) and the mod's own animals. An animal the game doesn't have is skipped.

A survival player's wool can also be crafted from spiders' string (vanilla's recipe), so continents without wild sheep still give beds.

Edit `fauna/fauna.json` and the biomes' `fauna`, then run `node fauna/fauna_doc.mjs` to rewrite this file.

## Animals

| Animal | Real | In game | Status | Body | Group | Gives | Continents |
|---|---|---|---|---|---|---|---|
| Grey wolf | *Canis lupus* | `minecraft:wolf` | vanilla | — | 2–4 | — | Apuseni Mountains, Colchis, Dells of the Wisconsin, Dolomites, Fjords, Grand Tetons, Himalayas, Lake Country, Lena Pillars, Muldrow Glacier |
| Red fox | *Vulpes vulpes* | `minecraft:fox` | vanilla | — | 1–3 | — | Abiod Valley, Ahaggar Mountains, Andes: the Apurímac, Apuseni Mountains, Ben Nevis, Big Sur, Blue Ridge, Chalk Coast, Cherry Valleys, Colchis, Crimean Peninsula, Dells of the Wisconsin, Dolomites, Dunes, Fjords, Grand Tetons, Highland Glens, Himalayas, Lakes of Killarney, Lake Country, Las Marismas, Lena Pillars, Mediterranean Coast, Muldrow Glacier, Peatland, Redwood Coast, The Arctic, White Mountains |
| Rabbit or hare | *Lepus, Oryctolagus, Sylvilagus* | `minecraft:rabbit` | vanilla | — | 2–3 | meat, leather | Abiod Valley, Ahaggar Mountains, Andes: the Apurímac, Apuseni Mountains, Ben Nevis, Big Sur, Blue Ridge, Canyon, Cape Formentor, Chalk Coast, Cherry Valleys, Colchis, Crimean Peninsula, Death Valley, Dells of the Wisconsin, Dolomites, Dunes, Fjords, Grand Tetons, Highland Glens, Himalayas, Lakes of Killarney, Lake Country, Las Marismas, Lena Pillars, Mediterranean Coast, Muldrow Glacier, Peatland, Redwood Coast, Savanna, Sonoran Desert, The Arctic, White Mountains |
| Feral sheep | *Ovis aries* | `minecraft:sheep` | vanilla | — | 2–4 | meat, wool | Abiod Valley, Andes: the Apurímac, Apuseni Mountains, Ben Nevis, Canyon, Cape Formentor, Chalk Coast, Crimean Peninsula, Dolomites, Fjords, Highland Glens, Himalayas, Lakes of Killarney, Lake Country, Lake Kivu, Mediterranean Coast, Peatland |
| Wild cattle | *Bos taurus* | `minecraft:cow` | vanilla | — | 2–4 | meat, leather | Apuseni Mountains, Ben Nevis, Chalk Coast, Dolomites, Highland Glens, Lakes of Killarney, Lake Kivu, Las Marismas, Savanna |
| Feral pig | *Sus scrofa domesticus* | `minecraft:pig` | vanilla | — | 2–4 | meat | — |
| Junglefowl | *Gallus gallus* | `minecraft:chicken` | vanilla | — | 2–4 | meat, feathers | Bora Bora, Kweilin Karst, Lake Kivu, Moorea |
| Wild horse | *Equus ferus caballus* | `minecraft:horse` | vanilla | — | 2–6 | leather | Canyon, Las Marismas, Lena Pillars |
| Wild ass | *Equus africanus asinus* | `minecraft:donkey` | vanilla | — | 1–3 | leather | Abiod Valley, Ahaggar Mountains, Canyon, Death Valley, Himalayas, Savanna |
| Llama and guanaco | *Lama glama* | `minecraft:llama` | vanilla | — | 3–6 | leather | Andes: the Apurímac |
| Feral goat | *Capra hircus* | `minecraft:goat` | vanilla | — | 1–3 | — | Abiod Valley, Ahaggar Mountains, Ben Nevis, Cape Formentor, Crimean Peninsula, Highland Glens, Himalayas, Lakes of Killarney, Lake Kivu, Mediterranean Coast, Savanna |
| Polar bear | *Ursus maritimus* | `minecraft:polar_bear` | vanilla | — | 1–2 | fish | The Arctic |
| Dromedary | *Camelus dromedarius* | `minecraft:camel` | vanilla | — | 1–2 | — | Abiod Valley, Ahaggar Mountains, Dunes |
| Nine-banded armadillo | *Dasypus novemcinctus* | `minecraft:armadillo` | vanilla | — | 1–2 | scutes | Everglades |
| Grey parrot | *Psittacus erithacus* | `minecraft:parrot` | vanilla | — | 1–2 | feathers | Bateke Plateaus, Lake Kivu |
| Frog | *Rana, Lithobates* | `minecraft:frog` | vanilla | — | 2–5 | — | Bateke Plateaus, Colchis, Dells of the Wisconsin, Everglades, Kweilin Karst, Lake Kivu, Las Marismas, Peatland |
| Sea turtle | *Chelonia, Caretta* | `minecraft:turtle` | vanilla | — | 2–4 | scutes | Bora Bora, Cape Formentor, Everglades, Florida Keys, Mediterranean Coast, Moorea |
| Salmon and trout | *Salmo, Oncorhynchus* | `minecraft:salmon` | vanilla | — | 1–5 | meat | Andes: the Apurímac, Apuseni Mountains, Ben Nevis, Big Sur, Blue Ridge, Cherry Valleys, Colchis, Dells of the Wisconsin, Dolomites, Fjords, Grand Tetons, Highland Glens, Himalayas, Kweilin Karst, Lakes of Killarney, Lake Country, Lena Pillars, Muldrow Glacier, Peatland, Redwood Coast, The Arctic, White Mountains |
| Cod | *Gadus morhua* | `minecraft:cod` | vanilla | — | 3–6 | meat | Abiod Valley, Ahaggar Mountains, Ben Nevis, Big Sur, Blue Ridge, Canyon, Cape Formentor, Chalk Coast, Cherry Valleys, Colchis, Crimean Peninsula, Death Valley, Dunes, Fjords, Highland Glens, Lakes of Killarney, Lake Country, Las Marismas, Mediterranean Coast, Redwood Coast, The Arctic |
| Reef and river fish | *many* | `minecraft:tropical_fish` | vanilla | — | 4–8 | meat | Bateke Plateaus, Bora Bora, Cape Formentor, Everglades, Florida Keys, Kweilin Karst, Lake Kivu, Moorea, Savanna |
| Pufferfish | *Tetraodontidae* | `minecraft:pufferfish` | vanilla | — | 1–3 | meat | Bora Bora, Everglades, Florida Keys, Moorea |
| Squid | *Loligo* | `minecraft:squid` | vanilla | — | 1–4 | ink | Big Sur, Bora Bora, Cape Formentor, Cherry Valleys, Florida Keys, Mediterranean Coast, Moorea, The Arctic |
| Dolphin | *Delphinus, Tursiops* | `minecraft:dolphin` | vanilla | — | 1–2 | — | Big Sur, Bora Bora, Cape Formentor, Cherry Valleys, Colchis, Crimean Peninsula, Everglades, Florida Keys, Las Marismas, Mediterranean Coast, Moorea |
| Nautilus | *Nautilus pompilius* | `minecraft:nautilus` | vanilla | — | 1–1 | — | Bora Bora, Moorea |
| Brown bear | *Ursus arctos* | `terraintool:brown_bear` | in the mod | polar_bear | 1–2 | meat, leather | Apuseni Mountains, Colchis, Dolomites, Grand Tetons, Himalayas, Lake Country, Lena Pillars, Muldrow Glacier |
| Black bear | *Ursus americanus, U. thibetanus* | `terraintool:black_bear` | in the mod | polar_bear | 1–2 | meat, leather | Blue Ridge, Cherry Valleys, Dells of the Wisconsin, Grand Tetons, Redwood Coast, White Mountains |
| Spectacled bear | *Tremarctos ornatus* | `terraintool:spectacled_bear` | in the mod | polar_bear | 1–1 | meat, leather | Andes: the Apurímac |
| Wild boar | *Sus scrofa* | `terraintool:wild_boar` | in the mod | pig | 2–5 | meat, leather | Apuseni Mountains, Big Sur, Cherry Valleys, Colchis, Crimean Peninsula, Everglades, Kweilin Karst, Las Marismas, Mediterranean Coast |
| Red river hog | *Potamochoerus porcus* | `terraintool:red_river_hog` | in the mod | pig | 2–5 | meat, leather | Bateke Plateaus, Lake Kivu |
| Javelina | *Dicotyles tajacu* | `terraintool:javelina` | in the mod | pig | 2–6 | meat, leather | Sonoran Desert |
| Polynesian pig | *Sus scrofa (Pacific)* | `terraintool:polynesian_pig` | in the mod | pig | 2–4 | meat, leather | Bora Bora, Moorea |
| Lynx | *Lynx lynx, L. canadensis* | `terraintool:lynx` | in the mod | ocelot | 1–1 | meat, leather | Apuseni Mountains, Lake Country, Lena Pillars, Muldrow Glacier |
| Iberian lynx | *Lynx pardinus* | `terraintool:iberian_lynx` | in the mod | ocelot | 1–1 | meat, leather | Las Marismas |
| Cougar | *Puma concolor* | `terraintool:cougar` | in the mod | ocelot | 1–1 | meat, leather | Andes: the Apurímac, Big Sur, Death Valley, Everglades, Grand Tetons, Redwood Coast, Sonoran Desert |
| Snow leopard | *Panthera uncia* | `terraintool:snow_leopard` | in the mod | ocelot | 1–1 | meat, leather | Himalayas |
| Leopard | *Panthera pardus* | `terraintool:leopard` | in the mod | ocelot | 1–1 | meat, leather | Bateke Plateaus, Lake Kivu, Savanna |
| Coyote | *Canis latrans* | `terraintool:coyote` | in the mod | wolf | 1–3 | meat, leather | Big Sur, Blue Ridge, Canyon, Death Valley, Dells of the Wisconsin, Grand Tetons, Sonoran Desert, White Mountains |
| Golden jackal | *Canis aureus* | `terraintool:golden_jackal` | in the mod | wolf | 1–3 | meat, leather | Abiod Valley, Ahaggar Mountains, Colchis, Crimean Peninsula, Mediterranean Coast |
| Alpine ibex | *Capra ibex* | `terraintool:ibex` | in the mod | goat | 2–5 | meat, leather | Dolomites |
| Chamois | *Rupicapra rupicapra* | `terraintool:chamois` | in the mod | goat | 2–5 | meat, leather | Apuseni Mountains, Dolomites |
| Bighorn sheep | *Ovis canadensis* | `terraintool:bighorn_sheep` | in the mod | goat | 2–5 | meat, leather, wool | Canyon, Death Valley, Grand Tetons, Sonoran Desert |
| Dall sheep | *Ovis dalli* | `terraintool:dall_sheep` | in the mod | goat | 2–5 | meat, leather, wool | Muldrow Glacier |
| Barbary sheep | *Ammotragus lervia* | `terraintool:barbary_sheep` | in the mod | goat | 2–4 | meat, leather | Abiod Valley, Ahaggar Mountains |
| Himalayan tahr | *Hemitragus jemlahicus* | `terraintool:himalayan_tahr` | in the mod | goat | 2–5 | meat, leather | Himalayas |
| Bharal (blue sheep) | *Pseudois nayaur* | `terraintool:bharal` | in the mod | goat | 2–6 | meat, leather | Himalayas |
| Mouflon | *Ovis gmelini musimon* | `terraintool:mouflon` | in the mod | goat | 2–5 | meat, leather, wool | Crimean Peninsula |
| Pronghorn | *Antilocapra americana* | `terraintool:pronghorn` | in the mod | goat | 2–6 | meat, leather | Canyon, Grand Tetons |
| Dorcas gazelle | *Gazella dorcas* | `terraintool:dorcas_gazelle` | in the mod | goat | 2–5 | meat, leather | Ahaggar Mountains, Dunes |
| American bison | *Bison bison* | `terraintool:bison` | in the mod | cow | 3–8 | meat, leather, wool | Grand Tetons |
| Muskox | *Ovibos moschatus* | `terraintool:muskox` | in the mod | cow | 3–6 | meat, leather, wool | The Arctic |
| Wild yak | *Bos mutus* | `terraintool:yak` | in the mod | cow | 2–5 | meat, leather, wool | Himalayas |
| Water buffalo | *Bubalus bubalis* | `terraintool:water_buffalo` | in the mod | cow | 2–4 | meat, leather | Colchis, Kweilin Karst |
| African buffalo | *Syncerus caffer* | `terraintool:forest_buffalo` | in the mod | cow | 3–6 | meat, leather | Bateke Plateaus, Lake Kivu, Savanna |
| Wild turkey | *Meleagris gallopavo* | `terraintool:wild_turkey` | in the mod | chicken | 2–5 | meat, feathers | Big Sur, Blue Ridge, Dells of the Wisconsin, Everglades, White Mountains |
| Ptarmigan | *Lagopus muta, L. lagopus* | `terraintool:ptarmigan` | in the mod | chicken | 2–4 | meat, feathers | Ben Nevis, Dolomites, Fjords, Highland Glens, Muldrow Glacier, Peatland, The Arctic |
| Capercaillie | *Tetrao urogallus* | `terraintool:capercaillie` | in the mod | chicken | 1–3 | meat, feathers | Highland Glens, Lake Country, Lena Pillars |
| Pheasant | *Phasianus colchicus, P. versicolor* | `terraintool:pheasant` | in the mod | chicken | 2–4 | meat, feathers | Apuseni Mountains, Chalk Coast, Cherry Valleys, Colchis, Crimean Peninsula, Dells of the Wisconsin, Highland Glens, Lakes of Killarney |
| Grouse | *Lagopus scotica, Bonasa umbellus, Tetrastes bonasia* | `terraintool:grouse` | in the mod | chicken | 2–4 | meat, feathers | Apuseni Mountains, Ben Nevis, Blue Ridge, Dells of the Wisconsin, Dolomites, Fjords, Grand Tetons, Highland Glens, Lakes of Killarney, Lake Country, Lena Pillars, Muldrow Glacier, Peatland, Redwood Coast, White Mountains |
| Helmeted guineafowl | *Numida meleagris* | `terraintool:guineafowl` | in the mod | chicken | 3–6 | meat, feathers | Bateke Plateaus, Lake Kivu, Savanna |
| Quail | *Callipepla, Coturnix coturnix* | `terraintool:quail` | in the mod | chicken | 3–6 | meat, feathers | Andes: the Apurímac, Big Sur, Canyon, Cape Formentor, Crimean Peninsula, Death Valley, Las Marismas, Mediterranean Coast, Redwood Coast, Sonoran Desert |
| Partridge | *Alectoris rufa, A. barbara, Perdix perdix* | `terraintool:partridge` | in the mod | chicken | 3–6 | meat, feathers | Abiod Valley, Ahaggar Mountains, Cape Formentor, Chalk Coast, Crimean Peninsula, Dolomites, Himalayas, Las Marismas, Mediterranean Coast |
| Sandgrouse | *Pterocles* | `terraintool:sandgrouse` | in the mod | chicken | 3–6 | meat, feathers | Abiod Valley, Ahaggar Mountains, Dunes |
| Wild duck | *Anas platyrhynchos, Somateria mollissima* | `terraintool:wild_duck` | in the mod | chicken | 2–4 | meat, feathers | Andes: the Apurímac, Blue Ridge, Cherry Valleys, Colchis, Dells of the Wisconsin, Everglades, Fjords, Florida Keys, Grand Tetons, Highland Glens, Lakes of Killarney, Lake Country, Lake Kivu, Las Marismas, Lena Pillars, Muldrow Glacier, Peatland, Redwood Coast, The Arctic, White Mountains |
| Red deer | *Cervus elaphus* | `terraintool:red_deer` | in the mod | deer | 3–6 | meat, leather | Apuseni Mountains, Ben Nevis, Colchis, Crimean Peninsula, Dolomites, Fjords, Highland Glens, Lakes of Killarney, Las Marismas, Peatland |
| White-tailed deer | *Odocoileus virginianus* | `terraintool:white_tailed_deer` | in the mod | deer | 2–4 | meat, leather | Andes: the Apurímac, Blue Ridge, Dells of the Wisconsin, Everglades, Florida Keys, White Mountains |
| Mule deer | *Odocoileus hemionus* | `terraintool:mule_deer` | in the mod | deer | 2–4 | meat, leather | Big Sur, Canyon, Death Valley, Grand Tetons, Redwood Coast, Sonoran Desert |
| Elk (wapiti) | *Cervus canadensis* | `terraintool:elk` | in the mod | deer | 3–8 | meat, leather | Blue Ridge, Grand Tetons, Redwood Coast |
| Moose | *Alces alces* | `terraintool:moose` | in the mod | deer | 1–2 | meat, leather | Fjords, Grand Tetons, Lake Country, Lena Pillars, Muldrow Glacier, White Mountains |
| Reindeer (caribou) | *Rangifer tarandus* | `terraintool:reindeer` | in the mod | deer | 4–8 | meat, leather | Fjords, Lake Country, Lena Pillars, Muldrow Glacier, The Arctic |
| Sika deer | *Cervus nippon* | `terraintool:sika_deer` | in the mod | deer | 2–5 | meat, leather | Cherry Valleys, Lakes of Killarney |
| Roe deer | *Capreolus capreolus* | `terraintool:roe_deer` | in the mod | deer | 1–3 | meat, leather | Apuseni Mountains, Chalk Coast, Colchis, Crimean Peninsula, Dolomites, Highland Glens, Lake Country, Lena Pillars |
| Gorilla | *Gorilla beringei, G. gorilla* | `terraintool:gorilla` | in the mod | ape | 2–5 | meat, leather | Bateke Plateaus, Lake Kivu |
| Macaque | *Macaca fuscata, M. mulatta, M. sylvanus* | `terraintool:macaque` | in the mod | ape | 3–8 | meat | Abiod Valley, Cherry Valleys, Kweilin Karst |
| Golden monkey | *Cercopithecus kandti* | `terraintool:golden_monkey` | in the mod | ape | 3–6 | meat | Lake Kivu |
| American alligator | *Alligator mississippiensis* | `terraintool:alligator` | in the mod | crocodilian | 1–2 | meat, leather | Everglades |
| Crocodile | *Crocodylus acutus, Mecistops* | `terraintool:crocodile` | in the mod | crocodilian | 1–2 | meat, leather | Bateke Plateaus, Florida Keys |
| Harbour seal | *Phoca vitulina* | `terraintool:harbour_seal` | in the mod | pinniped | 2–5 | meat, leather | Ben Nevis, Big Sur, Chalk Coast, Fjords, Highland Glens, Redwood Coast, The Arctic |
| Walrus | *Odobenus rosmarus* | `terraintool:walrus` | in the mod | pinniped | 2–6 | meat, leather | The Arctic |
| Sea otter | *Enhydra lutris* | `terraintool:sea_otter` | in the mod | pinniped | 1–3 | meat, leather | Big Sur, Redwood Coast |
| Manatee | *Trichechus manatus* | `terraintool:manatee` | in the mod | pinniped | 1–2 | meat | Everglades, Florida Keys |
| Flamingo | *Phoenicopterus* | `terraintool:flamingo` | in the mod | wader | 4–10 | meat, feathers | Everglades, Florida Keys, Las Marismas |
| Heron | *Ardea* | `terraintool:heron` | in the mod | wader | 1–2 | meat, feathers | Everglades, Florida Keys, Kweilin Karst, Las Marismas |
| Forest elephant | *Loxodonta cyclotis* | `terraintool:forest_elephant` | in the mod | elephant | 2–4 | meat, leather | Bateke Plateaus |
| Blacktip reef shark | *Carcharhinus melanopterus* | `terraintool:reef_shark` | in the mod | shark | 1–2 | meat | Bora Bora, Florida Keys, Moorea |
| Great white shark | *Carcharodon carcharias* | `terraintool:great_white_shark` | in the mod | shark | 1–1 | meat | Big Sur, Cape Formentor |
| Manta ray | *Mobula alfredi* | `terraintool:manta_ray` | in the mod | ray | 1–2 | meat | Bora Bora, Moorea |
| Southern stingray | *Hypanus americanus, Dasyatis pastinaca* | `terraintool:stingray` | in the mod | ray | 1–3 | meat | Cape Formentor, Everglades, Florida Keys, Mediterranean Coast |
| Rattlesnake | *Crotalus* | `terraintool:rattlesnake` | in the mod | snake | 1–1 | leather | Big Sur, Canyon, Death Valley, Grand Tetons, Sonoran Desert |
| Adder | *Vipera berus* | `terraintool:adder` | in the mod | snake | 1–1 | leather | Apuseni Mountains, Dolomites, Highland Glens, Lake Country |
| Rock python | *Python sebae, Python bivittatus* | `terraintool:rock_python` | in the mod | snake | 1–1 | leather | Bateke Plateaus, Everglades, Lake Kivu |
| Chuckwalla | *Sauromalus ater* | `terraintool:chuckwalla` | in the mod | lizard | 1–3 | leather | Death Valley, Sonoran Desert |
| Nile monitor | *Varanus niloticus* | `terraintool:nile_monitor` | in the mod | lizard | 1–2 | leather | Bateke Plateaus, Lake Kivu |
| Wall lizard | *Podarcis* | `terraintool:wall_lizard` | in the mod | lizard | 2–4 | — | Cape Formentor, Colchis, Crimean Peninsula, Mediterranean Coast |
| Beaver | *Castor canadensis, Castor fiber* | `terraintool:beaver` | in the mod | beaver | 1–3 | leather | Blue Ridge, Dells of the Wisconsin, Grand Tetons, Lake Country, Lena Pillars |
| Golden eagle | *Aquila chrysaetos* | `terraintool:golden_eagle` | in the mod | raptor | 1–1 | feathers | Apuseni Mountains, Ben Nevis, Dolomites, Grand Tetons, Highland Glens, Himalayas |
| Bald eagle | *Haliaeetus leucocephalus* | `terraintool:bald_eagle` | in the mod | raptor | 1–1 | feathers | Dells of the Wisconsin, Lake Country, Muldrow Glacier, Redwood Coast |
| Andean condor | *Vultur gryphus* | `terraintool:andean_condor` | in the mod | raptor | 1–1 | feathers | Andes: the Apurímac |
| Osprey | *Pandion haliaetus* | `terraintool:osprey` | in the mod | raptor | 1–1 | feathers | Cape Formentor, Everglades, Florida Keys, Lakes of Killarney |
| European robin | *Erithacus rubecula* | `terraintool:robin` | in the mod | songbird | 2–4 | feathers | Apuseni Mountains, Colchis, Highland Glens, Lakes of Killarney, Lake Country |
| Bee-eater | *Merops apiaster* | `terraintool:bee_eater` | in the mod | songbird | 2–5 | feathers | Abiod Valley, Crimean Peninsula, Las Marismas, Mediterranean Coast |
| Mountain bluebird | *Sialia currucoides* | `terraintool:mountain_bluebird` | in the mod | songbird | 2–4 | feathers | Big Sur, Blue Ridge, Grand Tetons |
| Sunbird | *Cinnyris* | `terraintool:sunbird` | in the mod | songbird | 2–4 | feathers | Bateke Plateaus, Lake Kivu |

## By continent

Shares are of each category's weight.

### Abiod Valley

* **Land:** Feral goat 15%, Partridge 10%, Barbary sheep 10%, Rabbit or hare 10%, Wild ass 8%, Golden jackal 8%, Red fox 8%, Feral sheep 8%, Macaque 8%, Sandgrouse 5%, Dromedary 5%, Bee-eater 5%
* **Fish:** Cod 100%
* **For a survival player now:** feathers, leather, meat, wool

### Ahaggar Mountains

* **Land:** Sandgrouse 13%, Dromedary 13%, Barbary sheep 13%, Dorcas gazelle 13%, Rabbit or hare 13%, Red fox 10%, Partridge 6%, Golden jackal 6%, Wild ass 6%, Feral goat 6%
* **Fish:** Cod 100%
* **For a survival player now:** feathers, leather, meat; no wool

### Andes: the Apurímac

* **Land:** Llama and guanaco 30%, Quail 11%, Red fox 11%, Rabbit or hare 11%, Feral sheep 11%, Wild duck 7%, White-tailed deer 7%, Spectacled bear 4%, Cougar 4%, Andean condor 4%
* **Fish:** Salmon and trout 100%
* **For a survival player now:** feathers, leather, meat, wool

### Apuseni Mountains

* **Land:** Red deer 11%, Wild boar 11%, Red fox 11%, Roe deer 9%, Rabbit or hare 9%, Feral sheep 9%, Grouse 7%, Grey wolf 7%, Pheasant 4%, Chamois 4%, Brown bear 4%, Wild cattle 4%, European robin 4%, Lynx 2%, Adder 2%, Golden eagle 2%
* **Fish:** Salmon and trout 100%
* **For a survival player now:** feathers, leather, meat, wool

### Bateke Plateaus

* **Land:** Grey parrot 29%, Helmeted guineafowl 12%, Red river hog 12%, African buffalo 9%, Frog 9%, Gorilla 6%, Nile monitor 6%, Sunbird 6%, Leopard 3%, Forest elephant 3%, Crocodile 3%, Rock python 3%
* **Fish:** Reef and river fish 100%
* **For a survival player now:** feathers, leather, meat; no wool

### Ben Nevis

* **Land:** Red deer 21%, Feral sheep 16%, Rabbit or hare 13%, Grouse 11%, Red fox 11%, Wild cattle 8%, Ptarmigan 8%, Feral goat 5%, Harbour seal 5%, Golden eagle 3%
* **Fish:** Salmon and trout 67%, Cod 33%
* **For a survival player now:** feathers, leather, meat, wool

### Big Sur

* **Land:** Mule deer 18%, Rabbit or hare 15%, Quail 12%, Wild boar 9%, Coyote 9%, Wild turkey 9%, Red fox 9%, Harbour seal 9%, Mountain bluebird 6%, Cougar 3%, Rattlesnake 3%
* **Fish:** Cod 56%, Salmon and trout 44%
* **Water:** Squid 38%, Dolphin 25%, Sea otter 25%, Great white shark 13%
* **For a survival player now:** feathers, ink, leather, meat; no wool

### Blue Ridge

* **Land:** White-tailed deer 21%, Wild turkey 15%, Rabbit or hare 15%, Red fox 13%, Grouse 8%, Wild duck 5%, Black bear 5%, Coyote 5%, Beaver 5%, Mountain bluebird 5%, Elk (wapiti) 3%
* **Fish:** Salmon and trout 60%, Cod 40%
* **For a survival player now:** feathers, leather, meat; no wool

### Bora Bora

* **Land:** Sea turtle 55%, Junglefowl 27%, Polynesian pig 18%
* **Fish:** Reef and river fish 76%, Pufferfish 24%
* **Water:** Dolphin 27%, Squid 27%, Nautilus 20%, Blacktip reef shark 13%, Manta ray 13%
* **For a survival player now:** feathers, ink, leather, meat, scutes; no wool

### Canyon

* **Land:** Rabbit or hare 19%, Quail 13%, Mule deer 13%, Bighorn sheep 10%, Coyote 10%, Wild horse 10%, Feral sheep 10%, Pronghorn 6%, Rattlesnake 6%, Wild ass 3%
* **Fish:** Cod 100%
* **For a survival player now:** feathers, leather, meat, wool

### Cape Formentor

* **Land:** Feral goat 26%, Rabbit or hare 19%, Partridge 13%, Feral sheep 13%, Wall lizard 13%, Quail 6%, Sea turtle 6%, Osprey 3%
* **Fish:** Cod 67%, Reef and river fish 33%
* **Water:** Dolphin 33%, Squid 33%, Southern stingray 22%, Great white shark 11%
* **For a survival player now:** feathers, ink, leather, meat, scutes, wool

### Chalk Coast

* **Land:** Feral sheep 24%, Rabbit or hare 24%, Partridge 12%, Red fox 12%, Roe deer 9%, Wild cattle 9%, Pheasant 6%, Harbour seal 6%
* **Fish:** Cod 100%
* **For a survival player now:** feathers, leather, meat, wool

### Cherry Valleys

* **Land:** Sika deer 25%, Wild boar 16%, Red fox 16%, Pheasant 13%, Macaque 13%, Rabbit or hare 9%, Wild duck 6%, Black bear 3%
* **Fish:** Salmon and trout 60%, Cod 40%
* **Water:** Squid 67%, Dolphin 33%
* **For a survival player now:** feathers, ink, leather, meat; no wool

### Colchis

* **Land:** Pheasant 13%, Wild boar 13%, Frog 11%, Golden jackal 9%, Red fox 9%, Wild duck 7%, Red deer 7%, Roe deer 7%, Water buffalo 7%, Rabbit or hare 7%, Wall lizard 4%, European robin 4%, Brown bear 2%, Grey wolf 2%
* **Fish:** Salmon and trout 57%, Cod 43%
* **Water:** Dolphin 100%
* **For a survival player now:** feathers, leather, meat; no wool

### Crimean Peninsula

* **Land:** Partridge 10%, Wild boar 10%, Red fox 10%, Rabbit or hare 10%, Feral sheep 10%, Mouflon 7%, Red deer 7%, Roe deer 7%, Feral goat 7%, Wall lizard 7%, Pheasant 5%, Quail 5%, Bee-eater 5%, Golden jackal 2%
* **Fish:** Cod 100%
* **Water:** Dolphin 100%
* **For a survival player now:** feathers, leather, meat, wool

### Death Valley

* **Land:** Rabbit or hare 26%, Quail 13%, Bighorn sheep 13%, Wild ass 13%, Coyote 13%, Chuckwalla 10%, Rattlesnake 6%, Mule deer 3%, Cougar 3%
* **Fish:** Cod 100%
* **For a survival player now:** feathers, leather, meat, wool

### Dells of the Wisconsin

* **Land:** White-tailed deer 18%, Rabbit or hare 14%, Wild turkey 11%, Red fox 11%, Grouse 7%, Wild duck 7%, Coyote 7%, Beaver 7%, Pheasant 5%, Grey wolf 5%, Frog 5%, Black bear 2%, Bald eagle 2%
* **Fish:** Salmon and trout 100%
* **For a survival player now:** feathers, leather, meat; no wool

### Dolomites

* **Land:** Alpine ibex 13%, Chamois 13%, Red deer 10%, Red fox 10%, Roe deer 8%, Rabbit or hare 8%, Wild cattle 8%, Feral sheep 8%, Partridge 5%, Grouse 5%, Ptarmigan 3%, Brown bear 3%, Grey wolf 3%, Adder 3%, Golden eagle 3%
* **Fish:** Salmon and trout 100%
* **For a survival player now:** feathers, leather, meat, wool

### Dunes

* **Land:** Sandgrouse 22%, Dromedary 22%, Rabbit or hare 22%, Dorcas gazelle 17%, Red fox 17%
* **Fish:** Cod 100%
* **For a survival player now:** feathers, leather, meat; no wool

### Everglades

* **Land:** Frog 21%, Wild duck 11%, White-tailed deer 11%, Nine-banded armadillo 11%, American alligator 8%, Wild boar 8%, Heron 8%, Wild turkey 5%, Sea turtle 5%, Flamingo 5%, Cougar 3%, Rock python 3%, Osprey 3%
* **Fish:** Reef and river fish 83%, Pufferfish 17%
* **Water:** Manatee 40%, Southern stingray 40%, Dolphin 20%
* **For a survival player now:** feathers, leather, meat, scutes; no wool

### Fjords

* **Land:** Reindeer (caribou) 12%, Red deer 12%, Red fox 12%, Rabbit or hare 12%, Wild duck 9%, Moose 9%, Feral sheep 9%, Harbour seal 9%, Grouse 6%, Ptarmigan 6%, Grey wolf 3%
* **Fish:** Salmon and trout 56%, Cod 44%
* **For a survival player now:** feathers, leather, meat, wool

### Florida Keys

* **Land:** White-tailed deer 25%, Sea turtle 25%, Wild duck 13%, Flamingo 13%, Heron 13%, Crocodile 6%, Osprey 6%
* **Fish:** Reef and river fish 81%, Pufferfish 19%
* **Water:** Dolphin 25%, Squid 25%, Southern stingray 25%, Blacktip reef shark 17%, Manatee 8%
* **For a survival player now:** feathers, ink, leather, meat, scutes; no wool

### Grand Tetons

* **Land:** Elk (wapiti) 13%, American bison 8%, Rabbit or hare 8%, Grouse 6%, Moose 6%, Mule deer 6%, Pronghorn 6%, Coyote 6%, Red fox 6%, Mountain bluebird 6%, Wild duck 4%, Bighorn sheep 4%, Grey wolf 4%, Beaver 4%, Brown bear 2%, Black bear 2%, Cougar 2%, Rattlesnake 2%, Golden eagle 2%
* **Fish:** Salmon and trout 100%
* **For a survival player now:** feathers, leather, meat, wool

### Highland Glens

* **Land:** Red deer 15%, Feral sheep 11%, Rabbit or hare 11%, Red fox 9%, Grouse 7%, Wild cattle 7%, Roe deer 6%, Capercaillie 6%, European robin 6%, Pheasant 4%, Wild duck 4%, Ptarmigan 4%, Feral goat 4%, Harbour seal 4%, Adder 2%, Golden eagle 2%
* **Fish:** Salmon and trout 67%, Cod 33%
* **For a survival player now:** feathers, leather, meat, wool

### Himalayas

* **Land:** Wild yak 16%, Himalayan tahr 13%, Partridge 10%, Bharal (blue sheep) 10%, Feral goat 10%, Red fox 10%, Wild ass 6%, Feral sheep 6%, Rabbit or hare 6%, Snow leopard 3%, Grey wolf 3%, Brown bear 3%, Golden eagle 3%
* **Fish:** Salmon and trout 100%
* **For a survival player now:** feathers, leather, meat, wool

### Kweilin Karst

* **Land:** Water buffalo 22%, Frog 22%, Macaque 17%, Junglefowl 17%, Wild boar 13%, Heron 9%
* **Fish:** Reef and river fish 73%, Salmon and trout 27%
* **For a survival player now:** feathers, leather, meat; no wool

### Lakes of Killarney

* **Land:** Red deer 20%, Rabbit or hare 13%, Feral sheep 10%, Red fox 10%, Wild duck 8%, Sika deer 8%, Wild cattle 8%, European robin 8%, Grouse 5%, Pheasant 5%, Feral goat 5%, Osprey 3%
* **Fish:** Salmon and trout 73%, Cod 27%
* **For a survival player now:** feathers, leather, meat, wool

### Lake Country

* **Land:** Red fox 13%, Moose 11%, Rabbit or hare 11%, Capercaillie 9%, Grouse 7%, Wild duck 7%, Reindeer (caribou) 7%, Roe deer 7%, Grey wolf 7%, Feral sheep 7%, Beaver 4%, European robin 4%, Brown bear 2%, Lynx 2%, Adder 2%, Bald eagle 2%
* **Fish:** Salmon and trout 67%, Cod 33%
* **For a survival player now:** feathers, leather, meat, wool

### Lake Kivu

* **Land:** Grey parrot 10%, Feral goat 10%, Helmeted guineafowl 8%, Golden monkey 8%, Red river hog 8%, Wild cattle 8%, Frog 8%, Sunbird 8%, Wild duck 5%, African buffalo 5%, Feral sheep 5%, Junglefowl 5%, Nile monitor 5%, Gorilla 3%, Leopard 3%, Rock python 3%
* **Fish:** Reef and river fish 100%
* **For a survival player now:** feathers, leather, meat, wool

### Las Marismas

* **Land:** Rabbit or hare 15%, Frog 11%, Wild duck 9%, Wild horse 9%, Red deer 8%, Wild boar 8%, Flamingo 8%, Partridge 6%, Wild cattle 6%, Red fox 6%, Bee-eater 6%, Quail 4%, Heron 4%, Iberian lynx 2%
* **Fish:** Cod 100%
* **Water:** Dolphin 100%
* **For a survival player now:** feathers, leather, meat; no wool

### Lena Pillars

* **Land:** Reindeer (caribou) 13%, Red fox 13%, Rabbit or hare 10%, Grouse 8%, Wild duck 8%, Moose 8%, Wild horse 8%, Grey wolf 8%, Capercaillie 8%, Roe deer 5%, Brown bear 5%, Beaver 5%, Lynx 3%
* **Fish:** Salmon and trout 100%
* **For a survival player now:** feathers, leather, meat; no wool

### Mediterranean Coast

* **Land:** Rabbit or hare 18%, Wild boar 14%, Feral goat 14%, Partridge 9%, Red fox 9%, Feral sheep 9%, Wall lizard 9%, Bee-eater 7%, Quail 5%, Sea turtle 5%, Golden jackal 2%
* **Fish:** Cod 100%
* **Water:** Squid 43%, Dolphin 29%, Southern stingray 29%
* **For a survival player now:** feathers, ink, leather, meat, scutes, wool

### Moorea

* **Land:** Sea turtle 55%, Junglefowl 27%, Polynesian pig 18%
* **Fish:** Reef and river fish 76%, Pufferfish 24%
* **Water:** Dolphin 27%, Squid 27%, Nautilus 20%, Blacktip reef shark 13%, Manta ray 13%
* **For a survival player now:** feathers, ink, leather, meat, scutes; no wool

### Muldrow Glacier

* **Land:** Moose 12%, Reindeer (caribou) 12%, Dall sheep 12%, Red fox 12%, Rabbit or hare 12%, Grey wolf 9%, Ptarmigan 9%, Grouse 6%, Wild duck 6%, Brown bear 6%, Lynx 3%, Bald eagle 3%
* **Fish:** Salmon and trout 100%
* **For a survival player now:** feathers, leather, meat, wool

### Peatland

* **Land:** Frog 18%, Red deer 15%, Rabbit or hare 15%, Grouse 12%, Feral sheep 12%, Red fox 12%, Wild duck 9%, Ptarmigan 6%
* **Fish:** Salmon and trout 100%
* **For a survival player now:** feathers, leather, meat, wool

### Redwood Coast

* **Land:** Mule deer 19%, Elk (wapiti) 16%, Red fox 13%, Rabbit or hare 13%, Quail 9%, Grouse 6%, Wild duck 6%, Black bear 6%, Harbour seal 6%, Cougar 3%, Bald eagle 3%
* **Fish:** Salmon and trout 71%, Cod 29%
* **Water:** Sea otter 100%
* **For a survival player now:** feathers, leather, meat; no wool

### Savanna

* **Land:** Helmeted guineafowl 23%, African buffalo 18%, Wild cattle 18%, Feral goat 14%, Rabbit or hare 14%, Wild ass 9%, Leopard 5%
* **Fish:** Reef and river fish 100%
* **For a survival player now:** feathers, leather, meat; no wool

### Sonoran Desert

* **Land:** Rabbit or hare 25%, Quail 16%, Javelina 13%, Coyote 13%, Mule deer 9%, Chuckwalla 9%, Bighorn sheep 6%, Rattlesnake 6%, Cougar 3%
* **For a survival player now:** feathers, leather, meat, wool

### The Arctic

* **Land:** Red fox 21%, Reindeer (caribou) 14%, Rabbit or hare 14%, Polar bear 10%, Muskox 10%, Ptarmigan 10%, Wild duck 7%, Walrus 7%, Harbour seal 7%
* **Fish:** Cod 57%, Salmon and trout 43%
* **Water:** Squid 100%
* **For a survival player now:** feathers, fish, ink, leather, meat, wool

### White Mountains

* **Land:** White-tailed deer 18%, Rabbit or hare 18%, Red fox 15%, Moose 12%, Wild turkey 12%, Grouse 9%, Wild duck 6%, Black bear 6%, Coyote 6%
* **Fish:** Salmon and trout 100%
* **For a survival player now:** feathers, leather, meat; no wool

"""Every structure besides the Mediterranean village, as the generator's library has it: the
templates (with variants) and the kinds they make up, each kind's continents, its numbers, the
ground it needs and how it is laid out (a single template fitted to the ground, a cluster of
them round a centre, or a village of streets)."""
from kit import Build
import parts
import classic
import nordic
import americas as am
import asia
import south
import europe as eu
import medi_set


def stone_pine(b, x, y, z, h=8):
    """A stone pine (umbrella pine): a tall bare trunk under a broad flat crown."""
    leaf = 'minecraft:spruce_leaves[distance=1,persistent=true,waterlogged=false]'
    for i in range(h):
        b.set(x, y + i, z, 'minecraft:spruce_log[axis=y]')
    for dx in range(-3, 4):
        for dz in range(-3, 4):
            r = (dx * dx + dz * dz) ** 0.5
            if r <= 3.3 and b.rnd.random() < 0.92:
                b.set(x + dx, y + h, z + dz, leaf)
            if r <= 2.2:
                b.set(x + dx, y + h + 1, z + dz, leaf)


def T(name, fn):
    return (name, fn)


TEMPLATES = [
    # The classics.
    T('fire_lookout', lambda: classic.fire_lookout(103)),
    T('rifugio', lambda: classic.rifugio(97)),
    T('loch_castle', lambda: classic.loch_castle(73)),
    T('mountain_shrine', lambda: classic.shrine(88)),
    T('research_station', lambda: classic.research_station(31)),
    T('abandoned_mine', lambda: classic.mine(47)),
    T('abandoned_mine_b', lambda: classic.mine(48)),
    T('lighthouse', lambda: classic.lighthouse(55)),
    T('lighthouse_b', lambda: classic.lighthouse(58, bands=('white', 'black'), height=18)),
    T('formentor_lighthouse', lambda: classic.formentor_lighthouse(56)),
    T('talaia', lambda: classic.talaia(57)),
    # The north.
    T('lake_sauna', lambda: nordic.sauna(201)),
    T('nordic_farmhouse', lambda: nordic.farmhouse(202)),
    T('nordic_barn', lambda: nordic.log_barn(203)),
    T('hay_shed', lambda: nordic.hay_shed(204)),
    T('bothy', lambda: nordic.bothy(211)),
    T('observatory_ruins', lambda: nordic.observatory_ruins(221)),
    T('tower_house', lambda: nordic.tower_house(231)),
    T('abbey_ruins', lambda: nordic.abbey_ruins(241)),
    T('birch', lambda: parts.tree_piece('birch', 251, parts.birch, 7)),
    T('spruce_tree', lambda: parts.tree_piece('spruce_tree', 252, parts.conifer, 10)),
    # The Americas.
    T('homestead_cabin', lambda: am.homestead_cabin(301)),
    T('springhouse', lambda: am.springhouse(302)),
    T('smokehouse', lambda: am.smokehouse(303)),
    T('corn_crib', lambda: am.corn_crib(304)),
    T('moonshine_still', lambda: am.moonshine_still(305)),
    T('homestead_garden', lambda: am.garden_patch(306)),
    T('apple_tree', lambda: am.apple_tree(307)),
    T('homestead_barn', lambda: am.homestead_barn(308)),
    T('bunkhouse', lambda: am.bunkhouse(311)),
    T('bunkhouse_b', lambda: am.bunkhouse(317)),
    T('cookhouse', lambda: am.cookhouse(312)),
    T('saw_shed', lambda: am.saw_shed(313)),
    T('log_deck', lambda: am.log_deck(314)),
    T('steam_donkey', lambda: am.steam_donkey(315)),
    T('redwood_stump', lambda: am.big_stump(316)),
    T('sea_fort', lambda: am.sea_fort(321)),
    T('stilt_village', lambda: am.stilt_village(322)),
    T('moulton_barn', lambda: am.moulton_barn(331)),
    T('homestead_house', lambda: am.homestead_house(332)),
    T('hay_derrick', lambda: am.hay_derrick(333)),
    T('horse_paddock', lambda: parts.paddock(334, 11, 9, wood='spruce', animals=(('minecraft:horse', 3),), name='horse_paddock')),
    T('log_chapel', lambda: am.log_chapel(341)),
    T('cliff_cabin', lambda: am.cliff_cabin(351)),
    T('point_sur_light', lambda: am.point_sur(352)),
    T('gt_saloon', lambda: am.false_front(361, 9, 11, 'gt_saloon', sign=('', 'SALOON', '', ''), kind='saloon')),
    T('gt_store', lambda: am.false_front(366, 7, 9, 'gt_store', sign=('GENERAL', 'STORE', '', ''), kind='store')),
    T('gt_bank', lambda: am.false_front(367, 7, 9, 'gt_bank', wood='spruce', sign=('', 'BANK', '', ''), kind='bank', colour='minecraft:bricks')),
    T('gt_jail', lambda: am.false_front(368, 7, 9, 'gt_jail', sign=('', 'SHERIFF', '', ''), kind='jail')),
    T('gt_assay', lambda: am.false_front(369, 7, 8, 'gt_assay', sign=('ASSAY', 'OFFICE', '', ''), kind='store')),
    T('gt_house_a', lambda: am.false_front(370, 6, 7, 'gt_house_a', sign=('', '', '', ''), kind='house', porch=False, ruin=0.25)),
    T('gt_house_b', lambda: am.false_front(371, 7, 7, 'gt_house_b', sign=('', '', '', ''), kind='house', porch=True, ruin=0.3)),
    T('gt_hotel', lambda: am.false_front(372, 9, 11, 'gt_hotel', sign=('', 'HOTEL', '', ''), kind='house', colour='minecraft:stripped_spruce_wood[axis=y]')),
    T('water_tower', lambda: am.water_tower(362)),
    T('boot_hill', lambda: am.boot_hill(363)),
    T('borax_wagon', lambda: am.wagon(364)),
    T('borax_works', lambda: am.borax_works(365)),
    T('river_mill', lambda: am.river_mill(371)),
    T('riverboat_landing', lambda: am.riverboat_landing(372)),
    T('chickee', lambda: am.chickee(381)),
    T('chickee_b', lambda: am.chickee(385, w=7, d=5)),
    T('cook_chickee', lambda: am.chickee(386, name='cook_chickee', cook=True)),
    T('dugout_canoe', lambda: am.dugout(382)),
    T('ranger_station', lambda: am.ranger_station(383)),
    T('climber_tent_y', lambda: am.base_camp_tent(395, 'yellow')),
    T('climber_tent_o', lambda: am.base_camp_tent(396, 'orange')),
    T('climber_tent_r', lambda: am.base_camp_tent(397, 'red')),
    T('cook_tent', lambda: am.cook_tent(391)),
    T('ski_plane', lambda: am.ski_plane(392)),
    T('supply_cache', lambda: am.supply_cache(393)),
    T('claim_cabin', lambda: am.claim_cabin(394)),
    # Asia.
    T('minka', lambda: asia.minka(401)),
    T('minka_tiled', lambda: asia.minka(405, 9, 7, name='minka_tiled', roof='tile')),
    T('minka_small', lambda: asia.minka(406, 7, 6, name='minka_small')),
    T('kura', lambda: asia.kura(402)),
    T('rice_paddy', lambda: asia.paddy(403)),
    T('hokora', lambda: asia.hamlet_shrine(404)),
    T('cherry_tree', lambda: parts.tree_piece('cherry_tree', 407, parts.cherry, 5)),
    T('guilin_house', lambda: asia.guilin_house(411)),
    T('guilin_house_b', lambda: asia.guilin_house(414, 9, 6, 2, name='guilin_house_b')),
    T('guilin_house_c', lambda: asia.guilin_house(415, 7, 6, 1, name='guilin_house_c')),
    T('river_pier', lambda: asia.river_pier(413)),
    T('bamboo_grove', lambda: _bamboo(416)),
    T('pagoda', lambda: asia.pagoda(421)),
    T('cliff_monastery', lambda: asia.cliff_monastery(431)),
    T('prayer_flags', lambda: asia.prayer_flags(432)),
    T('expedition_tent_o', lambda: asia.everest_tent(433, 'orange')),
    T('expedition_tent_y', lambda: asia.everest_tent(435, 'yellow')),
    T('expedition_tent_b', lambda: asia.everest_tent(436, 'blue')),
    T('puja_altar', lambda: asia.puja_altar(434)),
    T('balagan', lambda: asia.balagan(441)),
    T('izba', lambda: asia.izba(442)),
    T('ferry_station', lambda: asia.ferry_station(443)),
    # The islands and Africa.
    T('fale', lambda: south.fale(501)),
    T('fale_b', lambda: south.fale(506, 5, 5, name='fale_b')),
    T('fale_tele', lambda: south.fale(507, 11, 7, name='fale_tele', big=True)),
    T('outrigger', lambda: south.outrigger(502)),
    T('tiki', lambda: south.tiki(503)),
    T('umu', lambda: south.umu(504)),
    T('coconut_palm', lambda: south.palm_piece(505, 7)),
    T('coconut_palm_tall', lambda: south.palm_piece(508, 9)),
    T('marae', lambda: south.marae(511)),
    T('bateke_hut', lambda: south.bateke_hut(521)),
    T('bateke_hut_b', lambda: south.bateke_hut(526)),
    T('raised_granary', lambda: south.granary_hut(522)),
    T('palaver_tree', lambda: south.palaver_tree(523)),
    T('drying_rack', lambda: south.drying_rack(524)),
    T('cassava_field', lambda: south.cassava(525)),
    T('field_tent_g', lambda: south.research_tent(531, 'green')),
    T('field_tent_o', lambda: south.research_tent(534, 'orange', name='field_tent_o')),
    T('lab_tent', lambda: south.lab_tent(532)),
    T('weather_mast', lambda: south.weather_mast(533)),
    T('ghoufi', lambda: south.ghoufi(541)),
    T('agadir', lambda: south.agadir(551)),
    T('date_palm', lambda: parts.tree_piece('date_palm', 552, parts.date_palm, 8, ground='minecraft:coarse_dirt')),
    T('assekrem_hermitage', lambda: south.assekrem(561)),
    T('tuareg_tent', lambda: south.tuareg_tent(571, 'brown')),
    T('tuareg_tent_r', lambda: south.tuareg_tent(574, 'red')),
    T('tuareg_tent_w', lambda: south.tuareg_tent(575, 'white')),
    T('camel_lines', lambda: south.camel_pen(572)),
    T('desert_well', lambda: south.desert_well(573)),
    T('research_hut', lambda: south.karisoke_hut(581)),
    T('isambaza_boat', lambda: south.isambaza_boat(582)),
    # Europe, the far north, the Andes.
    T('alpine_chapel', lambda: eu.alpine_chapel(601)),
    T('wooden_church', lambda: eu.wooden_church(611)),
    T('stana', lambda: eu.stana(621)),
    T('colchian_fortress', lambda: eu.colchian_fortress(631)),
    T('georgian_house', lambda: eu.georgian_house(641)),
    T('georgian_house_b', lambda: eu.georgian_house(644)),
    T('tea_rows', lambda: eu.tea_rows(642)),
    T('marani', lambda: eu.marani(643)),
    T('swallows_nest', lambda: eu.swallows_nest(651)),
    T('cave_monastery', lambda: eu.cave_monastery(661)),
    T('rocio_house_a', lambda: eu.rocio_house(671)),
    T('rocio_house_b', lambda: eu.rocio_house(672, 7, 6, name='rocio_house_b')),
    T('rocio_house_c', lambda: eu.rocio_house(673, 11, 7, name='rocio_house_c', colour='minecraft:yellow_terracotta')),
    T('rocio_house_d', lambda: eu.rocio_house(674, 9, 6, name='rocio_house_d', colour='minecraft:light_blue_terracotta')),
    T('rocio_house_e', lambda: eu.rocio_house(675, 8, 7, name='rocio_house_e', colour='minecraft:green_terracotta')),
    T('ermita', lambda: eu.ermita(681)),
    T('stone_pine', lambda: parts.tree_piece('stone_pine', 682, stone_pine, 8, ground='minecraft:sand')),
    T('bird_hide', lambda: eu.bird_hide(691).turned(2)),
    T('whaling_station', lambda: eu.whaling_station(701)),
    T('inca_ruins', lambda: eu.inca_ruins(711)),
    T('qeswachaka', lambda: eu.qeswachaka(721, 20)),
    T('qeswachaka_28', lambda: eu.qeswachaka(722, 28)),
    T('qeswachaka_36', lambda: eu.qeswachaka(723, 36)),
    T('qeswachaka_44', lambda: eu.qeswachaka(724, 44)),
    T('ice_cave', lambda: eu.ice_cave(625)),
    T('shipwreck_dark_oak', lambda: classic.shipwreck(81, 24, 'dark_oak')),
    T('shipwreck_spruce_broken', lambda: classic.shipwreck(82, 22, 'spruce', broken=True)),
    T('shipwreck_oak', lambda: classic.shipwreck(83, 20, 'oak')),
]


def _bamboo(seed):
    b = Build('bamboo_grove', seed)
    for (x, z) in ((0, 0), (3, 1), (1, 3)):
        parts.bamboo_clump(b, x, 0, z, 5, 7)
    b.kind = 'open'
    b.foundation = 'minecraft:dirt'
    b.auto_air = False
    return b


def templates():
    return TEMPLATES


def single(id_, name, blurb, continents, site, templates_, fit='pad', chance=0.8, per_km2=0.0, per_km_coast=0.0, max_=1, spacing=800, exclude=()):
    return {'id': id_, 'name': name, 'blurb': blurb, 'continents': continents, 'exclude': list(exclude), 'site': site, 'layout': 'single',
            'templates': templates_, 'fit': fit, 'edge': 'blend',
            'rules': {'chance': chance, 'min': 0, 'per_km2': per_km2, 'per_km_coast': per_km_coast, 'max': max_, 'spacing': spacing}}


def cluster(id_, name, blurb, continents, site, landmark, houses, n, outskirts, on, ring=(10, 20), path=None, animals=(), chance=0.8, per_km2=0.008,
            max_=2, spacing=900, specials=()):
    return {'id': id_, 'name': name, 'blurb': blurb, 'continents': continents, 'site': site, 'layout': 'cluster',
            'rules': {'chance': chance, 'min': 0, 'per_km2': per_km2, 'per_km_coast': 0.0, 'max': max_, 'spacing': spacing},
            'style': {'landmark': landmark, 'houses': {'t': houses, 'n': list(n)}, 'ring': list(ring),
                      'outskirts': {'t': [[t, w] for t, w in outskirts], 'n': list(on), 'reach': 12},
                      'path': path or [['minecraft:coarse_dirt', 2], ['minecraft:dirt_path', 3], ['minecraft:gravel', 1]],
                      'animals': [list(a) for a in animals], 'specials': [dict(s) for s in specials]}}


DIRT = [['minecraft:dirt_path', 3], ['minecraft:coarse_dirt', 2], ['minecraft:gravel', 1]]
SAND = [['minecraft:sand', 4], ['minecraft:smooth_sandstone', 1]]
NO_CONTINENT_MINES = ['Bora Bora', 'Moorea', 'Florida Keys', 'Everglades', 'Las Marismas', 'The Arctic', 'Muldrow Glacier']

KINDS = [
    single('fire_lookout', 'Fire Lookout', 'A timber fire lookout on a summit: a stair climbing its tower to the cab of windows and its catwalk, the '
           'fire finder on its stand; the ranger\'s cabin at its foot.', ['Blue Ridge', 'Mountain Forest'], 'summit', ['fire_lookout'], fit='summit',
           chance=0.85, per_km2=0.006, max_=2, spacing=1000),
    single('rifugio', 'Alpine Rifugio', 'A mountain hut of the Dolomites: stone below, timber above, balconies of geraniums, the stube and its '
           'tiled stove, dormitories of bunks, a terrace of tables, the flag.', ['Dolomites'], 'slope_view', ['rifugio'], chance=0.9, per_km2=0.008, max_=2),
    single('alpine_chapel', 'Alpine Chapel', 'A little white chapel of the passes under a steep roof, its spire and bell, a cross on the rock.',
           ['Dolomites'], 'high_flat', ['alpine_chapel'], chance=0.75, per_km2=0.006, max_=2, spacing=700),
    single('loch_castle', 'Highland Castle', 'A castle by the loch: a curtain wall round its court, a gatehouse, a tower house of five storeys '
           'with its spiral stair up to the roof walk, a great hall, the laird\'s chamber.', ['Highland Glens'], 'lakeside', ['loch_castle'], chance=0.9, max_=1),
    single('bothy', 'Highland Bothy', 'A shepherd\'s bothy of stone in the glens, its fire and bunks; a stone fank of sheep beside it.',
           ['Highland Glens', 'Ben Nevis'], 'any', ['bothy'], chance=0.8, per_km2=0.008, max_=2, spacing=600),
    single('observatory_ruins', 'Summit Observatory Ruins', 'The ruins of the Ben Nevis observatory (1883 to 1904) on the summit: walls of '
           'granite, its tower\'s stub, the emergency shelter and the trig pillar.', ['Ben Nevis'], 'summit', ['observatory_ruins'], fit='summit', chance=1.0, max_=1),
    single('mountain_shrine', 'Mountain Shrine', 'A Shinto shrine: torii gates and stone lanterns up its path, the purifying basin, the hall '
           'of worship under its green copper roof, cherries in blossom.', ['Cherry Valleys'], 'slope_view', ['mountain_shrine'], chance=0.9, per_km2=0.006, max_=2),
    single('research_station', 'Arctic Research Station', 'A polar research station: modules on legs above the drifts, its lab of ice '
           'cores, the radio room, a radome, the mast, fuel tanks, a snowcat.', ['The Arctic'], 'ice_shore', ['research_station'], chance=0.95, max_=1),
    single('whaling_station', 'Abandoned Whaling Station', 'A whaling station long abandoned: its slipway, rusting tanks, the boiler house, '
           'black bunkhouses, a whale\'s bones on the shingle.', ['The Arctic'], 'shore', ['whaling_station'], chance=0.7, max_=1),
    single('abandoned_mine', 'Abandoned Mine', 'An old mine in a hillside: a timbered portal, its haulage way of rails and timber sets running '
           'deep, ore in the walls, a fallen gallery, the stope with its cart and chest; the yard outside with its shack and powder magazine.',
           ['*'], 'hillside', ['abandoned_mine', 'abandoned_mine_b'], fit='cut', chance=0.5, per_km2=0.006, max_=2, spacing=700, exclude=NO_CONTINENT_MINES),
    single('lighthouse', 'Lighthouse', 'A lighthouse on a headland, its banded tower and the light at its top for sailors at night, the '
           'keeper\'s cottage beside it.', ['*'], 'headland', ['lighthouse', 'lighthouse_b'], chance=0.45, per_km_coast=0.008, max_=2, spacing=1400,
           exclude=['Cape Formentor', 'Big Sur', 'Dells of the Wisconsin', 'Lake Country', 'Lakes of Killarney', 'Lake Kivu', 'Lena Pillars', 'Everglades']),
    single('formentor_lighthouse', 'Formentor Lighthouse', 'The light at the end of Cape Formentor, white over the keepers\' house.',
           ['Cape Formentor'], 'headland', ['formentor_lighthouse'], chance=1.0, max_=1),
    single('talaia', 'Watchtower', 'A Mallorcan talaia: a round tower of rough stone on the coast, its door high in its wall, the signal fire '
           'on its top.', ['Cape Formentor', 'Mediterranean Coast'], 'headland', ['talaia'], chance=0.7, per_km_coast=0.01, max_=2, spacing=800),
    single('lake_sauna', 'Lakeside Sauna', 'A sauna of logs by a lake, its hot room and stove of stones, a jetty out into the water.',
           ['Lake Country'], 'lakeside', ['lake_sauna'], fit='waterfront', chance=0.9, per_km2=0.015, max_=3, spacing=600),
    single('tower_house', 'Tower House', 'A tower house by the lake (after Ross Castle): a tall keep round its stair, its bawn wall and corner '
           'towers, a boat drawn up.', ['Lakes of Killarney'], 'lakeside', ['tower_house'], chance=0.9, max_=1),
    single('abbey_ruins', 'Abbey Ruins', 'A ruined abbey (after Muckross): a roofless church and its tower, the cloister round a great yew, '
           'old graves.', ['Lakes of Killarney'], 'flat', ['abbey_ruins'], chance=0.75, max_=1),
    single('sea_fort', 'Sea Fort', 'A brick sea fort (after Fort Jefferson): casemates in two tiers, guns at the embrasures, a moat, the parade '
           'ground of palms, its little lighthouse.', ['Florida Keys'], 'shore', ['sea_fort'], chance=0.8, max_=1),
    single('stilt_village', 'Stilt Shacks', 'Fishing shacks on stilts over the shallows, joined by a boardwalk from the shore, skiffs tied up.',
           ['Florida Keys'], 'shore', ['stilt_village'], fit='shore', chance=0.85, per_km_coast=0.01, max_=2, spacing=700),
    single('log_chapel', 'Log Chapel', 'A log chapel (after the Chapel of the Transfiguration): its bell in a frame by the gate, the great '
           'window behind the altar.', ['Grand Tetons'], 'flat', ['log_chapel'], chance=0.85, max_=1),
    single('point_sur_light', 'Point Sur Light', 'A lighthouse of granite on its rock over the sea.', ['Big Sur'], 'headland', ['point_sur_light'], chance=0.95, max_=1),
    single('cliff_cabin', 'Cliff Cabin', 'A cabin of redwood at the cliff\'s edge, its deck and hot tub, a painter\'s easel.',
           ['Big Sur'], 'slope_view', ['cliff_cabin'], fit='brink', chance=0.8, per_km2=0.008, max_=2, spacing=600),
    single('borax_works', 'Borax Works', 'The ruins of a borax refinery of adobe, its boiler and vats, white piles of borax, the twenty-mule '
           'team\'s wagons.', ['Death Valley'], 'flat', ['borax_works'], chance=0.85, max_=1),
    single('river_mill', 'River Mill', 'A grist mill by the river, its great water wheel in the race, the millstones and flour inside.',
           ['Dells of the Wisconsin', 'Mountain Forest'], 'riverside', ['river_mill'], chance=0.8, per_km2=0.006, max_=2, spacing=800),
    single('riverboat_landing', 'Riverboat Landing', 'A landing on the river, a sternwheeler moored at it, a ticket booth, benches and lamps.',
           ['Dells of the Wisconsin'], 'riverside', ['riverboat_landing'], fit='waterfront', chance=0.8, max_=1),
    single('ranger_station', 'Ranger Station', 'A ranger station on stilts at the marsh\'s edge, its radio mast, a dock with an airboat.',
           ['Everglades'], 'wetland', ['ranger_station'], fit='waterfront', chance=0.85, max_=1),
    single('claim_cabin', 'Gold Claim Cabin', 'A prospector\'s cabin by a creek: a cache on stilts, the sluice box.', ['Muldrow Glacier'], 'riverside',
           ['claim_cabin'], chance=0.8, per_km2=0.008, max_=2, spacing=600),
    single('pagoda', 'Karst Pagoda', 'A pagoda on a karst peak: tiers of white walls and red pillars under curled eaves, a ladder up its '
           'central pillar.', ['Kweilin Karst'], 'summit', ['pagoda'], fit='summit', chance=0.9, per_km2=0.006, max_=2),
    single('cliff_monastery', 'Cliff Monastery', 'A monastery on a mountainside (after the Tiger\'s Nest): white halls with red roofs and gold '
           'finials stepping up a terrace, prayer wheels, butter lamps.', ['Himalayas'], 'slope_view', ['cliff_monastery'], chance=0.9, max_=1),
    single('ferry_station', 'River Ferry', 'A ferry station on the Lena: a landing stage, the ferry and its wheelhouse, the ferryman\'s hut.',
           ['Lena Pillars'], 'riverside', ['ferry_station'], fit='waterfront', chance=0.8, max_=1),
    single('marae', 'Marae', 'A Polynesian temple ground: the ahu platform of black stone, upright stones, a paved court, tiki.',
           ['Bora Bora', 'Moorea'], 'flat', ['marae'], chance=0.85, max_=1),
    single('ghoufi', 'Ghoufi Cliff Houses', 'Houses of stone and mud brick stacked on terraces up the gorge\'s wall, stairs between them, palms '
           'by the stream below.', ['Abiod Valley'], 'hillside', ['ghoufi'], fit='cut', chance=0.9, max_=1),
    single('agadir', 'Fortified Granary', 'A great granary of mud brick round a court, its storerooms in tiers with their little doors, walks '
           'and ladders, crenels.', ['Abiod Valley', 'Ahaggar Mountains'], 'flat', ['agadir'], chance=0.75, max_=1),
    single('assekrem_hermitage', 'Assekrem Hermitage', 'The hermitage on the Assekrem: a house of dry stone and its chapel on the summit, a '
           'terrace for the sunrise over the peaks.', ['Ahaggar Mountains'], 'summit', ['assekrem_hermitage'], fit='summit', chance=1.0, max_=1),
    single('colchian_fortress', 'Colchian Fortress', 'The ruins of a fortress on a hill: walls and round towers of rough stone, a domed church\'s '
           'shell, finds in the ground.', ['Colchis'], 'slope_view', ['colchian_fortress'], chance=0.85, max_=1),
    single('swallows_nest', "Swallow's Nest", 'A little Gothic castle at a cliff\'s edge over the sea: its tower of pointed windows, turrets, '
           'a terrace.', ['Crimean Peninsula'], 'cliff', ['swallows_nest'], fit='brink', chance=0.9, max_=1),
    single('cave_monastery', 'Cave Monastery', 'A monastery cut into a cliff: its gallery, the cells\' windows and doors, the chapel deep '
           'inside, its bell in a frame.', ['Crimean Peninsula'], 'cliff', ['cave_monastery'], fit='cut', chance=0.8, max_=1),
    single('wooden_church', 'Wooden Church', 'A Carpathian church of dark logs, its roof steep and tall, a slender spire, a graveyard of '
           'wooden crosses.', ['Apuseni Mountains'], 'any', ['wooden_church'], chance=0.85, per_km2=0.006, max_=2),
    single('stana', 'Sheepfold', 'A shepherds\' stana: the hut where the cheese is made, the pen of sheep, the bench by the fire.',
           ['Apuseni Mountains'], 'high_flat', ['stana'], chance=0.8, per_km2=0.008, max_=2, spacing=600),
    single('bird_hide', 'Bird Hide', 'A hide on stilts at the marsh\'s edge, its viewing slits, a boardwalk, the birds\' sign.',
           ['Las Marismas'], 'wetland', ['bird_hide'], fit='waterfront', chance=0.8, per_km2=0.006, max_=2, spacing=500),
    single('inca_ruins', 'Inca Ruins', 'Inca ruins on a mountainside (after Choquequirao): terraces stepping down, roofless halls of fitted '
           'stone, a sun temple, llamas; finds in the soil.', ['Andes: the Apurímac', 'Andes: the Apurimac'], 'hillside', ['inca_ruins'], fit='cut', chance=0.9, max_=2),
    cluster('farmstead', 'Nordic Farmstead', 'A farm of red-painted log buildings: the farmhouse, its barn and hay shed, a garden, birches.',
            ['Lake Country'], 'flat', ['nordic_farmhouse'], ['nordic_barn', 'hay_shed'], (2, 2), [('homestead_garden', 2), ('birch', 3), ('apple_tree', 1)], (3, 6),
            ring=(12, 18), path=DIRT, animals=(('minecraft:chicken', 2, 4),)),
    cluster('homestead', 'Mountain Homestead', 'An Appalachian homestead: the log cabin and its porch, a barn, the springhouse, smokehouse and '
            'corn crib, a garden and apple trees, and (if you look) a still in the laurel.', ['Blue Ridge', 'Mountain Forest'], 'flat', ['homestead_cabin'],
            ['homestead_barn', 'springhouse', 'smokehouse', 'corn_crib'], (3, 4), [('homestead_garden', 2), ('apple_tree', 3), ('moonshine_still', 1)], (3, 6),
            ring=(12, 20), path=DIRT, animals=(('minecraft:chicken', 2, 3),)),
    cluster('logging_camp', 'Logging Camp', 'An old logging camp among the redwoods: the cookhouse, bunkhouses, the saw shed, a log deck and the '
            'steam donkey, great stumps.', ['Redwood Coast'], 'forest', ['cookhouse'], ['bunkhouse', 'bunkhouse_b', 'saw_shed'], (2, 3),
            [('log_deck', 2), ('steam_donkey', 1), ('redwood_stump', 3)], (3, 6), ring=(12, 20), path=DIRT),
    cluster('rice_hamlet', 'Rice Hamlet', 'A hamlet of thatched farmhouses (minka) and their storehouse among rice paddies, its little shrine, '
            'cherries.', ['Cherry Valleys'], 'flat', ['hokora'], ['minka', 'minka_tiled', 'minka_small', 'kura'], (3, 5),
            [('rice_paddy', 4), ('cherry_tree', 3)], (4, 7), ring=(10, 18), path=DIRT),
    cluster('river_village', 'River Village', 'A village of white houses and grey curled roofs by the river, bamboo groves, its pier and rafts.',
            ['Kweilin Karst'], 'riverside', ['guilin_house_b'], ['guilin_house', 'guilin_house_c', 'guilin_house'], (3, 6), [('bamboo_grove', 3), ('rice_paddy', 2)],
            (2, 5), ring=(10, 18), path=[['minecraft:stone_bricks', 2], ['minecraft:cobblestone', 2], ['minecraft:gravel', 1]]),
    cluster('himalaya_base_camp', 'Base Camp', 'An expedition\'s base camp high in the mountains: tents of every colour on platforms of stone, '
            'the puja altar and its flags, supplies.', ['Himalayas'], 'peak_camp', ['puja_altar'], ['expedition_tent_o', 'expedition_tent_y', 'expedition_tent_b'],
            (4, 7), [('prayer_flags', 2), ('supply_cache', 2)], (2, 4), ring=(8, 14), path=[['minecraft:gravel', 2], ['minecraft:cobblestone', 1]]),
    cluster('yakut_village', 'Yakut Village', 'A village of the Lena: balagans of leaning logs under earth roofs, log houses, horses at the '
            'carved hitching posts.', ['Lena Pillars'], 'flat', ['balagan'], ['izba', 'balagan', 'izba'], (3, 5), [('hay_shed', 2), ('horse_paddock', 1)], (2, 3),
            ring=(12, 20), path=DIRT),
    cluster('fale_village', 'Polynesian Village', 'A village of fale (open houses of thatch on coral platforms) round its meeting house, '
            'outrigger canoes on the beach, palms, tiki, the earth oven.', ['Bora Bora', 'Moorea'], 'shore', ['fale_tele'], ['fale', 'fale_b', 'fale'], (4, 7),
            [('outrigger', 2), ('coconut_palm', 4), ('coconut_palm_tall', 2), ('tiki', 2), ('umu', 1)], (6, 10), ring=(10, 18), path=SAND),
    cluster('savanna_village', 'Savanna Village', 'A village of round huts of mud and thatch round its palaver tree, raised granaries, cassava '
            'fields, drying racks.', ['Bateke Plateaus'], 'flat', ['palaver_tree'], ['bateke_hut', 'bateke_hut_b', 'raised_granary', 'bateke_hut'], (5, 8),
            [('cassava_field', 2), ('drying_rack', 2)], (2, 4), ring=(10, 18), path=DIRT, animals=(('minecraft:chicken', 2, 4),)),
    cluster('research_camp', 'Field Research Camp', 'An ecologists\' field camp: the lab tent of samples and maps, sleeping tents, a weather mast.',
            ['Bateke Plateaus'], 'any', ['lab_tent'], ['field_tent_g', 'field_tent_o'], (2, 3), [('weather_mast', 1), ('supply_cache', 1)], (1, 2), ring=(7, 11),
            chance=0.6, max_=1),
    cluster('tuareg_camp', 'Tuareg Camp', 'A camp of the Tuareg: tents of leather and cloth round a well, rugs and cushions within, camels.',
            ['Ahaggar Mountains', 'Dunes'], 'flat', ['desert_well'], ['tuareg_tent', 'tuareg_tent_r', 'tuareg_tent_w'], (3, 5), [('camel_lines', 2), ('date_palm', 1)],
            (1, 3), ring=(8, 14), path=SAND, chance=0.8, max_=2),
    cluster('gorilla_camp', 'Gorilla Research Camp', 'A research camp in the mountain forest (after Karisoke): green huts and tents, a fire, the '
            'trackers\' gear.', ['Lake Kivu'], 'forest', ['research_hut'], ['field_tent_g', 'field_tent_g'], (2, 3), [('weather_mast', 1)], (0, 1), ring=(7, 11),
            chance=0.85, max_=1),
    cluster('kivu_village', 'Fishing Village', 'A fishing village on the lake: round huts, the trimarans drawn up on the shore, nets on their racks.',
            ['Lake Kivu'], 'lakeside', ['palaver_tree'], ['bateke_hut', 'bateke_hut_b', 'bateke_hut'], (4, 6), [('isambaza_boat', 2), ('drying_rack', 3)], (3, 5),
            ring=(10, 16), path=DIRT),
    cluster('tea_hamlet', 'Tea Hamlet', 'A hamlet of the tea hills: houses of stone and timber with long carved balconies, the wine cellar of '
            'buried jars, rows of tea.', ['Colchis'], 'high_flat', ['marani'], ['georgian_house', 'georgian_house_b'], (2, 4), [('tea_rows', 4), ('med_vineyard', 1)],
            (3, 6), ring=(10, 18), path=DIRT),
    cluster('mormon_row', 'Mormon Row', 'Homesteads of the Tetons: the great barn and its lean-tos, the pink house, the hay derrick, horses in '
            'their paddock.', ['Grand Tetons'], 'flat', ['moulton_barn'], ['homestead_house', 'hay_derrick', 'horse_paddock'], (2, 3), [('hay_derrick', 1), ('apple_tree', 2)],
            (1, 3), ring=(14, 22), path=DIRT, chance=0.9, max_=2),
    cluster('glacier_base_camp', 'Glacier Base Camp', 'A climbers\' base camp on the glacier: tents behind walls of snow, the cook tent, a bush '
            'pilot\'s ski plane, caches.', ['Muldrow Glacier'], 'glacier', ['cook_tent'], ['climber_tent_y', 'climber_tent_o', 'climber_tent_r'], (3, 5),
            [('ski_plane', 1), ('supply_cache', 2)], (2, 3), ring=(8, 14), path=[['minecraft:snow_block', 1]], chance=0.9, max_=1),
    cluster('chickee_camp', 'Chickee Camp', 'A Seminole camp of chickees (platforms under palmetto thatch, open to the air), the cook chickee '
            'and its fire, dugout canoes.', ['Everglades'], 'flat', ['cook_chickee'], ['chickee', 'chickee_b'], (3, 5), [('dugout_canoe', 2), ('coconut_palm', 1)],
            (2, 3), ring=(8, 14), path=DIRT, chance=0.85, max_=2),
]

# Two villages of streets besides the Mediterranean: the ghost town and El Rocio.
GHOST_TOWN = {
    'id': 'ghost_town', 'name': 'Ghost Town',
    'blurb': 'A mining town of the desert long abandoned: false-fronted buildings along dusty streets (the saloon, the store, the bank, the '
             'sheriff\'s office, the hotel), boards gone from their walls; its water tower, boot hill, wagons.',
    'continents': ['Death Valley', 'Sonoran Desert', 'Canyons'],
    'rules': {'chance': 0.85, 'min': 0, 'per_km2': 0.01, 'per_km_coast': 0.0, 'max': 2, 'spacing': 1000},
    'site': 'flat', 'layout': 'village',
    'style': {
        'radius': [26, 36],
        'plaza': {'size': [9, 11], 'paving': [['minecraft:coarse_dirt', 2], ['minecraft:sand', 2], ['minecraft:red_sand', 1]], 'border': 'minecraft:coarse_dirt',
                  'center': ['water_tower'], 'corner': ['borax_wagon']},
        'landmark': ['gt_saloon'],
        'specials': [{'t': ['gt_bank'], 'n': [1, 1], 'near': 'plaza'}, {'t': ['gt_store'], 'n': [1, 1], 'near': 'plaza'},
                     {'t': ['gt_jail'], 'n': [0, 1], 'near': 'plaza'}, {'t': ['gt_hotel'], 'n': [0, 1], 'near': 'plaza'},
                     {'t': ['gt_assay'], 'n': [0, 1], 'near': 'plaza'}],
        'houses': {'t': ['gt_house_a', 'gt_house_b', 'gt_house_a', 'gt_house_b'], 'n': [4, 9]},
        'roads': {'main': [2, 3], 'length': [22, 36], 'width': 5, 'lanes': [0, 2], 'lane_length': [8, 14], 'lane_width': 3,
                  'surface': [['minecraft:coarse_dirt', 3], ['minecraft:sand', 2], ['minecraft:red_sand', 1]], 'lane_surface': [['minecraft:coarse_dirt', 2], ['minecraft:sand', 1]],
                  'steps': 'minecraft:sandstone_stairs', 'max_climb': 3},
        'street': {'every': 40, 'trees': [], 'tree_every': 99},
        'edge': {'wall': [['minecraft:sandstone', 2], ['minecraft:cut_sandstone', 1], ['minecraft:smooth_sandstone', 1]], 'cap': 'minecraft:sandstone_slab[type=bottom,waterlogged=false]'},
        'outskirts': {'t': [['boot_hill', 1], ['borax_wagon', 2]], 'n': [1, 3], 'reach': 16},
        'outliers': [], 'animals': [],
    },
}
EL_ROCIO = {
    'id': 'el_rocio', 'name': 'El Rocio',
    'blurb': 'The village of the marshes\' pilgrimage: white houses with porches and hitching rails along streets of sand, the great white '
             'Ermita at its heart, horses, stone pines.',
    'continents': ['Las Marismas'],
    'rules': {'chance': 0.95, 'min': 0, 'per_km2': 0.0, 'per_km_coast': 0.0, 'max': 1, 'spacing': 1000},
    'site': 'town', 'layout': 'village',
    'style': {
        'radius': [34, 46],
        'plaza': {'size': [15, 19], 'paving': [['minecraft:sand', 5], ['minecraft:smooth_sandstone', 1]], 'border': 'minecraft:smooth_sandstone',
                  'center': ['desert_well'], 'corner': ['stone_pine', 'med_lamp', 'med_bench']},
        'landmark': ['ermita'],
        'specials': [],
        'houses': {'t': ['rocio_house_a', 'rocio_house_b', 'rocio_house_c', 'rocio_house_d', 'rocio_house_e'], 'n': [10, 20]},
        'roads': {'main': [3, 4], 'length': [26, 40], 'width': 5, 'lanes': [2, 4], 'lane_length': [10, 18], 'lane_width': 3,
                  'surface': [['minecraft:sand', 6], ['minecraft:smooth_sandstone', 1]], 'lane_surface': [['minecraft:sand', 4]], 'steps': 'minecraft:sandstone_stairs',
                  'max_climb': 3},
        'street': {'lamp': 'med_lamp', 'every': 12, 'trees': ['stone_pine'], 'tree_every': 18},
        'edge': {'wall': [['minecraft:smooth_sandstone', 2], ['minecraft:white_concrete', 1]], 'cap': 'minecraft:smooth_sandstone_slab[type=bottom,waterlogged=false]'},
        'outskirts': {'t': [['horse_paddock', 2], ['stone_pine', 3]], 'n': [3, 6], 'reach': 16},
        'outliers': [], 'animals': [['minecraft:horse', 2, 4]],
    },
}
KINDS += [GHOST_TOWN, EL_ROCIO]

# Since mod 0.26 (a world's generation 1): older worlds go without them.
NEW_KINDS = [
    single('qeswachaka', 'Rope Bridge', "The Q'eswachaka, the last Inca rope bridge, woven anew of grass every year: its floor sagging over the "
           'gorge between stone abutments, hand ropes netted to it on either side, new rope piled at its end.', ['Andes: the Apurímac', 'Andes: the Apurimac'],
           'gorge', ['qeswachaka', 'qeswachaka_28', 'qeswachaka_36', 'qeswachaka_44'], fit='span', chance=1.0, max_=2, spacing=600),
    single('ice_cave', 'Ice Cave', 'The Scărișoara ice cave: a great shaft in the karst, wooden stairs down its walls to the hall below, where a '
           "block of ice thousands of years old fills the floor, columns of ice rising from it; the keeper's cabin by the shaft.",
           ['Apuseni Mountains'], 'high_flat', ['ice_cave'], chance=1.0, max_=1),
    single('shipwreck', 'Shipwreck', 'A sailing ship on the sea floor: its hull settled into the sand, the deck holed, the mainmast lying beside it; '
           "maps in the captain's cabin, supplies in the hold, treasure in the stern.", ['*'], 'open_sea',
           ['shipwreck_dark_oak', 'shipwreck_spruce_broken', 'shipwreck_oak'], fit='seabed', chance=0.5, per_km_coast=0.006, max_=2, spacing=900,
           exclude=['Lake Country', 'Dells of the Wisconsin', 'Lakes of Killarney', 'Lake Kivu']),
]
for k in NEW_KINDS:
    k['since'] = 1
KINDS += NEW_KINDS

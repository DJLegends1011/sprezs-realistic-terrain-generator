"""The Mediterranean village as the generator's library has it: its templates (thirty houses of
every size and colour, its church, palazzo, inn, bakery, market, press, mill, harbour and the
things of its streets) and the kind of structure they make up, laid out anew at every site."""
import medi
import medi_big as big


def _houses():
    out = []
    sizes = [(7, 8, 2, 'low'), (6, 7, 2, 'low'), (8, 9, 2, 'low'), (7, 7, 1, 'terrace'), (9, 8, 2, 'low'), (7, 9, 3, 'low'),
             (6, 8, 2, 'terrace'), (8, 8, 2, 'gable'), (9, 10, 2, 'low'), (7, 8, 1, 'low'), (8, 7, 2, 'terrace'), (6, 9, 3, 'low'),
             (9, 9, 3, 'low'), (7, 10, 2, 'low'), (8, 8, 1, 'terrace'), (6, 7, 1, 'low'), (7, 8, 2, 'gable'), (9, 8, 1, 'terrace'),
             (8, 10, 3, 'terrace'), (7, 7, 2, 'low'), (6, 8, 2, 'low'), (9, 9, 2, 'gable'), (8, 9, 1, 'low'), (7, 9, 2, 'terrace'),
             (6, 7, 2, 'terrace'), (8, 8, 3, 'low'), (9, 10, 1, 'low'), (7, 8, 3, 'terrace')]
    for i, (w, d, f, r) in enumerate(sizes):
        seed = 100 + i * 7
        sc = medi.SCHEMES[(i * 5) % len(medi.SCHEMES)]
        out.append((f'med_house_{i}', (lambda seed=seed, w=w, d=d, f=f, r=r, sc=sc: medi.house(seed, w, d, f, r, scheme=sc, balcony=f > 1))))
    return out


HOUSES = _houses()


def templates():
    return HOUSES + [
        ('med_church_a', lambda: big.church(11, big.WHITE)),
        ('med_church_b', lambda: big.church(12, big.CREAM)),
        ('med_palazzo_a', lambda: big.palazzo(91, big.OCHRE)),
        ('med_palazzo_b', lambda: big.palazzo(92, medi.SCHEMES[3])),
        ('med_osteria', lambda: big.osteria(21)),
        ('med_bakery', lambda: big.bakery(31)),
        ('med_loggia', lambda: big.loggia(41)),
        ('med_press', lambda: big.olive_press(51)),
        ('med_windmill', lambda: big.windmill(61)),
        ('med_quay', lambda: big.quay(81)),
        ('med_fish_store', lambda: big.fish_store(82)),
        ('med_fountain', lambda: big.fountain_piece(71)),
        ('med_well', lambda: big.well_piece(72)),
        ('med_edicola', lambda: big.shrine(73)),
        ('med_lamp', lambda: big.lamp(74)),
        ('med_bench', lambda: big.bench_piece(75)),
        ('med_cypress_7', lambda: big.cypress_piece(76, 7)),
        ('med_cypress_9', lambda: big.cypress_piece(77, 9)),
        ('med_cypress_11', lambda: big.cypress_piece(78, 11)),
        ('med_olive', lambda: big.olive_piece(79, False)),
        ('med_olive_big', lambda: big.olive_piece(80, True)),
        ('med_garden', lambda: big.garden(83)),
        ('med_vineyard', lambda: big.vines(84)),
    ]


PAVING = [['minecraft:stone_bricks', 4], ['minecraft:polished_andesite', 2], ['minecraft:andesite', 1], ['minecraft:cracked_stone_bricks', 1],
          ['minecraft:mossy_stone_bricks', 1]]
LANE = [['minecraft:cobblestone', 3], ['minecraft:stone_bricks', 2], ['minecraft:gravel', 1], ['minecraft:andesite', 1], ['minecraft:mossy_cobblestone', 1]]
WALL = [['minecraft:stone_bricks', 3], ['minecraft:mossy_stone_bricks', 1], ['minecraft:cobblestone', 2], ['minecraft:mossy_cobblestone', 1],
        ['minecraft:andesite', 1]]

KINDS = [{
    'id': 'mediterranean_village',
    'name': 'Mediterranean Village',
    'blurb': 'A village of whitewashed and ochre houses climbing a hill by the sea, round a piazza with its church and campanile; '
             'lanes and steps between them, an osteria, a bakery, a market, olive groves and vineyards round about, a harbour '
             'below where the sea is near. Laid out anew at every site.',
    'continents': ['Mediterranean Coast', 'Cape Formentor'],
    'rules': {'chance': 0.95, 'min': 0, 'per_km2': 0.025, 'per_km_coast': 0.0, 'max': 3, 'spacing': 700},
    'site': 'coast_town',
    'layout': 'village',
    'style': {
        'radius': [44, 60],
        'plaza': {'size': [11, 15], 'paving': PAVING, 'border': 'minecraft:polished_andesite', 'center': ['med_fountain', 'med_well'],
                  'corner': ['med_cypress_9', 'med_bench', 'med_lamp']},
        'landmark': ['med_church_a', 'med_church_b'],
        'specials': [
            {'t': ['med_osteria'], 'n': [1, 1], 'near': 'plaza'},
            {'t': ['med_bakery'], 'n': [1, 1], 'near': 'plaza'},
            {'t': ['med_loggia'], 'n': [0, 1], 'near': 'plaza'},
            {'t': ['med_palazzo_a', 'med_palazzo_b'], 'n': [0, 1], 'near': 'plaza'},
        ],
        'houses': {'t': [n for n, _ in HOUSES], 'n': [14, 30]},
        'roads': {'main': [3, 4], 'length': [26, 48], 'width': 3, 'lanes': [3, 6], 'lane_length': [10, 22], 'lane_width': 2,
                  'surface': PAVING, 'lane_surface': LANE, 'steps': 'minecraft:stone_brick_stairs', 'max_climb': 6},
        'street': {'lamp': 'med_lamp', 'every': 10, 'bench': 'med_bench', 'trees': ['med_cypress_7', 'med_cypress_9', 'med_cypress_11'],
                   'tree_every': 14},
        'edge': {'wall': WALL, 'cap': 'minecraft:stone_brick_slab[type=bottom,waterlogged=false]'},
        'outskirts': {'t': [['med_garden', 3], ['med_vineyard', 2], ['med_olive', 4], ['med_olive_big', 2], ['med_cypress_9', 2],
                            ['med_cypress_11', 1]], 'n': [8, 18], 'reach': 22},
        'outliers': [
            {'t': ['med_windmill'], 'n': [0, 1], 'near': 'high'},
            {'t': ['med_press'], 'n': [0, 1], 'near': 'edge'},
            {'t': ['med_edicola'], 'n': [1, 2], 'near': 'road_end'},
        ],
        'harbour': {'t': ['med_quay'], 'with': ['med_fish_store'], 'reach': 70},
        'animals': [['minecraft:cat', 2, 4], ['minecraft:donkey', 0, 1]],
    },
}]

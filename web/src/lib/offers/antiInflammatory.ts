// Curated anti-inflammatory filter for offers (Danish catalogue).
//
// Port of LifeHub's antiInflammatory.js / the Android AntiInflammatory.kt — keep them in sync
// (antiInflammatory.test.ts checks the Kotlin classifier's audit cases).
//
// Built on the evidence behind Mediterranean / Nordic anti-inflammatory eating: vegetables, fruit and
// berries, legumes, nuts and seeds, whole grains, extra virgin olive oil, oily fish, herbs and spices,
// plain fermented dairy, tea and coffee. Lean poultry and eggs are kept as compatible protein.
//
// Deliberately strict, because a false "yes" is worse than a missed offer:
//  1. An offer must match an explicit allow-list word in its product name (never a whole aisle).
//  2. Any veto word in the name or description rejects it, so a bundle like "laks eller fiskefrikadeller"
//     fails if one of its variants is junk.
//  3. Red and processed meat, added sugar, refined flour, fried/breaded food, seed oils, sweetened or
//     flavoured dairy, juice, soft drinks and alcohol are always out.
//
// Rule syntax matches the aisle rules: "=x" whole word, "x$" word ending, "^x" word start, plain "x"
// substring of a word; a term with a space must appear as that phrase.

import { normalize } from './normalize'

export interface AntiInflamGroup {
  id: string
  emoji: string
  nameEn: string
  nameDa: string
  whyEn: string
  whyDa: string
  words: readonly string[]
}

/** Danish name and explanation per group id. */
const ANTI_INFLAM_DA: Record<string, [string, string]> = {
  fish: [
    'Fisk & skaldyr',
    'Fed fisk (laks, ørred, makrel, sild) er den rigeste kilde til omega-3 (EPA/DHA), som dæmper betændelsessignaler. Hvid fisk og skaldyr er magert, rent protein. Røget fisk er salt, så frisk eller frossen er hverdagsvalget.',
  ],
  poultry: [
    'Fjerkræ & æg',
    'Naturel, uforarbejdet kylling, kalkun og æg er magert protein, der passer på en antiinflammatorisk tallerken (i stedet for rødt og forarbejdet kød). Paneret, marineret, saltlagt eller pålæg er udeladt.',
  ],
  dairy: [
    'Naturel yoghurt & kefir',
    'Naturel syrnet mælk (yoghurt, skyr, kefir) giver levende kulturer, der støtter tarmens barriere. Kun tydeligt naturelle produkter – varianter med smag eller sødning er udeladt.',
  ],
  drinks: [
    'Te & kaffe',
    'Grøn og sort te og kaffe er blandt de største kilder til polyfenoler i nordisk kost og hænger sammen med mindre inflammation. Iste, smagsvarianter, 3-i-1 og sødede udgaver er udeladt.',
  ],
  olive: [
    'Oliven- & rapsolie',
    'Ekstra jomfru olivenolie er rygraden i middelhavskosten: enkeltumættet fedt plus oleocanthal, der virker lidt som en mild ibuprofen. Koldpresset rapsolie er det nordiske modstykke med plante-omega-3. Raffinerede og blandede olier er udeladt.',
  ],
  nuts: [
    'Nødder & kerner',
    'Valnødder, mandler og kerner giver polyfenoler, fibre, magnesium og (hør, chia, valnødder) plante-omega-3. Kun naturelle: saltede, krydrede, overtrukne og jordnøddeprodukter er udeladt.',
  ],
  legumes: [
    'Bønner & linser',
    'Bønner, linser og kikærter fodrer de tarmbakterier, der danner antiinflammatoriske kortkædede fedtsyrer, og hænger sammen med lavere CRP.',
  ],
  grains: [
    'Fuldkorn',
    'Havre, rug og andet fuldkorn giver beta-glucan og kornfibre, der holder blodsukkeret stabilt og sænker inflammationsmarkører. Hvedemel, pasta, hvidt brød og havre med smag er udeladt.',
  ],
  vegetables: [
    'Grøntsager',
    'Grøntsager – især bladgrønt, kål, tomater og farverige rødder – er fulde af fibre, carotenoider, sulforafan og andre antioxidanter.',
  ],
  fruit: [
    'Frugt & bær',
    'Bær, granatæble, citrus, æbler og anden hel frugt giver anthocyaniner, flavonoider og C-vitamin. Kun hel frugt – juice, syltetøj, dåsefrugt og sødet tørret frugt er udeladt. Dadler er meget søde: nyd dem i små portioner.',
  ],
  spices: [
    'Krydderurter & krydderier',
    'Gurkemeje, ingefær, kanel, hvidløg og friske krydderurter indeholder nogle af de stærkeste antiinflammatoriske stoffer i maden. Kun enkelte krydderier – salte eller søde blandinger og kosttilskud er udeladt.',
  ],
}

const RAW_GROUPS: Omit<AntiInflamGroup, 'nameDa' | 'whyDa'>[] = [
  {
    id: 'fish',
    emoji: '🐟',
    nameEn: 'Fish & seafood',
    whyEn:
      'Oily fish (salmon, trout, mackerel, herring) is the richest source of EPA/DHA omega-3, which damp down inflammatory signalling. White fish and shellfish are lean, clean protein. Smoked fish is salty, so fresh or frozen is the everyday choice.',
    words: [
      'laks',
      '^ørred',
      'makrel',
      '=sild',
      'kippers',
      'sardin',
      '=tun',
      'tunfisk',
      'tunsteak',
      'torsk',
      'kuller',
      '^sej',
      'mørksej',
      'alaskasej',
      'kulmule',
      'rødspætte',
      'hellefisk',
      'rejer',
      '=rogn',
      'torskerogn',
      'muslinger',
      'kammusling',
      'krabbe',
      'hummer',
    ],
  },
  {
    id: 'poultry',
    emoji: '🍗',
    nameEn: 'Poultry & eggs',
    whyEn:
      'Plain, unprocessed chicken, turkey and eggs are lean protein that fits an anti-inflammatory plate (in place of red and processed meat). Breaded, marinated, brined or deli products are out.',
    words: ['kylling', 'kalkun', 'fasan', 'perlehøne', '=æg', 'hønseæg', 'skrabeæg', 'frilandsæg', 'økoæg', 'buræg'],
  },
  {
    id: 'dairy',
    emoji: '🥛',
    nameEn: 'Plain yoghurt & kefir',
    whyEn:
      'Plain fermented dairy (yoghurt, skyr, kefir) supplies live cultures that support the gut barrier. Only clearly plain products — flavoured or sweetened variants are out.',
    words: ['yoghurt', 'skyr', 'kefir', '=ymer', '=a38'],
  },
  {
    id: 'drinks',
    emoji: '🍵',
    nameEn: 'Tea & coffee',
    whyEn:
      'Green and black tea and coffee are among the biggest polyphenol sources in a Nordic diet and are linked with lower inflammation. Iced, flavoured, 3-in-1 and sweetened versions are out.',
    words: ['=te', 'grøn te', 'urtete', 'matcha', 'rooibos', 'kaffe', 'espresso', 'kaffebønner', 'hele bønner'],
  },
  {
    id: 'olive',
    emoji: '🫒',
    nameEn: 'Olive & rapeseed oil',
    whyEn:
      'Extra virgin olive oil is the backbone of the Mediterranean diet: monounsaturated fat plus oleocanthal, which acts much like a mild ibuprofen. Cold-pressed rapeseed oil is the Nordic equivalent, with plant omega-3. Refined and blended oils are out.',
    words: ['olivenolie', '=oliven', 'rapsolie'],
  },
  {
    id: 'nuts',
    emoji: '🌰',
    nameEn: 'Nuts & seeds',
    whyEn:
      'Walnuts, almonds and seeds bring polyphenols, fibre, magnesium and (flax, chia, walnuts) plant omega-3. Plain only: salted, flavoured, coated and peanut products are left out.',
    words: [
      'valnødder',
      'valnøddekerner',
      'hasselnødder',
      '^mandler',
      'cashew',
      'pekannødder',
      'paranødder',
      'pistacienødder',
      'macadamia',
      'nøddemix',
      '=nødder',
      '=kerner',
      'græskarkerner',
      'solsikkekerner',
      'mandelflager',
      '=frø',
      'chiafrø',
      'hørfrø',
      'sesamfrø',
      'hampfrø',
    ],
  },
  {
    id: 'legumes',
    emoji: '🫘',
    nameEn: 'Beans & lentils',
    whyEn:
      'Beans, lentils and chickpeas feed the gut bacteria that make anti-inflammatory short-chain fatty acids, and are linked with lower CRP.',
    words: [
      'kikærter',
      'linser',
      'sorte bønner',
      'kidneybønner',
      'hvide bønner',
      'limabønner',
      'edamame',
      'hummus',
      '=ærter',
      '^ærter',
      'fine ærter',
      'grønne bønner',
      'bønnespirer',
    ],
  },
  {
    id: 'grains',
    emoji: '🌾',
    nameEn: 'Whole grains',
    whyEn:
      'Oats, rye and other whole grains bring beta-glucan and cereal fibre, which steady blood sugar and lower inflammatory markers. Refined flour, pasta, white bread and flavoured oats are out.',
    words: [
      'havregryn',
      'solgryn',
      'havreris',
      'havreflager',
      'rugmel',
      'rugkerner',
      'rugflager',
      'rugbrød',
      'fuldkorn',
      'grahamsmel',
      'byggryn',
      'perlespelt',
      'quinoa',
      'boghvede',
      'bulgur',
      'brunris',
      'fuldkornsris',
    ],
  },
  {
    id: 'vegetables',
    emoji: '🥦',
    nameEn: 'Vegetables',
    whyEn:
      'Vegetables — especially leafy greens, cabbage family, tomatoes and colourful roots — are packed with fibre, carotenoids, sulforaphane and other antioxidants.',
    words: [
      'agurk',
      'tomat',
      'passata',
      '=salat',
      'salatmix',
      'salatblanding',
      'icebergsalat',
      'salathoved',
      'hjertesalat',
      'romainesalat',
      'bladsalat',
      'babysalat',
      'feldsalat',
      'rucola',
      'spinat',
      'grønkål',
      'blomkål',
      'broccoli',
      'rosenkål',
      'spidskål',
      'hvidkål',
      'rødkål',
      'savoykål',
      'palmekål',
      'kålrabi',
      'pak choi',
      'bok choy',
      'squash',
      'aubergine',
      'peberfrugt',
      'pebermix',
      'spidspeber',
      'snackpeber',
      'gulerod',
      'gulerødder',
      'rødbede',
      'pastinak',
      'persillerod',
      'selleri',
      'porre',
      '=løg',
      'rødløg',
      'forårsløg',
      'skalotteløg',
      'hvidløg',
      'champignon',
      'svampe',
      'østershatte',
      'shiitake',
      'asparges',
      'græskar',
      'artiskok',
      'fennikel',
      'radiser',
      'majroer',
      'grøntsag',
      'wokmix',
      'wokblanding',
      'rodfrugt',
      'batat',
      'snapærter',
      'minipeber',
      'surkål',
      'kimchi',
      'avocado',
    ],
  },
  {
    id: 'fruit',
    emoji: '🫐',
    nameEn: 'Fruit & berries',
    whyEn:
      'Berries, pomegranate, citrus, apples and other whole fruit deliver anthocyanins, flavonoids and vitamin C. Whole fruit only — juice, jam, canned and sweetened dried fruit are out. Dates are very sweet: enjoy in small portions.',
    words: [
      'æble',
      'pære',
      'banan',
      'appelsin',
      'citron',
      '=lime',
      'clementin',
      'klementin',
      'mandarin',
      'grapefrugt',
      'pomelo',
      'kaki',
      'kiwi',
      'mango',
      'ananas',
      'vindruer',
      '=druer',
      'blåbær',
      'hindbær',
      'jordbær',
      'brombær',
      'solbær',
      'tranebær',
      'kirsebær',
      'blommer',
      'fersken',
      'ferskner',
      'nektarin',
      'abrikos',
      'melon',
      'figner',
      'dadler',
      'svesker',
      '=bær',
      'skovbær',
      'bærmix',
      'bærblanding',
    ],
  },
  {
    id: 'spices',
    emoji: '🌿',
    nameEn: 'Herbs & spices',
    whyEn:
      'Turmeric, ginger, cinnamon, garlic and fresh herbs contain some of the most potent anti-inflammatory compounds in food. Single spices only — salty or sugary blends and supplements are out.',
    words: [
      'kanel',
      'gurkemeje',
      'ingefær',
      'spidskommen',
      'koriander',
      'persille',
      'basilikum',
      '=dild',
      'timian',
      'rosmarin',
      'oregano',
      'purløg',
      'mynte',
      'kardemomme',
      'nelliker',
      'krydderurter',
      'panch phoron',
      'sumak',
    ],
  },
]

export const ANTI_INFLAM_GROUPS: readonly AntiInflamGroup[] = RAW_GROUPS.map((g) => ({
  ...g,
  nameDa: ANTI_INFLAM_DA[g.id]?.[0] ?? g.nameEn,
  whyDa: ANTI_INFLAM_DA[g.id]?.[1] ?? g.whyEn,
}))

export const ANTI_INFLAM_BY_ID: Readonly<Record<string, AntiInflamGroup>> = Object.fromEntries(
  ANTI_INFLAM_GROUPS.map((g) => [g.id, g]),
)

/** Short summary of what the filter leaves out, for the UI (Danish). */
export const ANTI_INFLAM_EXCLUDED_DA =
  'Udeladt: rødt og forarbejdet kød, tilsat sukker, hvedemel, pasta og hvidt brød, friturestegt eller paneret mad, frøolier og raffinerede olier, produkter med smag, salt eller overtræk, juice, sodavand, alkohol, syltet eller sukkersaltet fisk (inkl. gravad) og færdigretter. Ost, smør, fløde og kartofler er ikke skadelige, bare ikke antiinflammatoriske, så de er også udeladt.'

/** Short summary of what the filter leaves out, for the UI (English). */
export const ANTI_INFLAM_EXCLUDED_EN =
  'Left out: red & processed meat, added sugar, white flour, pasta & white bread, fried or breaded food, seed oils and refined oils, ' +
  'flavoured, salted or coated products, juice, soft drinks, alcohol, pickled or sugar-cured fish (incl. gravad) and ready meals. ' +
  "Cheese, butter, cream and potatoes aren't harmful, just not anti-inflammatory, so they're left out too."

// Veto words, checked against the product name and description.
const VETO = [
  // Red meat (any variant in a bundle is enough).
  'okse',
  '^svin',
  'svine',
  'gris',
  'kalv',
  '=lam',
  'lamme',
  '=and',
  'andebryst',
  'andelår',
  'vildsvin',
  'hjort',
  '=vildt',
  '^ged',
  // Processed meat and fish, cooking styles, ready food.
  'bacon',
  'skinke',
  'pølse',
  'salami',
  'chorizo',
  'serrano',
  'salchichon',
  'kabanossi',
  'bresaola',
  'pålæg',
  'postej',
  'pate$',
  'paté$',
  'sylte',
  'hamburgerryg',
  'flæsk',
  'medister',
  'frikadelle',
  'kødbolle',
  'nuggets',
  'burger',
  'kebab',
  'gyros',
  'shawarma',
  'cordon',
  'paner',
  'indbagt',
  'confit',
  'marineret',
  'marinerede',
  'marinade',
  '=rasp',
  'i sprød',
  'sprød dej',
  'sprødstegt',
  'bbq',
  'barbecue',
  'stegt',
  'friteret',
  'pommes',
  'fries',
  'chips',
  'røsti',
  'gratin',
  'tempura',
  'panko',
  'wellington',
  'hollandaise',
  'ovnbakke',
  'ovnklar',
  'ovnpose',
  'surimi',
  'krabbestænger',
  'teriyaki',
  'tikka',
  'tandoori',
  'sweet chili',
  'glasur',
  'glaser',
  '=soja',
  'sojasauce',
  'tamari',
  'citronpeber',
  '=asian',
  'gravad',
  'færdigkogt',
  'stuve',
  'stuvning',
  '^fyldt',
  'fyld$',
  'fyldning',
  'ristede løg',
  'sprøde løg',
  'crouton',
  'caesar',
  'cæsar',
  'guacamole',
  'tzatziki',
  'salsa',
  'agurk salat',
  'løg ristede',
  'løg sprøde',
  'snapper',
  'kaviar',
  'lumpfish',
  'stenbider',
  'ørredrogn',
  'lakserogn',
  'sous vide',
  'ratatouille',
  'bøffer',
  'strudel',
  'muffin',
  'sorbet',
  '=pure',
  'puré',
  'klemme',
  'armagnac',
  'toddy',
  'flødekartofler',
  'pulled',
  'pizza',
  'pinsa',
  'lasagne',
  'tærte',
  'tartelet',
  'snitter',
  'forårsruller',
  'sushi',
  'tapas',
  'fiskefars',
  'farsbrød',
  'rullesteg',
  'hakkebøf',
  'spyd',
  'bistronne',
  'spareribs',
  'julesild',
  'kryddersild',
  '=krydder',
  'karry',
  'sennep',
  'k salat',
  'kartof',
  'langkål',
  '=gryde',
  'gryderet',
  'grydesteg',
  'paprikagryde',
  'gule ærter',
  'eddike',
  'abrikoskerner',
  // Sugar, sweets and bakery.
  'sukker',
  'sukret',
  'sirup',
  'honning',
  'chokolade',
  'choko',
  'kakao',
  'karamel',
  'marcipan',
  'nougat',
  'slik$',
  'slikpose',
  'bolcher',
  'vingummi',
  'lakrids',
  'kiks',
  'småkager',
  '^kage',
  'kage$',
  'kager$',
  'cookies',
  'vafler',
  'flødebolle',
  'skum$',
  '=is',
  'flødeis',
  'pistacieis',
  'iskasse',
  'isbar',
  'ispraliner',
  'iskage',
  'iskaffe',
  'dessert',
  'fromage',
  'mousse',
  'tiramisu',
  'risalamande',
  'risengrød',
  'grød$',
  'marmelade',
  'syltetøj',
  '=gele',
  'sauce',
  'sovs',
  'nutella',
  'crunchies',
  'granola',
  'musli',
  'mysli',
  'cornflakes',
  '^fras',
  'havrefras',
  'cruesli',
  'morgenmad',
  '=bran',
  '=pops',
  'æbleskive',
  'pandekage',
  'pebernødder',
  'kanelsnegl',
  'kanelstjerne',
  'snurre',
  'vanilje',
  'julekage',
  'honningkage',
  'smoothie',
  'overtrukne',
  'overtræk',
  'sødet',
  'sødede',
  'sødemiddel',
  'mos$',
  'kompot',
  'chutney',
  'citronmåne',
  'kugler',
  'pastiller',
  'tyggegummi',
  'kinder',
  'påske',
  '=bar',
  'bars',
  'barer',
  'latte',
  'cappuccino',
  '=chai',
  '=lassi',
  'mangolassi',
  'kandis',
  'studentermix',
  '=sødt',
  '3 i 1',
  '3in1',
  // Refined grains and bread.
  '=mel',
  'kagemel',
  'tipo',
  'melblanding',
  'brødblanding',
  'bageblanding',
  'pasta',
  'spaghetti',
  'fusilli',
  'penne',
  'farfalle',
  'gnocchi',
  'fettuccine',
  'tagliatelle',
  'nudler',
  'nudel',
  'nuddel',
  '=ris',
  'grødris',
  'risret',
  'tortilla',
  '^pita',
  'fladbrød',
  'baguette',
  'croissant',
  'bolle',
  'boller',
  'rundstykke',
  'flute',
  '=dej',
  'pizzadej',
  'butterdej',
  'filodej',
  'toast',
  'majs',
  'crackers',
  'kiksebar',
  'panettone',
  'pandoro',
  'puffed',
  '=wrap',
  'wraps',
  // Fats, dairy fat and sauces.
  'smør',
  'margarine',
  'fløde',
  '=creme',
  'cremefine',
  'cremefyld',
  'fraiche',
  'dressing',
  'mayonnaise',
  'remoulade',
  'aioli',
  'ketchup',
  'pesto',
  'dip$',
  'bruschetta',
  'mælk$',
  '=ost',
  'hytteost',
  'flødeost',
  'smøreost',
  'skæreost',
  'skiveost',
  'salatost',
  '=feta',
  'mozzarella',
  'cheddar',
  'gouda',
  'parmesan',
  'danbo',
  'havarti',
  '=brie',
  'pecorino',
  '=grana',
  'ricotta',
  'mascarpone',
  'solsikkeolie',
  '=solsikke',
  'sojaolie',
  'majsolie',
  'palmeolie',
  'kokosfedt',
  'svinefedt',
  'andefedt',
  'pomace',
  'raffineret',
  // Drinks and alcohol.
  'juice',
  'saft$',
  '^most$',
  'æblemost',
  'sodavand',
  '=cola',
  '^cola',
  'coca',
  'pepsi',
  'fanta',
  'sprite',
  'faxe',
  'tuborg',
  'schweppes',
  'energy',
  'energidrik',
  'drik',
  '=iste',
  'ice tea',
  '=iced',
  '=kold',
  'cold brew',
  'shot',
  'øl$',
  '=vin',
  'gløgg',
  'likør',
  '=rom',
  'cider',
  // English descriptions.
  'honey',
  'glaze',
  'glazed',
  'sunflower',
  'breaded',
  'fried',
  'sweetened',
  'flavour',
  'flavor',
  'flavoured',
  'flavored',
  'caramel',
  'vanilla',
  'creamed',
  '=pie',
  'ready meal',
  'salted',
  '=sweet',
  'syrup',
  '=sugar',
  // Other processed products and supplements.
  '=protein',
  'high protein',
  'proteinbar',
  'proteindrik',
  'proteinpulver',
  'whey',
  'saltet',
  'saltede',
  'saltstænger',
  '=salt',
  'suppe',
  'færdigret',
  'dinner kit',
  'måltid',
  'tex mex',
  'taco',
  'sandwich',
  'snack',
  'jordnød',
  'peanut',
  'spanske mandler',
  'syltet',
  'syltede',
  'pickles',
  'asier',
  'herregårdsrødkål',
  'krydderi',
  'bouillon',
  'fond$',
  'kosttilskud',
  'tablet',
  'piller',
  // Non-food that can carry food words.
  'kattemad',
  'hundemad',
  'foder',
  '=kat',
  '=hund',
  '^hunde',
  '^katte',
  'whiskas',
  'felix',
  'sheba',
  'pedigree',
  'vildfugl',
  'fuglefrø',
  'shampoo',
  'sæbe',
  'tandpasta',
  'lotion',
  'hudpleje',
  'scrub',
  'maske',
  'opvask',
  'middel',
  'rengøring',
  'duft',
  'lys$',
  '^skål',
  'salatskål',
  '=filter',
  'filtre',
  'kaffefilter',
  'maskine',
  'kværn',
  'presser',
  'rivejern',
  'kugleske',
  '=ske',
  'porcelæn',
  'kande',
  'krus$',
  'kop$',
  '^holder',
  'kapselholder',
  'til løs te',
  'plante',
  'træ$',
  '=potte',
  'urtepotte',
  'frøpose',
  'frøbånd',
  'puslespil',
  '=bog',
]

// Dairy must say it is plain, and must not mention any flavour (every fruit and spice word counts as a flavour too).
const DAIRY_PLAIN = ['naturel', '^græsk', 'tyrkisk', 'kefir', '=plain', '=ymer', '=a38']
const DAIRY_VETO = [
  'frugt',
  'stracciatella',
  'risifrutti',
  'yoggi',
  'actimel',
  'danonino',
  'light',
  'frozen',
  'frossen',
  'hasselnød',
  'kokos',
  'rabarber',
  'passion',
  'lemon',
  'hyldeblomst',
  'tropisk',
  'stykker',
  'curd',
  'drys',
  'smag',
  'nødder',
  'müsli',
  'protein',
]

// Words that would trip a veto but are fine ("sukkerærter" are snap peas, not sugar).
const SAFE_REWRITES: (readonly [string, string])[] = (
  [
    ['sukkerærter', 'snapærter'],
    ['søde kartofler', 'batat'],
    ['sød kartoffel', 'batat'],
    ['honningmelon', 'melon'],
    ['smørbønner', 'limabønner'],
    ['brune ris', 'brunris'],
    ['suppeurter', 'rodfrugt'],
    ['suppegrøntsager', 'grøntsager'],
    ['snack peber', 'minipeber'],
    ['snackpebre', 'minipeber'],
    ['snackpeber', 'minipeber'],
    ['snack tomat', 'minitomat'],
    ['snacktomat', 'minitomat'],
    ['snack gulerod', 'minigulerod'],
    ['snackgulerod', 'minigulerod'],
    ['snack gulerødder', 'minigulerødder'],
    ['snackgulerødder', 'minigulerødder'],
    ['snack agurk', 'miniagurk'],
    ['snackagurk', 'miniagurk'],
    ['spaghetti squash', 'squash'],
    ['squashnudler', 'squash'],
    ['tomatpure', 'tomatkoncentrat'],
    ['tunbøffer', 'tunsteak'],
    ['tunbøf', 'tunsteak'],
    ['med solsikke', 'med solsikkefrø'],
    ['uden tilsat sukker', ''],
    ['uden sukker', ''],
    ['uden tilsat salt', ''],
    ['uden salt', ''],
    ['uden vand', ''],
    ['uden tilsat vand', ''],
    ['ekstra jomfru', 'ekstrajomfru'],
  ] as [string, string][]
).map(([from, to]) => [normalize(from), to] as const)

type TermKind = 'phrase' | 'exact' | 'prefix' | 'suffix' | 'contains'
interface Term {
  kind: TermKind
  term: string
  raw: string
}

function compile(raw: string): Term {
  const t = raw.trim()
  if (t.includes(' ')) return { kind: 'phrase', term: normalize(t), raw: t }
  if (t.startsWith('^') && t.endsWith('$')) return { kind: 'exact', term: normalize(t.slice(1, -1)), raw: t }
  if (t.startsWith('=')) return { kind: 'exact', term: normalize(t.slice(1)), raw: t }
  if (t.startsWith('^')) return { kind: 'prefix', term: normalize(t.slice(1)), raw: t }
  if (t.endsWith('$')) return { kind: 'suffix', term: normalize(t.slice(0, -1)), raw: t }
  return { kind: 'contains', term: normalize(t), raw: t }
}

interface Text {
  text: string
  words: string[]
  has: (t: Term) => boolean
  hasAny: (terms: readonly Term[]) => boolean
  firstOf: (terms: readonly Term[]) => Term | undefined
}

function makeText(raw: string): Text {
  let n = normalize(raw)
  for (const [from, to] of SAFE_REWRITES) n = n.split(from).join(to)
  const text = ` ${n.replace(/ +/g, ' ').trim()} `
  const words = text.trim().split(' ').filter(Boolean)
  const has = (t: Term): boolean => {
    switch (t.kind) {
      case 'phrase':
        return text.includes(` ${t.term} `)
      case 'exact':
        return words.some((w) => w === t.term)
      case 'prefix':
        return words.some((w) => w.startsWith(t.term))
      case 'suffix':
        return words.some((w) => w.endsWith(t.term))
      default:
        return words.some((w) => w.includes(t.term))
    }
  }
  return {
    text,
    words,
    has,
    hasAny: (terms: readonly Term[]) => terms.some(has),
    firstOf: (terms: readonly Term[]) => terms.find(has),
  }
}

const COMPILED_GROUPS: [AntiInflamGroup, Term[]][] = ANTI_INFLAM_GROUPS.map((g) => [g, g.words.map(compile)])
const COMPILED_VETO = VETO.map(compile)
const COMPILED_DAIRY_PLAIN = DAIRY_PLAIN.map(compile)
const COMPILED_DAIRY_VETO = DAIRY_VETO.map(compile)

const JARRED = /\d\s*(ml|cl|l)\b/

/** Aisles that are never food (or never anti-inflammatory): skipped before any word matching. */
const NEVER_AISLES = new Set(['home', 'clothes', 'tech', 'toys', 'flowers', 'pets', 'care', 'household', 'alcohol'])

/** Jarred beetroot and red cabbage are pickled in sugar; fresh ones are sold by weight. */
const JARRED_ROOTS = ['rødkål', 'rødbede'].map(compile)

/** Extra vetoes that only make sense for one group. */
const GROUP_VETO: Record<string, Term[]> = Object.fromEntries(
  Object.entries<string[]>({
    // Deli, ready-cooked, brined or seasoned poultry; plain raw cuts only.
    poultry: [
      'skiver',
      'røget',
      'grill',
      'krydret',
      'krydder',
      'sticky',
      '=hot',
      'buffalo',
      'spicy',
      'peri',
      'piri',
      'mexic',
      'chili',
      'lemon',
      'herbs',
      'kogt',
      'kogte',
      'skåret',
      'lage',
      'tilsat vand',
      'fyld',
      'paprika',
      'hvidløg',
      'skalfri',
      'pasteuriseret',
    ],
    // Fish in seed oil or sweet tomato sauce.
    fish: ['i tomat', 'i olie', 'in oil', 'krydder', 'citron', 'chili'],
    // Seed oil, jars, creamed or seasoned vegetables.
    vegetables: ['i olie', '=færdig', 'fyldte', 'soltørre'],
    // Canned/jarred fruit sits in syrup ("drænet vægt" = drained weight); dried fruit is usually sugared.
    fruit: ['drænet', 'i halve', '=halve', 'i skiver', '=dåse', 'ringe', 'lage', '=glas', 'i glas', 'vand$', 'kokos'],
    // Only plain nuts and seeds.
    nuts: [
      'salt',
      'tamari',
      'chili',
      'paprika',
      'wasabi',
      'kanel',
      'røge',
      'brændte',
      'honey',
      'rosin',
      'tørret',
      'tørrede',
      'frugt',
      'studenter',
      'party',
      'fugle',
      'smag',
      'ristede',
    ],
    legumes: [
      'i tomat',
      'wasabi',
      'salt',
      'chili',
      'paprika',
      'krydret',
      'ristede',
      'tørristede',
      'jalap',
      'soltørre',
      'topping',
    ],
    // Plain whole grains, not flavoured oats or sweet bread.
    grains: [
      'frugt',
      'rosin',
      'smag',
      'instant',
      'overnight',
      'færdigkogt',
      'express',
      'mikro',
      '=lyst',
      '=hvede',
      'med hvede',
    ],
    drinks: ['vanill', 'hazel', 'hasselnød', 'irish', 'smag', 'aroma', 'karamel', 'kokos'],
    olive: ['blanding', 'aroma', 'trøffel', 'med smag'],
    spices: ['kapsler', 'kapsel', 'shot'],
  }).map(([k, v]) => [k, v.map(compile)]),
)

/** Dried fruit is usually sugared; these are reliably sold unsweetened. */
const DRIED_OK = ['figner', 'dadler', 'svesker', 'abrikos', 'blommer', 'frysetørre'].map(compile)
const DRIED = ['tørre'].map(compile)
const JARS = ['=glas', 'i glas', 'lage'].map(compile)
const FERMENTED = ['surkål', 'kimchi'].map(compile)

/** Extra virgin olive oil, plain olives, or cold-pressed rapeseed oil. */
const GOOD_OIL = ['jomfru', '=oliven', 'koldpresset'].map(compile)

/** A flavour word in yoghurt: any fruit or spice term (built from the groups themselves). */
const FLAVOUR_WORDS = ANTI_INFLAM_GROUPS.filter((g) => g.id === 'fruit' || g.id === 'spices')
  .flatMap((g) => g.words)
  .map(compile)

/** Seed and flavoured oils ("hvidløgsolie") are out; only these oils are fine. */
const OK_OILS = new Set(['olivenolie', 'jomfruolivenolie', 'ekstrajomfruolivenolie', 'rapsolie', 'olie'])

const SKYR_PLAIN = ['naturel', '=plain'].map(compile)

/** Herring is almost always sold pickled in sugar brine; only smoked or fresh herring counts. */
const HERRING_OK = ['røget', 'røgede', 'fersk', 'ferske', 'bornholmer', 'bornholmske'].map(compile)

const GREEN_SALADS = new Set([
  'icebergsalat',
  'hjertesalat',
  'romainesalat',
  'bladsalat',
  'babysalat',
  'feldsalat',
  'rucolasalat',
  'frisesalat',
  'salat',
])
const WHOLEGRAIN_BREAD = ['rug', 'fuldkorn']
const EDIBLE_SEEDS = new Set([
  'frø',
  'chiafrø',
  'hørfrø',
  'sesamfrø',
  'hampfrø',
  'solsikkefrø',
  'græskarfrø',
  'birkesfrø',
  'fennikelfrø',
  'korianderfrø',
])

/** Compound words that can't be caught with a single rule. */
function compoundVeto(words: string[]): boolean {
  return words.some(
    (w) =>
      (w.endsWith('salat') && !GREEN_SALADS.has(w)) || // kyllingesalat, tunsalat, kartoffelsalat …
      (w.includes('brød') && !WHOLEGRAIN_BREAD.some((b) => w.includes(b))) || // white, pita, garlic, protein bread
      (w.endsWith('frø') && !EDIBLE_SEEDS.has(w)) || // garden seed packets (tomatfrø)
      (w.endsWith('olie') && !OK_OILS.has(w)) || // hvidløgsolie, chiliolie, trøffelolie
      (w.length >= 5 && w.endsWith('is') && !w.endsWith('ris') && !w.endsWith('anis') && w !== 'gratis'), // kaffeis, melonis
  )
}

/**
 * The anti-inflammatory group an offer belongs to, or null when it isn't clearly anti-inflammatory.
 * `aisle` is the offer's aisle id (see classifyAisle).
 */
export function antiInflammatoryGroup(
  productName: string | null | undefined,
  description: string | null | undefined,
  aisle: string | null | undefined,
): AntiInflamGroup | null {
  if (!productName || !String(productName).trim()) return null
  if (aisle && NEVER_AISLES.has(aisle)) return null

  const name = makeText(productName)
  const full = makeText(`${productName} ${description || ''}`)
  if (full.hasAny(COMPILED_VETO) || compoundVeto(full.words)) return null

  // Brand-only names ("NAUTICA") keep the product in the description.
  const letters = String(productName).replace(/[^\p{L}]/gu, '')
  const brandOnly = letters.length > 0 && letters === letters.toUpperCase()
  const subject = brandOnly ? full : name

  for (const [group, terms] of COMPILED_GROUPS) {
    if (!subject.hasAny(terms)) continue
    if (GROUP_VETO[group.id] && full.hasAny(GROUP_VETO[group.id])) return null
    switch (group.id) {
      case 'dairy':
        if (!full.hasAny(COMPILED_DAIRY_PLAIN) || full.hasAny(COMPILED_DAIRY_VETO) || full.hasAny(FLAVOUR_WORDS))
          return null
        // Skyr ranges come in vanilla too; only skyr that says it is plain.
        if (full.words.some((w) => w.includes('skyr')) && !full.hasAny(SKYR_PLAIN)) return null
        break
      case 'vegetables':
        if (name.hasAny(JARRED_ROOTS) && JARRED.test(full.text)) return null
        // Jarred vegetables sit in sweet brine, except fermented ones (sauerkraut, kimchi).
        if (full.hasAny(JARS) && !full.hasAny(FERMENTED)) return null
        break
      case 'fish':
        if (full.words.some((w) => w.includes('sild')) && !full.hasAny(HERRING_OK)) return null
        break
      case 'fruit':
        if (full.hasAny(DRIED) && !full.hasAny(DRIED_OK)) return null
        break
      case 'poultry':
        // Seasoned or flavoured poultry; frozen "schnitzel" is usually breaded.
        if (full.hasAny(FLAVOUR_WORDS)) return null
        if (full.words.some((w) => w.includes('schnitzel')) && full.words.some((w) => w.includes('frost'))) return null
        break
      case 'olive':
        if (!full.hasAny(GOOD_OIL)) return null
        break
      default:
        break
    }
    return group
  }
  return null
}

/** Why an offer was rejected by the veto list (for tests and tuning); null when no veto word matched. */
export function antiInflammatoryVeto(productName: string, description?: string | null): string | null {
  const full = makeText(`${productName} ${description || ''}`)
  const hit = full.firstOf(COMPILED_VETO)
  if (hit) return hit.raw
  const w = full.words.find((word) => compoundVeto([word]))
  return w ? `compound:${w}` : null
}

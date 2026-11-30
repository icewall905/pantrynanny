package dk.pantrynanny.app.domain.offers

// Ported from LifeHub's AntiInflammatory.kt.
// Curated anti-inflammatory filter for offers (Danish catalogue).
//
// Built on the evidence behind Mediterranean / Nordic anti-inflammatory eating (the LifeHub coach's
// "Mediterranean-first" framework): vegetables, fruit and berries, legumes, nuts and seeds, whole
// grains, extra virgin olive oil, oily fish, herbs and spices, plain fermented dairy, tea and coffee.
// Lean poultry and eggs are kept as compatible protein.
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

/** A group of anti-inflammatory foods. Danish text comes from [ANTI_INFLAM_DA]. */
data class AntiInflamGroup(
    val id: String,
    val emoji: String,
    val nameEn: String,
    val whyEn: String,
    internal val words: List<String>,
) {
    val nameDa: String get() = ANTI_INFLAM_DA[id]?.first ?: nameEn
    val whyDa: String get() = ANTI_INFLAM_DA[id]?.second ?: whyEn
}

/** Danish name and explanation per group id. */
private val ANTI_INFLAM_DA: Map<String, Pair<String, String>> = mapOf(
    "fish" to ("Fisk & skaldyr" to "Fed fisk (laks, ørred, makrel, sild) er den rigeste kilde til omega-3 (EPA/DHA), som dæmper betændelsessignaler. Hvid fisk og skaldyr er magert, rent protein. Røget fisk er salt, så frisk eller frossen er hverdagsvalget."),
    "poultry" to ("Fjerkræ & æg" to "Naturel, uforarbejdet kylling, kalkun og æg er magert protein, der passer på en antiinflammatorisk tallerken (i stedet for rødt og forarbejdet kød). Paneret, marineret, saltlagt eller pålæg er udeladt."),
    "dairy" to ("Naturel yoghurt & kefir" to "Naturel syrnet mælk (yoghurt, skyr, kefir) giver levende kulturer, der støtter tarmens barriere. Kun tydeligt naturelle produkter – varianter med smag eller sødning er udeladt."),
    "drinks" to ("Te & kaffe" to "Grøn og sort te og kaffe er blandt de største kilder til polyfenoler i nordisk kost og hænger sammen med mindre inflammation. Iste, smagsvarianter, 3-i-1 og sødede udgaver er udeladt."),
    "olive" to ("Oliven- & rapsolie" to "Ekstra jomfru olivenolie er rygraden i middelhavskosten: enkeltumættet fedt plus oleocanthal, der virker lidt som en mild ibuprofen. Koldpresset rapsolie er det nordiske modstykke med plante-omega-3. Raffinerede og blandede olier er udeladt."),
    "nuts" to ("Nødder & kerner" to "Valnødder, mandler og kerner giver polyfenoler, fibre, magnesium og (hør, chia, valnødder) plante-omega-3. Kun naturelle: saltede, krydrede, overtrukne og jordnøddeprodukter er udeladt."),
    "legumes" to ("Bønner & linser" to "Bønner, linser og kikærter fodrer de tarmbakterier, der danner antiinflammatoriske kortkædede fedtsyrer, og hænger sammen med lavere CRP."),
    "grains" to ("Fuldkorn" to "Havre, rug og andet fuldkorn giver beta-glucan og kornfibre, der holder blodsukkeret stabilt og sænker inflammationsmarkører. Hvedemel, pasta, hvidt brød og havre med smag er udeladt."),
    "vegetables" to ("Grøntsager" to "Grøntsager – især bladgrønt, kål, tomater og farverige rødder – er fulde af fibre, carotenoider, sulforafan og andre antioxidanter."),
    "fruit" to ("Frugt & bær" to "Bær, granatæble, citrus, æbler og anden hel frugt giver anthocyaniner, flavonoider og C-vitamin. Kun hel frugt – juice, syltetøj, dåsefrugt og sødet tørret frugt er udeladt. Dadler er meget søde: nyd dem i små portioner."),
    "spices" to ("Krydderurter & krydderier" to "Gurkemeje, ingefær, kanel, hvidløg og friske krydderurter indeholder nogle af de stærkeste antiinflammatoriske stoffer i maden. Kun enkelte krydderier – salte eller søde blandinger og kosttilskud er udeladt."),
)

val ANTI_INFLAM_GROUPS = listOf(
    AntiInflamGroup(
        "fish", "🐟", "Fish & seafood",
        "Oily fish (salmon, trout, mackerel, herring) is the richest source of EPA/DHA omega-3, which damp down inflammatory signalling. White fish and shellfish are lean, clean protein. Smoked fish is salty, so fresh or frozen is the everyday choice.",
        listOf(
            "laks", "^ørred", "makrel", "=sild", "kippers", "sardin", "=tun", "tunfisk", "tunsteak", "torsk", "kuller", "^sej", "mørksej",
            "alaskasej", "kulmule", "rødspætte", "hellefisk", "rejer", "=rogn", "torskerogn", "muslinger", "kammusling", "krabbe", "hummer",
        ),
    ),
    AntiInflamGroup(
        "poultry", "🍗", "Poultry & eggs",
        "Plain, unprocessed chicken, turkey and eggs are lean protein that fits an anti-inflammatory plate (in place of red and processed meat). Breaded, marinated, brined or deli products are out.",
        listOf("kylling", "kalkun", "fasan", "perlehøne", "=æg", "hønseæg", "skrabeæg", "frilandsæg", "økoæg", "buræg"),
    ),
    AntiInflamGroup(
        "dairy", "🥛", "Plain yoghurt & kefir",
        "Plain fermented dairy (yoghurt, skyr, kefir) supplies live cultures that support the gut barrier. Only clearly plain products — flavoured or sweetened variants are out.",
        listOf("yoghurt", "skyr", "kefir", "=ymer", "=a38"),
    ),
    AntiInflamGroup(
        "drinks", "🍵", "Tea & coffee",
        "Green and black tea and coffee are among the biggest polyphenol sources in a Nordic diet and are linked with lower inflammation. Iced, flavoured, 3-in-1 and sweetened versions are out.",
        listOf("=te", "grøn te", "urtete", "matcha", "rooibos", "kaffe", "espresso", "kaffebønner", "hele bønner"),
    ),
    AntiInflamGroup(
        "olive", "🫒", "Olive & rapeseed oil",
        "Extra virgin olive oil is the backbone of the Mediterranean diet: monounsaturated fat plus oleocanthal, which acts much like a mild ibuprofen. Cold-pressed rapeseed oil is the Nordic equivalent, with plant omega-3. Refined and blended oils are out.",
        listOf("olivenolie", "=oliven", "rapsolie"),
    ),
    AntiInflamGroup(
        "nuts", "🌰", "Nuts & seeds",
        "Walnuts, almonds and seeds bring polyphenols, fibre, magnesium and (flax, chia, walnuts) plant omega-3. Plain only: salted, flavoured, coated and peanut products are left out.",
        listOf(
            "valnødder", "valnøddekerner", "hasselnødder", "^mandler", "cashew", "pekannødder", "paranødder", "pistacienødder", "macadamia", "nøddemix",
            "=nødder", "=kerner", "græskarkerner", "solsikkekerner", "mandelflager", "=frø", "chiafrø", "hørfrø", "sesamfrø", "hampfrø",
        ),
    ),
    AntiInflamGroup(
        "legumes", "🫘", "Beans & lentils",
        "Beans, lentils and chickpeas feed the gut bacteria that make anti-inflammatory short-chain fatty acids, and are linked with lower CRP.",
        listOf("kikærter", "linser", "sorte bønner", "kidneybønner", "hvide bønner", "limabønner", "edamame", "hummus", "=ærter", "^ærter", "fine ærter", "grønne bønner", "bønnespirer"),
    ),
    AntiInflamGroup(
        "grains", "🌾", "Whole grains",
        "Oats, rye and other whole grains bring beta-glucan and cereal fibre, which steady blood sugar and lower inflammatory markers. Refined flour, pasta, white bread and flavoured oats are out.",
        listOf("havregryn", "solgryn", "havreris", "havreflager", "rugmel", "rugkerner", "rugflager", "rugbrød", "fuldkorn", "grahamsmel", "byggryn", "perlespelt", "quinoa", "boghvede", "bulgur", "brunris", "fuldkornsris"),
    ),
    AntiInflamGroup(
        "vegetables", "🥦", "Vegetables",
        "Vegetables — especially leafy greens, cabbage family, tomatoes and colourful roots — are packed with fibre, carotenoids, sulforaphane and other antioxidants.",
        listOf(
            "agurk", "tomat", "passata", "=salat", "salatmix", "salatblanding", "icebergsalat", "salathoved", "hjertesalat", "romainesalat", "bladsalat", "babysalat", "feldsalat", "rucola",
            "spinat", "grønkål", "blomkål", "broccoli", "rosenkål", "spidskål", "hvidkål", "rødkål", "savoykål", "palmekål", "kålrabi",
            "pak choi", "bok choy", "squash", "aubergine", "peberfrugt", "pebermix", "spidspeber", "snackpeber", "gulerod", "gulerødder",
            "rødbede", "pastinak", "persillerod", "selleri", "porre", "=løg", "rødløg", "forårsløg", "skalotteløg", "hvidløg", "champignon",
            "svampe", "østershatte", "shiitake", "asparges", "græskar", "artiskok", "fennikel", "radiser", "majroer", "grøntsag", "wokmix",
            "wokblanding", "rodfrugt", "batat", "snapærter", "minipeber", "surkål", "kimchi", "avocado",
        ),
    ),
    AntiInflamGroup(
        "fruit", "🫐", "Fruit & berries",
        "Berries, pomegranate, citrus, apples and other whole fruit deliver anthocyanins, flavonoids and vitamin C. Whole fruit only — juice, jam, canned and sweetened dried fruit are out. Dates are very sweet: enjoy in small portions.",
        listOf(
            "æble", "pære", "banan", "appelsin", "citron", "=lime", "clementin", "klementin", "mandarin", "grapefrugt", "pomelo", "kaki",
            "kiwi", "mango", "ananas", "vindruer", "=druer", "blåbær", "hindbær", "jordbær", "brombær", "solbær", "tranebær", "kirsebær",
            "blommer", "fersken", "ferskner", "nektarin", "abrikos", "melon", "figner", "dadler", "svesker", "=bær", "skovbær", "bærmix", "bærblanding",
        ),
    ),
    AntiInflamGroup(
        "spices", "🌿", "Herbs & spices",
        "Turmeric, ginger, cinnamon, garlic and fresh herbs contain some of the most potent anti-inflammatory compounds in food. Single spices only — salty or sugary blends and supplements are out.",
        listOf(
            "kanel", "gurkemeje", "ingefær", "spidskommen", "koriander", "persille", "basilikum", "=dild", "timian", "rosmarin", "oregano",
            "purløg", "mynte", "kardemomme", "nelliker", "krydderurter", "panch phoron", "sumak",
        ),
    ),
)

val ANTI_INFLAM_BY_ID: Map<String, AntiInflamGroup> = ANTI_INFLAM_GROUPS.associateBy { it.id }

/** Short summary of what the filter leaves out, for the UI (Danish). */
const val ANTI_INFLAM_EXCLUDED_DA =
    "Udeladt: rødt og forarbejdet kød, tilsat sukker, hvedemel, pasta og hvidt brød, friturestegt eller paneret mad, frøolier og raffinerede olier, " +
        "produkter med smag, salt eller overtræk, juice, sodavand, alkohol, syltet eller sukkersaltet fisk (inkl. gravad) og færdigretter. " +
        "Ost, smør, fløde og kartofler er ikke skadelige, bare ikke antiinflammatoriske, så de er også udeladt."

/** Short summary of what the filter leaves out, for the UI (English). */
const val ANTI_INFLAM_EXCLUDED_EN =
    "Left out: red & processed meat, added sugar, white flour, pasta & white bread, fried or breaded food, seed oils and refined oils, " +
        "flavoured, salted or coated products, juice, soft drinks, alcohol, pickled or sugar-cured fish (incl. gravad) and ready meals. " +
        "Cheese, butter, cream and potatoes aren't harmful, just not anti-inflammatory, so they're left out too."

// Veto words, checked against the product name and description.
private val VETO = listOf(
    // Red meat (any variant in a bundle is enough).
    "okse", "^svin", "svine", "gris", "kalv", "=lam", "lamme", "=and", "andebryst", "andelår", "vildsvin", "hjort", "=vildt", "^ged",
    // Processed meat and fish, cooking styles, ready food.
    "bacon", "skinke", "pølse", "salami", "chorizo", "serrano", "salchichon", "kabanossi", "bresaola", "pålæg", "postej", "pate$", "paté$",
    "sylte", "hamburgerryg", "flæsk", "medister", "frikadelle", "kødbolle", "nuggets", "burger", "kebab", "gyros", "shawarma", "cordon", "paner",
    "indbagt", "confit", "marineret", "marinerede", "marinade", "=rasp", "i sprød", "sprød dej", "sprødstegt", "bbq", "barbecue", "stegt",
    "friteret", "pommes", "fries", "chips", "røsti", "gratin", "tempura", "panko", "wellington", "hollandaise", "ovnbakke", "ovnklar", "ovnpose",
    "surimi", "krabbestænger", "teriyaki", "tikka", "tandoori", "sweet chili", "glasur", "glaser", "=soja", "sojasauce", "tamari", "citronpeber",
    "=asian", "gravad", "færdigkogt", "stuve", "stuvning", "^fyldt", "fyld$", "fyldning", "ristede løg", "sprøde løg", "crouton", "caesar", "cæsar",
    "guacamole", "tzatziki", "salsa", "agurk salat", "løg ristede", "løg sprøde", "snapper", "kaviar", "lumpfish", "stenbider",
    "ørredrogn", "lakserogn", "sous vide", "ratatouille", "bøffer", "strudel", "muffin", "sorbet", "=pure", "puré", "klemme", "armagnac", "toddy",
    "flødekartofler", "pulled", "pizza", "pinsa", "lasagne", "tærte", "tartelet", "snitter", "forårsruller", "sushi", "tapas", "fiskefars",
    "farsbrød", "rullesteg", "hakkebøf", "spyd", "bistronne", "spareribs", "julesild", "kryddersild", "=krydder", "karry", "sennep",
    "k salat", "kartof", "langkål", "=gryde", "gryderet", "grydesteg", "paprikagryde", "gule ærter", "eddike", "abrikoskerner",
    // Sugar, sweets and bakery.
    "sukker", "sukret", "sirup", "honning", "chokolade", "choko", "kakao", "karamel", "marcipan", "nougat", "slik$", "slikpose", "bolcher",
    "vingummi", "lakrids", "kiks", "småkager", "^kage", "kage$", "kager$", "cookies", "vafler", "flødebolle", "skum$", "=is", "flødeis", "pistacieis",
    "iskasse", "isbar", "ispraliner", "iskage", "iskaffe", "dessert", "fromage", "mousse", "tiramisu", "risalamande", "risengrød", "grød$",
    "marmelade", "syltetøj", "=gele", "sauce", "sovs", "nutella", "crunchies", "granola", "musli", "mysli", "cornflakes", "^fras", "havrefras",
    "cruesli", "morgenmad", "=bran", "=pops", "æbleskive", "pandekage", "pebernødder", "kanelsnegl", "kanelstjerne", "snurre", "vanilje",
    "julekage", "honningkage", "smoothie", "overtrukne", "overtræk", "sødet", "sødede", "sødemiddel", "mos$", "kompot", "chutney", "citronmåne",
    "kugler", "pastiller", "tyggegummi", "kinder", "påske", "=bar", "bars", "barer", "latte", "cappuccino", "=chai", "=lassi", "mangolassi",
    "kandis", "studentermix", "=sødt", "3 i 1", "3in1",
    // Refined grains and bread.
    "=mel", "kagemel", "tipo", "melblanding", "brødblanding", "bageblanding", "pasta", "spaghetti", "fusilli", "penne", "farfalle",
    "gnocchi", "fettuccine", "tagliatelle", "nudler", "nudel", "nuddel", "=ris", "grødris", "risret", "tortilla", "^pita", "fladbrød",
    "baguette", "croissant", "bolle", "boller", "rundstykke", "flute", "=dej", "pizzadej", "butterdej", "filodej", "toast", "majs",
    "crackers", "kiksebar", "panettone", "pandoro", "puffed", "=wrap", "wraps",
    // Fats, dairy fat and sauces.
    "smør", "margarine", "fløde", "=creme", "cremefine", "cremefyld", "fraiche", "dressing", "mayonnaise", "remoulade", "aioli", "ketchup", "pesto",
    "dip$", "bruschetta", "mælk$",
    "=ost", "hytteost", "flødeost", "smøreost", "skæreost", "skiveost", "salatost", "=feta", "mozzarella", "cheddar", "gouda",
    "parmesan", "danbo", "havarti", "=brie", "pecorino", "=grana", "ricotta", "mascarpone", "solsikkeolie", "=solsikke", "sojaolie", "majsolie", "palmeolie", "kokosfedt", "svinefedt", "andefedt",
    "pomace", "raffineret",
    // Drinks and alcohol.
    "juice", "saft$", "^most$", "æblemost", "sodavand", "=cola", "^cola", "coca", "pepsi", "fanta", "sprite", "faxe", "tuborg", "schweppes", "energy",
    "energidrik", "drik", "=iste", "ice tea", "=iced", "=kold", "cold brew", "shot", "øl$", "=vin", "gløgg", "likør", "=rom", "cider",
    // English descriptions.
    "honey", "glaze", "glazed", "sunflower", "breaded", "fried", "sweetened", "flavour", "flavor", "flavoured", "flavored", "caramel", "vanilla",
    "creamed", "=pie", "ready meal", "salted", "=sweet", "syrup", "=sugar",
    // Other processed products and supplements.
    "=protein", "high protein", "proteinbar", "proteindrik", "proteinpulver", "whey", "saltet", "saltede", "saltstænger", "=salt", "suppe", "færdigret", "dinner kit", "måltid", "tex mex", "taco",
    "sandwich", "snack", "jordnød", "peanut", "spanske mandler", "syltet", "syltede", "pickles", "asier", "herregårdsrødkål", "krydderi",
    "bouillon", "fond$", "kosttilskud", "tablet", "piller",
    // Non-food that can carry food words.
    "kattemad", "hundemad", "foder", "=kat", "=hund", "^hunde", "^katte", "whiskas", "felix", "sheba", "pedigree", "vildfugl", "fuglefrø",
    "shampoo", "sæbe", "tandpasta", "lotion", "hudpleje", "scrub", "maske", "opvask", "middel", "rengøring", "duft", "lys$",
    "^skål", "salatskål", "=filter", "filtre", "kaffefilter", "maskine", "kværn", "presser", "rivejern", "kugleske", "=ske", "porcelæn",
    "kande", "krus$", "kop$", "^holder", "kapselholder", "til løs te", "plante", "træ$", "=potte", "urtepotte", "frøpose", "frøbånd", "puslespil", "=bog",
)

// Dairy must say it is plain, and must not mention any flavour (every fruit and spice word counts as a flavour too).
private val DAIRY_PLAIN = listOf("naturel", "^græsk", "tyrkisk", "kefir", "=plain", "=ymer", "=a38")
private val DAIRY_VETO = listOf(
    "frugt", "stracciatella", "risifrutti", "yoggi", "actimel", "danonino", "light", "frozen", "frossen", "hasselnød", "kokos",
    "rabarber", "passion", "lemon", "hyldeblomst", "tropisk", "stykker", "curd", "drys", "smag", "nødder", "müsli", "protein",
)

// Words that would trip a veto but are fine ("sukkerærter" are snap peas, not sugar).
private val SAFE_REWRITES = listOf(
    "sukkerærter" to "snapærter",
    "søde kartofler" to "batat",
    "sød kartoffel" to "batat",
    "honningmelon" to "melon",
    "smørbønner" to "limabønner",
    "brune ris" to "brunris",
    "suppeurter" to "rodfrugt",
    "suppegrøntsager" to "grøntsager",
    "snack peber" to "minipeber",
    "snackpebre" to "minipeber",
    "snackpeber" to "minipeber",
    "snack tomat" to "minitomat",
    "snacktomat" to "minitomat",
    "snack gulerod" to "minigulerod",
    "snackgulerod" to "minigulerod",
    "snack gulerødder" to "minigulerødder",
    "snackgulerødder" to "minigulerødder",
    "snack agurk" to "miniagurk",
    "snackagurk" to "miniagurk",
    "spaghetti squash" to "squash",
    "squashnudler" to "squash",
    "tomatpure" to "tomatkoncentrat",
    "tunbøffer" to "tunsteak",
    "tunbøf" to "tunsteak",
    "med solsikke" to "med solsikkefrø",
    "uden tilsat sukker" to "",
    "uden sukker" to "",
    "uden tilsat salt" to "",
    "uden salt" to "",
    "uden vand" to "",
    "uden tilsat vand" to "",
    "ekstra jomfru" to "ekstrajomfru",
)

private enum class Kind { Exact, Suffix, Prefix, Contains, Phrase }
private data class Term(val kind: Kind, val term: String, val raw: String)

private fun compile(raw: String): Term {
    val t = raw.trim()
    return when {
        ' ' in t -> Term(Kind.Phrase, normalize(t), t)
        t.startsWith("^") && t.endsWith("$") -> Term(Kind.Exact, normalize(t.drop(1).dropLast(1)), t)
        t.startsWith("=") -> Term(Kind.Exact, normalize(t.drop(1)), t)
        t.startsWith("^") -> Term(Kind.Prefix, normalize(t.drop(1)), t)
        t.endsWith("$") -> Term(Kind.Suffix, normalize(t.dropLast(1)), t)
        else -> Term(Kind.Contains, normalize(t), t)
    }
}

private class Text(raw: String) {
    val text: String
    val words: List<String>

    init {
        var n = normalize(raw)
        for ((from, to) in SAFE_REWRITES) n = n.replace(normalize(from), to)
        text = " " + n.replace(Regex(" +"), " ").trim() + " "
        words = text.trim().split(' ').filter { it.isNotEmpty() }
    }

    fun has(t: Term): Boolean = when (t.kind) {
        Kind.Phrase -> text.contains(" ${t.term} ")
        Kind.Exact -> words.any { it == t.term }
        Kind.Prefix -> words.any { it.startsWith(t.term) }
        Kind.Suffix -> words.any { it.endsWith(t.term) }
        Kind.Contains -> words.any { it.contains(t.term) }
    }

    fun hasAny(terms: List<Term>) = terms.any(::has)
    fun firstOf(terms: List<Term>) = terms.firstOrNull(::has)
}

private val COMPILED_GROUPS: List<Pair<AntiInflamGroup, List<Term>>> = ANTI_INFLAM_GROUPS.map { g -> g to g.words.map(::compile) }
private val COMPILED_VETO = VETO.map(::compile)
private val COMPILED_DAIRY_PLAIN = DAIRY_PLAIN.map(::compile)
private val COMPILED_DAIRY_VETO = DAIRY_VETO.map(::compile)

/** Aisles that are never food (or never anti-inflammatory): skipped before any word matching. */
private val JARRED = Regex("\\d\\s*(ml|cl|l)\\b")

private val NEVER_ANTI_INFLAM_AISLES = setOf("home", "clothes", "tech", "toys", "flowers", "pets", "care", "household", "alcohol")

/** Jarred beetroot and red cabbage are pickled in sugar; fresh ones are sold by weight. */
private val JARRED_ROOTS = listOf("rødkål", "rødbede").map(::compile)

/** Extra vetoes that only make sense for one group. */
private val GROUP_VETO: Map<String, List<Term>> = mapOf(
    // Deli, ready-cooked, brined or seasoned poultry; plain raw cuts only.
    "poultry" to listOf(
        "skiver", "røget", "grill", "krydret", "krydder", "sticky", "=hot", "buffalo", "spicy", "peri", "piri", "mexic", "chili",
        "lemon", "herbs", "kogt", "kogte", "skåret", "lage", "tilsat vand", "fyld", "paprika", "hvidløg", "skalfri", "pasteuriseret",
    ),
    // Fish in seed oil or sweet tomato sauce.
    "fish" to listOf("i tomat", "i olie", "in oil", "krydder", "citron", "chili"),
    // Seed oil, jars, creamed or seasoned vegetables.
    "vegetables" to listOf("i olie", "=færdig", "fyldte", "soltørre"),
    // Canned/jarred fruit sits in syrup ("drænet vægt" = drained weight); dried fruit is usually sugared.
    "fruit" to listOf("drænet", "i halve", "=halve", "i skiver", "=dåse", "ringe", "lage", "=glas", "i glas", "vand$", "kokos"),
    // Only plain nuts and seeds.
    "nuts" to listOf(
        "salt", "tamari", "chili", "paprika", "wasabi", "kanel", "røge", "brændte", "honey", "rosin", "tørret", "tørrede", "frugt",
        "studenter", "party", "fugle", "smag", "ristede",
    ),
    "legumes" to listOf("i tomat", "wasabi", "salt", "chili", "paprika", "krydret", "ristede", "tørristede", "jalap", "soltørre", "topping"),
    // Plain whole grains, not flavoured oats or sweet bread.
    "grains" to listOf("frugt", "rosin", "smag", "instant", "overnight", "færdigkogt", "express", "mikro", "=lyst", "=hvede", "med hvede"),
    "drinks" to listOf("vanill", "hazel", "hasselnød", "irish", "smag", "aroma", "karamel", "kokos"),
    "olive" to listOf("blanding", "aroma", "trøffel", "med smag"),
    "spices" to listOf("kapsler", "kapsel", "shot"),
).mapValues { (_, v) -> v.map(::compile) }

/** Dried fruit is usually sugared; these four are reliably sold unsweetened. */
private val DRIED_OK = listOf("figner", "dadler", "svesker", "abrikos", "blommer", "frysetørre").map(::compile)
private val DRIED = listOf("tørre").map(::compile)
private val JARS = listOf("=glas", "i glas", "lage").map(::compile)
private val FERMENTED = listOf("surkål", "kimchi").map(::compile)

/** Extra virgin olive oil, plain olives, or cold-pressed rapeseed oil. */
private val GOOD_OIL = listOf("jomfru", "=oliven", "koldpresset").map(::compile)

/** A flavour word in yoghurt: any fruit or spice term (built from the groups themselves). */
private val FLAVOUR_WORDS: List<Term> by lazy {
    ANTI_INFLAM_GROUPS.filter { it.id == "fruit" || it.id == "spices" }.flatMap { it.words }.map(::compile)
}

/** Seed and flavoured oils ("hvidløgsolie") are out; only these oils are fine. */
private val OK_OILS = setOf("olivenolie", "jomfruolivenolie", "ekstrajomfruolivenolie", "rapsolie", "olie")

private val SKYR_PLAIN = listOf("naturel", "=plain").map(::compile)

/** Herring is almost always sold pickled in sugar brine; only smoked or fresh herring counts. */
private val HERRING_OK = listOf("røget", "røgede", "fersk", "ferske", "bornholmer", "bornholmske").map(::compile)

private val GREEN_SALADS = setOf("icebergsalat", "hjertesalat", "romainesalat", "bladsalat", "babysalat", "feldsalat", "rucolasalat", "frisesalat", "salat")
private val WHOLEGRAIN_BREAD = listOf("rug", "fuldkorn")
private val EDIBLE_SEEDS = setOf("frø", "chiafrø", "hørfrø", "sesamfrø", "hampfrø", "solsikkefrø", "græskarfrø", "birkesfrø", "fennikelfrø", "korianderfrø")

/** Compound words that can't be caught with a single rule. */
private fun compoundVeto(words: List<String>): Boolean = words.any { w ->
    (w.endsWith("salat") && w !in GREEN_SALADS) ||                         // kyllingesalat, tunsalat, kartoffelsalat …
        ("brød" in w && WHOLEGRAIN_BREAD.none { it in w }) ||             // white, pita, garlic, protein bread
        (w.endsWith("frø") && w !in EDIBLE_SEEDS) ||                       // garden seed packets (tomatfrø)
        (w.endsWith("olie") && w !in OK_OILS) ||                           // hvidløgsolie, chiliolie, trøffelolie
        (w.length >= 5 && w.endsWith("is") && !w.endsWith("ris") && !w.endsWith("anis") && w != "gratis") // kaffeis, melonis, ferskenis
}

/**
 * The anti-inflammatory group an offer belongs to, or null when it isn't clearly anti-inflammatory.
 * [aisle] is the offer's aisle id (see [classifyAisle]).
 */
fun antiInflammatoryGroup(productName: String?, description: String?, aisle: String?): AntiInflamGroup? {
    if (productName.isNullOrBlank()) return null
    if (aisle != null && aisle in NEVER_ANTI_INFLAM_AISLES) return null

    val name = Text(productName)
    val full = Text("$productName ${description.orEmpty()}")
    if (full.hasAny(COMPILED_VETO) || compoundVeto(full.words)) return null

    // Brand-only names ("NAUTICA") keep the product in the description.
    val letters = productName.filter { it.isLetter() }
    val brandOnly = letters.isNotEmpty() && letters == letters.uppercase()
    val subject = if (brandOnly) full else name

    for ((group, terms) in COMPILED_GROUPS) {
        if (!subject.hasAny(terms)) continue
        if (GROUP_VETO[group.id]?.let(full::hasAny) == true) return null
        when (group.id) {
            "dairy" -> {
                if (!full.hasAny(COMPILED_DAIRY_PLAIN) || full.hasAny(COMPILED_DAIRY_VETO) || full.hasAny(FLAVOUR_WORDS)) return null
                // Skyr ranges come in vanilla too; only skyr that says it is plain.
                if (full.words.any { "skyr" in it } && !full.hasAny(SKYR_PLAIN)) return null
            }
            "vegetables" -> {
                if (name.hasAny(JARRED_ROOTS) && JARRED.containsMatchIn(full.text)) return null
                // Jarred vegetables sit in sweet brine, except fermented ones (sauerkraut, kimchi).
                if (full.hasAny(JARS) && !full.hasAny(FERMENTED)) return null
            }
            "fish" -> if (full.words.any { "sild" in it } && !full.hasAny(HERRING_OK)) return null
            "fruit" -> if (full.hasAny(DRIED) && !full.hasAny(DRIED_OK)) return null
            "poultry" -> {
                // Seasoned or flavoured poultry; frozen "schnitzel" is usually breaded.
                if (full.hasAny(FLAVOUR_WORDS)) return null
                if (full.words.any { "schnitzel" in it } && full.words.any { "frost" in it }) return null
            }
            "olive" -> if (!full.hasAny(GOOD_OIL)) return null
        }
        return group
    }
    return null
}

/** Why an offer was rejected by the veto list (for tests and tuning); null when no veto word matched. */
internal fun antiInflammatoryVeto(productName: String, description: String? = null): String? {
    val full = Text("$productName ${description.orEmpty()}")
    full.firstOf(COMPILED_VETO)?.let { return it.raw }
    return full.words.firstOrNull { compoundVeto(listOf(it)) }?.let { "compound:$it" }
}

fun Offer.antiInflammatoryGroup(aisle: String? = aisle()): AntiInflamGroup? = antiInflammatoryGroup(productName, description, aisle)

fun Offer.isAntiInflammatory(): Boolean = antiInflammatoryGroup() != null

package dk.pantrynanny.app.domain.offers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test

/** Real catalogue names (Nov 2026) plus known traps. A wrong "yes" is the bug to guard against. */
class AntiInflammatoryTest {
    private fun group(name: String, desc: String? = null, aisle: String? = classifyAisle(name)) =
        antiInflammatoryGroup(name, desc, aisle)?.id

    private fun yes(expected: String, name: String, desc: String? = null) =
        assertEquals("$name | $desc", expected, group(name, desc))

    private fun no(name: String, desc: String? = null) =
        assertNull("$name | $desc should be out (veto: ${antiInflammatoryVeto(name, desc)})", group(name, desc))

    @Test fun acceptsWholeFoods() {
        yes("fish", "HAVBLÅ Laksefileter med skind", "225 g. Pr. kg 195,33")
        yes("fish", "Skagenfood koldrøget- eller økologisk koldrøget laks", "130 g. Filet royal, long sliced eller koldrøget laks.")
        yes("fish", "OCEAN SEA Laksefileter med skind", "4 x 125 g.")
        yes("fish", "Kulmulefilet")
        yes("fish", "REMA 1000 Rogn, kippers eller tun", "200 g/130-140 g drænet vægt")
        yes("fish", "THORFISK Torskefileter")
        yes("poultry", "MADVÆRKET Kyllingebrystfilet", "Uden vand. 650 g / pk.")
        yes("poultry", "Kalkunschnitzler eller kalkunoverlår")
        yes("poultry", "ØGO økologiske æg", "10 stk. Str. M/L.")
        yes("poultry", "Rokkedahl Fritgående hel kylling", "Grydeklar")
        yes("dairy", "Athena græsk yoghurt", "1 kg. 0%, 2% eller 10%.")
        yes("dairy", "MADVÆRKET Skyr naturel", "1000 g / stk.")
        yes("dairy", "Arla Cultura Kefir", "Laktosefri 1 liter. Med levende mælkesyrebakterier")
        yes("drinks", "BELLAROM Rosso kaffebønner")
        yes("drinks", "CAFÈ EMILIA Classic kaffe")
        yes("drinks", "Pickwick Te")
        yes("olive", "PRIMADONNA Spansk ekstra jomfruolivenolie")
        yes("olive", "Rapsolie", "Koldpresset 500 ml")
        yes("poultry", "Skrabeæg", "10 stk")
        yes("nuts", "Valnøddekerner")
        yes("nuts", "Mandelflager", "100 g")
        yes("grains", "Rugbrød med solsikke", "1 kg")
        yes("vegetables", "Surkål", "Glas 500 g")
        yes("vegetables", "Squashnudler")
        yes("vegetables", "Passata", "700 g")
        yes("fruit", "Tørrede figner")
        yes("fruit", "Vandmelon")
        yes("olive", "Alexos eller Antos oliven")
        yes("nuts", "REMA 1000 Kerner eller frø", "Økologisk 150-400 g")
        yes("legumes", "ØGO økologiske sorte bønner")
        yes("legumes", "REMA 1000 Hummus", "Økologisk")
        yes("legumes", "FRESHONA Edamame eller grønne bønner", "Dybfrost")
        yes("grains", "MADVÆRKET Grov- eller finvalsede havregryn")
        yes("grains", "MADVÆRKET Solsikkerugbrød")
        yes("grains", "VALSEMØLLEN Fuldkornshvedemel")
        yes("vegetables", "Dansk spidskål", "Pr. stk. Danmark.")
        yes("vegetables", "FRESHONA Helbladet spinat", "Dybfrost 450 g.")
        yes("vegetables", "Økologiske danske rødbeder", "Klasse 1. 1 kg.")
        yes("vegetables", "Mutti tomater", "400 g. Polpa hakkede eller Pelati flåede tomater.")
        yes("vegetables", "Søde kartofler")
        yes("vegetables", "Snackpeber")
        yes("fruit", "Granatæble", "Pr. stk. Udenlandsk.")
        yes("fruit", "Hindbær", "Sprøde og søde. Månedens tilbud")
        yes("fruit", "Salling Princip medjoul dadler")
        yes("fruit", "Honningmelon")
        yes("spices", "Aruna stødt kanel")
    }

    /** "snack" (veto) and "cola" inside "rucola" used to throw out plain veg. */
    @Test fun acceptsSnackVegAndRucola() {
        yes("vegetables", "Snacktomater", "250 g")
        yes("vegetables", "Snack tomater", "250 g")
        yes("vegetables", "Snacktomat", "250 g")
        yes("vegetables", "Snackpeber", "200 g")
        yes("vegetables", "Snackagurk")
        yes("vegetables", "Snackgulerødder", "400 g")
        yes("vegetables", "Rucola", "65 g")
        yes("vegetables", "Rucolasalat", "65 g")
        yes("vegetables", "Salatmix", "175 g")
        assertEquals("produce", classifyAisle("Rucola"))
        assertEquals("produce", classifyAisle("Snackpeber"))
        // Real soft drinks stay out.
        no("Coca Cola", "1,5 l")
        no("Cola Zero", "0,5 l")
        assertEquals("drinks", classifyAisle("Coca Cola"))
    }

    @Test fun nonFoodAislesAreNotFood() {
        assertTrue(isNonFoodAisle("household"))
        assertTrue(isNonFoodAisle("pets"))
        assertFalse(isNonFoodAisle("produce"))
        assertFalse(isNonFoodAisle("drinks"))
        assertFalse(isNonFoodAisle("alcohol"))
        assertFalse(isNonFoodAisle(null))
    }

    @Test fun rejectsProcessedAndRedMeat() {
        no("DANISH CROWN Hakket oksekød med 35 % grøntsager")
        no("REMA 1000 Hakket dansk oksekød med grønt, grise- og kalvekød, kyllingekød eller Frilandsgris skinkekød 4-7%")
        no("MADVÆRKET/BUTCHER'S Hakket kalkun- eller grisekød")
        no("PÅLÆGSSLAGTEREN Kyllingebryst", "120 g.")
        no("Kalkunbryst i skiver")
        no("ØGO økologisk friland kyllinge leverpostej eller leverpostej")
        no("CHEF SELECT Kyllingevinger, -nuggets, -burger eller -schnitzel")
        no("MADVÆRKET Kyllingebrystfilet eller -lårmix", "Med BBQ.")
        no("ROSE Stegte kyllingestrimler")
        no("BRAEMOOR High Protein kyllingespyd")
        no("Cordon bleu af kalkun")
        no("BUTCHER'S Kalkunrullesteg")
        no("Kyllingesalat")
        no("PÅLÆGS-SLAGTEREN", "Bacon i skiver")
        no("Confit de Canard")
        no("Salling Princip andebryst")
    }

    @Test fun rejectsTrickyFish() {
        no("Glyngøre sild", "Marinerede, æble-karry-timian eller julesild")
        no("Fiskemandens Sild eller stegte sild")
        no("Lykkeberg sild")
        no("Panerede fiskefileter eller grønlandske rejer")
        no("RAHBEK Indbagt laks med spinat eller rejer med asparges")
        no("Fiskemandens Fiskefrikadeller")
        no("REMA 1000 Fiskefars")
        no("NIXE Tun i solsikkeolie")
        no("Amanda Fiskefilet, pulled laks, varmrøget makrel eller alaskasej")
        no("Makrel i tomat")
        no("Tunsalat")
        no("REMA 1000 Laksefileter, danske rødspættefileter eller mørksejfilet", "225 g\nMørksej med nudler, forårsløg, broccoli og sød chilisauce")
        no("Sushi- eller tapassnacks")
    }

    @Test fun rejectsFlavouredOrUnclearDairy() {
        no("CULTURA Kefir", "Naturel, vanilje eller blåbær. 1 l.")
        no("MADVÆRKET Skyr naturel eller vanilje")
        no("MADVÆRKET Skyr", "1000 g.")
        no("Risifrutti eller Yoggi")
        no("Danone Actimel eller Danonino yoghurt")
        no("Græsk yoghurt med honning")
        no("MILBONA High Protein")
        no("Yoggi Yoghurt", "1 kg")
        no("MAMMEN Hytteost", "1,5 % fedt.")
        no("Hytteost med ananas")
        no("LURPAK Smør eller smørbar")
        no("Arla mælk", "Laktosefri")
    }

    @Test fun rejectsSugarRefinedAndFried() {
        no("ALESTO Bananchips")
        no("ALESTO Jordnødder, nøddemix eller spanske mandler")
        no("FAVORINA Overtrukne mandler")
        no("FIN CARRÉ Mørk chokolade")
        no("Daddelpasta, svesker eller figner med mel")
        no("Koko chokoladeovertrukket frugt")
        no("CROWNFIELD Mysli", "Med frugt eller frugt og nødder.")
        no("Kramer's Granola")
        no("Havrefras")
        no("MADVÆRKET Fuldkornskrydderboller")
        no("Kohberg Proteinbrød")
        no("Schulstad Det Gode brød")
        no("Valnøddestykke")
        no("BEAUVAIS Herregårdsrødkål")
        no("FRESHONA Rødkål eller rødbeder i skiver", "720 ml.")
        no("FRESHONA Søde majs")
        no("Lammefjordskartofler")
        no("HARVEST BASKET Pommes frites")
        no("Ollineo solsikke- eller rapsolie")
        no("Løgismose pesto, hummus, aioli eller haydari")
        no("REMA 1000 suppe, Cucina fettuccine, tomatsauce eller passata")
        no("Santa Maria Krydderi")
        no("FAVORINA Kanelstjerner")
        no("Citronmåne")
        no("Ananas i skiver", "560 g / 340 g drænet vægt")
        no("Ørbæk Æblemost")
        no("Rynkeby Saft eller drik")
        no("God Morgen juice")
        no("Kinder æg")
        no("Iskaffe")
    }

    /** Findings from the independent audit (Nov 2026): each of these used to slip through. */
    @Test fun rejectsAuditFindings() {
        // Live catalogue.
        no("REMA 1000 Tun i olie eller vand", "435 g/306 g drænet vægt")
        no("Olivenolie", "500 ml. Pr. l 118,00")
        no("CHEASY/PUCK Skyr eller græsk-inspireret yoghurt", "0,2-10 % fedt. 1 kg.")
        no("NAUTICA Røget, gravad eller varmrøget laks")
        no("EN BID AF DANMARK/ NAUTICA", "Dansk røget, varmrøget eller gravad ørred")
        no("MADVÆRKET Schwarzbrød")
        no("Valnøddestykke")
        // Substring traps.
        no("Soltørrede tomater", "i olie")
        no("Tørrede tranebær", "sødede")
        no("Kaffeis"); no("Melonis"); no("Æblegrød"); no("Pæresaft"); no("Bananskum"); no("Rodfrugtmos")
        no("Svampepaté"); no("Hvidløgsdip"); no("Spinatwraps"); no("Grøntsagsfond"); no("Kaffefiltre"); no("Hvidløgsolie")
        no("Rosmarin kartofler", "Frost")
        // Seasoned, glazed, brined, cooked.
        no("Laks", "Sweet chili"); no("Laks teriyaki"); no("Laksefilet", "med glasur"); no("Tempura rejer"); no("Laks Wellington", "Frost")
        no("Krabbestænger", "Surimi"); no("Tun", "in sunflower oil"); no("Laksefilet", "med krydderurter 250 g"); no("Ansjosfileter", "Glyngøre 125 g")
        no("Kyllingevinger", "Sticky"); no("Kyllingelår", "Peri peri"); no("Kyllinge shawarma"); no("Kalkunbryststeg", "Ovnklar med fyld")
        no("Kyllingestrimler", "Færdigstegte"); no("Kyllingebrystfilet i lage", "Frost"); no("Kyllingebryst", "med citron og timian")
        no("Kyllingeschnitzel", "Frost 400 g"); no("Æg", "Skalfri pasteuriseret")
        // Flavoured dairy, drinks, nuts, grains.
        no("Yoghurt naturel", "Banan"); no("Græsk yoghurt", "med appelsin"); no("Kefir", "Hyldeblomst"); no("Ymer med ymerdrys"); no("Skyr naturel", "Proteinskyr")
        no("Kaffekapsler vanille"); no("Kaffe instant", "3 i 1"); no("Te", "Lipton Ice Tea"); no("Kaffekop")
        no("Mandler", "Tamari"); no("Cashewnødder", "med salt"); no("Nøddemix", "med rosiner"); no("Frø til vildfugle", "5 kg")
        no("Hvide bønner", "i tomat"); no("Edamame", "med havsalt"); no("Hummus", "Jalapeño")
        no("Havregryn med kakao"); no("Havregryn", "Instant med æble og kanel"); no("Quinoa", "Express mikro"); no("Rugbrød", "Lyst rugbrød med hvede")
        // Vegetables and fruit in jars, creamed, fried, sugared.
        no("Rødbeder", "Glas 570 g"); no("Spinat", "Stuvet"); no("Løg", "Ristede"); no("Gulerødder", "Glaserede"); no("Sød kartoffel fries", "Frost")
        no("Avocado", "Guacamole"); no("Agurk", "Salat"); no("Tomatsalsa")
        no("Æblestrudel"); no("Blåbærmuffins"); no("Mangosorbet"); no("Mango", "tørret"); no("Pære", "i lage"); no("Citronvand"); no("Abrikoskerner", "bitre")
        // Non-food and supplements.
        no("Citron opvaskemiddel"); no("Gurkemeje tabletter"); no("Ingefær kapsler"); no("Hvidløgspresser"); no("Laks", "Puslespil")
    }

    @Test fun rejectsNonFood() {
        no("Mixgran i bundt")
        no("Tomatfrø")
        no("Salatskål")
        no("Kattemad med laks")
        no("Whiskas kylling")
        no("Shampoo ingefær & citron")
        assertNull(antiInflammatoryGroup("Citron duftlys", null, "home"))
    }
}

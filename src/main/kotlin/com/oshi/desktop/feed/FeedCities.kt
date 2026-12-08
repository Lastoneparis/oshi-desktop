package com.oshi.desktop.feed

import java.text.Normalizer
import java.util.Locale

/**
 * __FEED_V2_2026_12_08__ §B.5 "Choose a city", offline. A computer has no GPS (PARITY row 0.19) and a
 * geocoding service would learn where the person is — so the city is matched against this small
 * built-in list (city centres, ~0.01° precision, which is far finer than the 50 km rule needs), or
 * the person pastes coordinates. Nothing is looked up on the network.
 */
object FeedCities {
    data class City(val name: String, val country: String, val lat: Double, val lon: Double) {
        val label: String get() = "$name, $country"
    }

    private val RAW = """
        Lausanne|CH|46.52|6.63;Geneva|CH|46.20|6.15;Zurich|CH|47.37|8.54;Bern|CH|46.95|7.45;Basel|CH|47.56|7.59;Lugano|CH|46.00|8.95;
        Lucerne|CH|47.05|8.31;Fribourg|CH|46.80|7.15;Neuchatel|CH|46.99|6.93;Sion|CH|46.23|7.36;St. Gallen|CH|47.42|9.37;Winterthur|CH|47.50|8.72;
        Paris|FR|48.86|2.35;Lyon|FR|45.76|4.84;Marseille|FR|43.30|5.37;Toulouse|FR|43.60|1.44;Nice|FR|43.70|7.27;Bordeaux|FR|44.84|-0.58;
        Lille|FR|50.63|3.06;Nantes|FR|47.22|-1.55;Strasbourg|FR|48.57|7.75;Montpellier|FR|43.61|3.88;Rennes|FR|48.11|-1.68;Grenoble|FR|45.19|5.72;Annecy|FR|45.90|6.13;
        London|GB|51.51|-0.13;Manchester|GB|53.48|-2.24;Birmingham|GB|52.49|-1.89;Edinburgh|GB|55.95|-3.19;Glasgow|GB|55.86|-4.25;Bristol|GB|51.45|-2.59;Dublin|IE|53.35|-6.26;
        Berlin|DE|52.52|13.40;Hamburg|DE|53.55|9.99;Munich|DE|48.14|11.58;Cologne|DE|50.94|6.96;Frankfurt|DE|50.11|8.68;Stuttgart|DE|48.78|9.18;Dusseldorf|DE|51.23|6.78;Leipzig|DE|51.34|12.37;
        Vienna|AT|48.21|16.37;Graz|AT|47.07|15.44;Salzburg|AT|47.80|13.04;Innsbruck|AT|47.27|11.40;
        Amsterdam|NL|52.37|4.90;Rotterdam|NL|51.92|4.48;The Hague|NL|52.08|4.30;Utrecht|NL|52.09|5.12;Brussels|BE|50.85|4.35;Antwerp|BE|51.22|4.40;Ghent|BE|51.05|3.72;Luxembourg|LU|49.61|6.13;
        Madrid|ES|40.42|-3.70;Barcelona|ES|41.39|2.17;Valencia|ES|39.47|-0.38;Seville|ES|37.39|-5.98;Malaga|ES|36.72|-4.42;Bilbao|ES|43.26|-2.93;
        Lisbon|PT|38.72|-9.14;Porto|PT|41.15|-8.61;Rome|IT|41.90|12.50;Milan|IT|45.46|9.19;Naples|IT|40.85|14.27;Turin|IT|45.07|7.69;Florence|IT|43.77|11.26;Bologna|IT|44.49|11.34;Venice|IT|45.44|12.32;
        Copenhagen|DK|55.68|12.57;Aarhus|DK|56.16|10.20;Stockholm|SE|59.33|18.07;Gothenburg|SE|57.71|11.97;Malmo|SE|55.60|13.00;Oslo|NO|59.91|10.75;Bergen|NO|60.39|5.32;Helsinki|FI|60.17|24.94;Tampere|FI|61.50|23.76;Reykjavik|IS|64.15|-21.94;
        Warsaw|PL|52.23|21.01;Krakow|PL|50.06|19.94;Wroclaw|PL|51.11|17.03;Gdansk|PL|54.35|18.65;Prague|CZ|50.08|14.44;Brno|CZ|49.20|16.61;Bratislava|SK|48.15|17.11;Budapest|HU|47.50|19.04;
        Bucharest|RO|44.43|26.10;Cluj-Napoca|RO|46.77|23.59;Sofia|BG|42.70|23.32;Belgrade|RS|44.79|20.45;Zagreb|HR|45.81|15.98;Ljubljana|SI|46.06|14.51;Athens|GR|37.98|23.73;Thessaloniki|GR|40.64|22.94;
        Kyiv|UA|50.45|30.52;Lviv|UA|49.84|24.03;Odesa|UA|46.48|30.72;Kharkiv|UA|49.99|36.23;Chisinau|MD|47.01|28.86;Vilnius|LT|54.69|25.28;Riga|LV|56.95|24.11;Tallinn|EE|59.44|24.75;
        Moscow|RU|55.76|37.62;Saint Petersburg|RU|59.93|30.34;Istanbul|TR|41.01|28.98;Ankara|TR|39.93|32.86;Izmir|TR|38.42|27.14;Tbilisi|GE|41.72|44.79;Yerevan|AM|40.18|44.51;
        Tel Aviv|IL|32.09|34.78;Jerusalem|IL|31.77|35.21;Beirut|LB|33.89|35.50;Amman|JO|31.95|35.93;Cairo|EG|30.04|31.24;Alexandria|EG|31.20|29.92;Riyadh|SA|24.71|46.68;Jeddah|SA|21.49|39.19;
        Dubai|AE|25.20|55.27;Abu Dhabi|AE|24.45|54.38;Doha|QA|25.29|51.53;Tehran|IR|35.69|51.39;Karachi|PK|24.86|67.01;Lahore|PK|31.55|74.34;Islamabad|PK|33.68|73.05;
        Casablanca|MA|33.57|-7.59;Rabat|MA|34.02|-6.84;Marrakesh|MA|31.63|-7.99;Tunis|TN|36.81|10.18;Algiers|DZ|36.75|3.06;Dakar|SN|14.72|-17.47;Lagos|NG|6.52|3.38;Abuja|NG|9.08|7.40;
        Accra|GH|5.60|-0.19;Nairobi|KE|-1.29|36.82;Addis Ababa|ET|9.03|38.74;Kampala|UG|0.35|32.58;Kinshasa|CD|-4.44|15.27;Johannesburg|ZA|-26.20|28.05;Cape Town|ZA|-33.92|18.42;Durban|ZA|-29.86|31.02;
        New Delhi|IN|28.61|77.21;Mumbai|IN|19.08|72.88;Bangalore|IN|12.97|77.59;Chennai|IN|13.08|80.27;Kolkata|IN|22.57|88.36;Hyderabad|IN|17.39|78.49;Dhaka|BD|23.81|90.41;Kathmandu|NP|27.72|85.32;Colombo|LK|6.93|79.86;
        Bangkok|TH|13.76|100.50;Chiang Mai|TH|18.79|98.99;Hanoi|VN|21.03|105.85;Ho Chi Minh City|VN|10.82|106.63;Kuala Lumpur|MY|3.14|101.69;Singapore|SG|1.35|103.82;Jakarta|ID|-6.21|106.85;Bali|ID|-8.65|115.22;Manila|PH|14.60|120.98;
        Tokyo|JP|35.68|139.69;Osaka|JP|34.69|135.50;Kyoto|JP|35.01|135.77;Sapporo|JP|43.06|141.35;Fukuoka|JP|33.59|130.40;Seoul|KR|37.57|126.98;Busan|KR|35.18|129.08;
        Beijing|CN|39.90|116.41;Shanghai|CN|31.23|121.47;Shenzhen|CN|22.54|114.06;Guangzhou|CN|23.13|113.26;Chengdu|CN|30.57|104.07;Hong Kong|HK|22.32|114.17;Taipei|TW|25.03|121.57;
        Sydney|AU|-33.87|151.21;Melbourne|AU|-37.81|144.96;Brisbane|AU|-27.47|153.03;Perth|AU|-31.95|115.86;Adelaide|AU|-34.93|138.60;Auckland|NZ|-36.85|174.76;Wellington|NZ|-41.29|174.78;
        New York|US|40.71|-74.01;Los Angeles|US|34.05|-118.24;Chicago|US|41.88|-87.63;Houston|US|29.76|-95.37;Phoenix|US|33.45|-112.07;Philadelphia|US|39.95|-75.17;San Francisco|US|37.77|-122.42;
        Seattle|US|47.61|-122.33;Boston|US|42.36|-71.06;Washington|US|38.91|-77.04;Miami|US|25.76|-80.19;Atlanta|US|33.75|-84.39;Denver|US|39.74|-104.99;Austin|US|30.27|-97.74;Dallas|US|32.78|-96.80;
        San Diego|US|32.72|-117.16;Portland|US|45.52|-122.68;Las Vegas|US|36.17|-115.14;Minneapolis|US|44.98|-93.27;Detroit|US|42.33|-83.05;
        Toronto|CA|43.65|-79.38;Montreal|CA|45.50|-73.57;Vancouver|CA|49.28|-123.12;Calgary|CA|51.05|-114.07;Ottawa|CA|45.42|-75.70;Quebec City|CA|46.81|-71.21;
        Mexico City|MX|19.43|-99.13;Guadalajara|MX|20.66|-103.35;Monterrey|MX|25.69|-100.32;Havana|CU|23.11|-82.37;Bogota|CO|4.71|-74.07;Medellin|CO|6.24|-75.58;Lima|PE|-12.05|-77.04;
        Quito|EC|-0.18|-78.47;Caracas|VE|10.48|-66.90;Santiago|CL|-33.45|-70.67;Buenos Aires|AR|-34.60|-58.38;Cordoba|AR|-31.42|-64.18;Montevideo|UY|-34.90|-56.16;
        Sao Paulo|BR|-23.55|-46.63;Rio de Janeiro|BR|-22.91|-43.17;Brasilia|BR|-15.79|-47.88;Belo Horizonte|BR|-19.92|-43.94;Porto Alegre|BR|-30.03|-51.23;Recife|BR|-8.05|-34.88
    """.trimIndent()

    val ALL: List<City> by lazy {
        RAW.replace("\n", "").split(';').mapNotNull { e ->
            val p = e.trim().split('|')
            if (p.size != 4) null else City(p[0], p[1], p[2].toDouble(), p[3].toDouble())
        }
    }

    private fun fold(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), " ").trim()

    /** Cities whose name starts with (then contains) what was typed, accent- and case-insensitive. */
    fun search(query: String, limit: Int = 6): List<City> {
        val q = fold(query)
        if (q.length < 2) return emptyList()
        val starts = ALL.filter { fold(it.name).startsWith(q) }
        val contains = ALL.filter { it !in starts && fold(it.name).contains(q) }
        return (starts + contains).take(limit)
    }
}

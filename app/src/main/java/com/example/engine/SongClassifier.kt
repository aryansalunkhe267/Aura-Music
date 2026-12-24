package com.example.engine

import com.example.data.SongEntity
import java.util.concurrent.ConcurrentHashMap

/**
 * The single source of truth for "which language is this song" and "is it devotional".
 *
 * Everything in the app (library tabs, auto playlists, queue matching, stored language tag)
 * uses this one classifier, so a song can no longer be Hindi in one place and Punjabi in another.
 *
 * Language and devotional are separate questions:
 *  - Language is decided by weighted evidence: script (Gurmukhi/Devanagari), the ARTIST name,
 *    the genre tag, and a few distinctive words. Common shared words ("yaar", "dil", "geet")
 *    and record labels (T-Series, Speed Records) are NOT evidence.
 *  - Devotional songs are flagged separately and are kept out of the language lists.
 */
object SongClassifier {

    enum class Language { PUNJABI, HINDI, MARATHI, OTHER }

    data class Result(val language: Language, val isDevotional: Boolean)

    fun classify(song: SongEntity): Result =
        classify(song.title, song.artist, song.album, song.genre ?: "", song.dataPath ?: song.localPath)

    private val cache = ConcurrentHashMap<String, Result>()

    fun classify(
        title: String,
        artist: String,
        album: String = "",
        genre: String = "",
        path: String? = null
    ): Result {
        val key = "$title\u0000$artist\u0000$album\u0000$genre\u0000${path ?: ""}"
        cache[key]?.let { return it }
        val result = compute(title, artist, album, genre, path ?: "")
        if (cache.size > 20000) cache.clear()
        cache[key] = result
        return result
    }

    // ---------------------------------------------------------------- helpers

    private fun phrases(list: List<String>): Regex =
        Regex(
            "(?<![a-z0-9])(?:" + list.joinToString("|") { Regex.escape(it) } + ")(?![a-z0-9])"
        )

    private fun countDistinct(regex: Regex, text: String): Int =
        regex.findAll(text).map { it.value }.toSet().size

    // ---------------------------------------------------------------- artists

    private val PUNJABI_ARTISTS = phrases(
        listOf(
            "sidhu moose wala", "sidhu moosewala", "sidhu", "karan aujla", "diljit dosanjh", "diljit",
            "bilal saeed", "dr zeus", "amrit maan", "babbu maan", "sharry mann", "sharry maan",
            "garry sandhu", "ap dhillon", "jordan sandhu", "parmish verma", "jasmine sandlas",
            "sunanda sharma", "shubh", "mankirt aulakh", "hardy sandhu", "harrdy sandhu", "gurdas maan",
            "jassie gill", "jassi gill", "ammy virk", "tarsem jassar", "kulwinder billa", "nimrat khaira",
            "bohemia", "sukhe", "sukh-e", "jazzy b", "gippy grewal", "prophec", "maninder buttar",
            "maninder butter", "jaani", "amrinder gill", "ranjit bawa", "kaka", "jass manak", "guri",
            "navaan sandhu", "arjan dhillon", "satinder sartaaj", "nirvair pannu", "ikky", "talwiinder",
            "hans raj hans", "surjit bindrakhia", "kuldeep manak", "lehmber hussainpuri", "jenny johal",
            "bunty bains", "gagan kokri", "gurnam bhullar", "r nait", "sultaan", "deep jandu",
            "surinder shinda", "sukshinder shinda", "ninja", "himmat sandhu", "karan randhawa", "navv inder",
            "jass bajwa", "gur sidhu", "veet baljit", "inderpal moga", "dilpreet dhillon", "sabba",
            "sabat batin", "mickey singh", "babbal rai", "harf cheema", "mani longia", "shipra goyal", "sabi bhinder", "bhinder", "cheema y", "gur sidhu", "avvy sra", "nseeb", "jassa dhillon", "gulab sidhu", "kaka", "sukh e", "jaani"
        )
    )

    private val HINDI_ARTISTS = phrases(
        listOf(
            "arijit singh", "neha kakkar", "atif aslam", "shreya ghoshal", "kishore kumar",
            "lata mangeshkar", "asha bhosle", "mohammed rafi", "mohd rafi", "mohd. rafi", "mukesh",
            "kumar sanu", "udit narayan", "alka yagnik", "sonu nigam", "kk", "krishnakumar kunnath",
            "pritam", "vishal-shekhar", "vishal shekhar", "sajid-wajid", "sajid wajid", "mohit chauhan",
            "armaan malik", "jubin nautiyal", "shankar mahadevan", "ar rahman", "a r rahman", "a.r. rahman",
            "sunidhi chauhan", "darshan raval", "sachin-jigar", "mithoon", "shankar-ehsaan-loy",
            "amit trivedi", "himesh reshammiya", "sukhwinder singh", "rahat fateh ali khan", "javed ali",
            "kailash kher", "papon", "palak muchhal", "tulsi kumar", "payal dev", "stebin ben",
            "dhvani bhanushali", "vishal mishra", "jonita gandhi", "shaan", "sadhana sargam",
            "kavita krishnamurthy", "abhijeet", "anu malik", "bappi lahiri", "hariharan", "monali thakur",
            "ankit tiwari", "tony kakkar", "guru randhawa", "anuradha paudwal", "jagjit singh", "pankaj udhas",
            "ghulam ali", "mehdi hassan", "nusrat fateh ali khan", "abida parveen", "benny dayal",
            "vishal dadlani", "shalmali kholgade", "ash king", "sanam puri", "raghav chaitanya"
        )
    )

    private val MARATHI_ARTISTS = phrases(
        listOf(
            "ajay-atul", "ajay atul", "swapnil bandodkar", "suresh wadkar", "avadhoot gupte",
            "bela shende", "adarsh shinde", "anand shinde", "utkarsh shinde", "vaishali samant",
            "vaishali made", "mahesh kale", "rahul deshpande", "sudhir phadke", "shridhar phadke",
            "prathamesh laghate", "prathamessh laghate", "arya ambekar", "kartiki gaikwad",
            "mangesh borgaonkar", "guru thakur", "sonali sonawane", "jasraj joshi", "hrishikesh ranade",
            "savani ravindra", "ravindra sathe", "prahlad shinde", "milind shinde", "nandesh umap"
        )
    )

    // ------------------------------------------------- distinctive words (title/album)

    private val PUNJABI_WORDS = phrases(
        listOf(
            "jatt", "jatti", "jattan", "gabru", "gabroo", "patiala", "bhangra", "boliyan", "tappe",
            "surma", "chobbar", "paranda", "mutiyaar", "ghaint", "bamb", "hathyar", "hathyaar",
            "sohneya", "sohnea", "punjabi", "punjab", "pind", "tenu", "tainu", "mainu", "kinna",
            "vekh", "vekhda", "ohdi", "kithe", "gallan", "veham", "ditti"
        )
    )

    private val MARATHI_WORDS = phrases(
        listOf(
            "pori", "porga", "majhya", "mazya", "tuzya", "marathi", "lavani", "gavlan", "zingaat",
            "koligeet", "bharud", "gondhal", "aai", "kombdi", "paoos", "dhagala", "walwal", "bhetali"
        )
    )

    private val HINDI_WORDS = phrases(
        listOf(
            "pyaar", "pyar", "ishq", "mohabbat", "tumhe", "tumse", "tujhe", "tujhse", "aankhein",
            "zindagi", "khuda", "sanam", "deewana", "deewani", "dhadkan", "kasam", "humsafar",
            "bewafa", "bollywood", "filmi"
        )
    )

    // ---------------------------------------------------------------- devotional

    // Clear devotional words / phrases (title, album, genre only - never the artist name)
    private val DEVOTIONAL_STRONG = phrases(
        listOf(
            "bhajan", "bhajans", "aarti", "kirtan", "chalisa", "chaleesa", "shlok", "shloka", "mantra",
            "mantras", "stotra", "stotram", "gurbani", "shabad", "ardas", "waheguru", "vaheguru",
            "satnam", "ik onkar", "ek onkar", "jaap", "paath", "sukhmani", "japji", "chaupai", "bhakti",
            "devotional", "ganpati", "ganesh", "ganesha", "bappa", "hanuman", "bajrang", "bholenath",
            "mahadev", "om namah shivaya", "namah shivaya", "hare krishna", "hare rama", "jai shri ram",
            "jai shree ram", "shree ram", "shri ram", "siya ram", "sita ram", "radhe krishna",
            "radha krishna", "jai mata di", "jai maa", "sai baba", "shirdi", "tirupati", "balaji",
            "ayyappa", "vitthal", "vithal", "pandurang", "abhang", "mangalashtak", "suprabhatam",
            "tandav", "tandavam", "nanak", "guru nanak", "gurdwara", "gurudwara", "sahib", "satguru", "dhan dhan",
            "mool mantar", "sri guru", "baba nanak", "aar nanak", "paar nanak"
        )
    )

    // Single names of gods - one of these alone is NOT enough ("Radha Kaise Na Jale" is a film song)
    private val DEVOTIONAL_WEAK = phrases(
        listOf(
            "ram", "krishna", "krishn", "radha", "radhe", "shiv", "shiva", "shankar", "devi", "mata",
            "sai", "durga", "govind", "gopal", "bhagwan", "bhagwaan", "prabhu", "ishwar", "simran",
            "stuti", "sant", "kanha", "kanhaiya", "murari", "giridhar", "gauri", "lakshmi", "laxmi",
            "saraswati", "vishnu", "narayan", "hari", "om"
        )
    )

    private val DEVOTIONAL_GENRE = Regex(
        "devotional|spiritual|religious|bhajan|gurbani|kirtan|bhakti|aarti|mantra|prayer|chant"
    )

    private val DEVOTIONAL_FOLDER = Regex(
        "/(bhajans?|bhakti|devotional|gurbani|kirtan|aarti|mantras?|spiritual|religious)(/|$)"
    )

    private val DEVOTIONAL_ARTISTS = phrases(
        listOf(
            "anup jalota", "hari om sharan", "narendra chanchal", "sadhvi purnima", "kumar vishu",
            "lakhbir singh lakkha", "gulshan kumar", "bhakti sagar", "shemaroo bhakti", "vinod agarwal"
        )
    )

    // "Bhai Harjinder Singh" style Sikh kirtan artists
    private val BHAI_SINGH = Regex("(^|[,&;]\\s*)bhai\\s+[a-z]+(\\s+[a-z]+)?\\s+singh")

    // ---------------------------------------------------------------- the decision

    private fun compute(
        title: String,
        artist: String,
        album: String,
        genre: String,
        path: String
    ): Result {
        val titleAlbum = "${title.lowercase()} ${album.lowercase()}"
        val artistL = artist.lowercase()
        val genreL = genre.lowercase()
        val pathL = path.lowercase().replace('\\', '/')
        val allText = "$title $artist $album"

        // ---- devotional (separate section) ----
        var devotional = 0
        if (DEVOTIONAL_STRONG.containsMatchIn(titleAlbum) || DEVOTIONAL_STRONG.containsMatchIn(genreL)) devotional += 3
        devotional += 2 * countDistinct(DEVOTIONAL_WEAK, titleAlbum)
        if (DEVOTIONAL_GENRE.containsMatchIn(genreL)) devotional += 3
        if (pathL.isNotEmpty() && DEVOTIONAL_FOLDER.containsMatchIn(pathL)) devotional += 3
        if (DEVOTIONAL_ARTISTS.containsMatchIn(artistL) || BHAI_SINGH.containsMatchIn(artistL)) devotional += 3
        val isDevotional = devotional >= 3

        // ---- language ----
        var gurmukhi = 0
        var devanagari = 0
        var marathiLetter = false
        for (ch in allText) {
            val c = ch.code
            if (c in 0x0A00..0x0A7F) gurmukhi++
            else if (c in 0x0900..0x097F) {
                devanagari++
                if (c == 0x0933) marathiLetter = true // 'ळ' is a Marathi letter
            }
        }

        var punjabi = 0
        var hindi = 0
        var marathi = 0

        if (gurmukhi > 0) punjabi += 10
        if (devanagari > 0) hindi += 6
        if (marathiLetter) marathi += 6

        if (genreL.contains("punjabi")) punjabi += 5
        if (genreL.contains("marathi")) marathi += 5
        if (genreL.contains("hindi") || genreL.contains("bollywood")) hindi += 4

        // Artist names are the strongest signal for Latin-script tags
        if (PUNJABI_ARTISTS.containsMatchIn(artistL)) punjabi += 6
        if (HINDI_ARTISTS.containsMatchIn(artistL)) hindi += 5
        if (MARATHI_ARTISTS.containsMatchIn(artistL)) marathi += 6

        // Distinctive words in the title / album
        punjabi += (2 * countDistinct(PUNJABI_WORDS, titleAlbum)).coerceAtMost(6)
        marathi += (2 * countDistinct(MARATHI_WORDS, titleAlbum)).coerceAtMost(6)
        hindi += countDistinct(HINDI_WORDS, titleAlbum).coerceAtMost(3)

        // Devanagari text is shared by Hindi and Marathi: Marathi evidence tips it over
        if (devanagari > 0 && marathi > 0) marathi += 4

        // Pick the strongest language; a tie between languages is not guessed.
        val best = maxOf(punjabi, hindi, marathi)
        val language = when {
            best <= 0 -> Language.OTHER
            marathi == best && marathi > punjabi && marathi > hindi -> Language.MARATHI
            punjabi == best && punjabi > hindi && punjabi > marathi -> Language.PUNJABI
            hindi == best && hindi > punjabi && hindi > marathi -> Language.HINDI
            else -> Language.OTHER
        }

        return Result(language, isDevotional)
    }
}

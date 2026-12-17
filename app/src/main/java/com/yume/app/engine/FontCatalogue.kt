package com.yume.app.engine

/** A group of the font catalogue. [sample] shows what its fonts look like. */
enum class FontLang(val code: String, val label: String, val sample: String) {
    Japanese("ja", "Japanese", "夢を描く アイウ"),
    Comic("la", "Comic & fun", "What was that?!"),
    Korean("ko", "Korean", "꿈을 그리다"),
    ChineseSimplified("hs", "Chinese, simplified", "画出你的梦"),
    ChineseTraditional("ht", "Chinese, traditional", "畫出你的夢"),
    Cyrillic("cy", "Cyrillic", "Нарисуй мечту"),
    Greek("el", "Greek", "Ζωγράφισε όνειρα"),
    Vietnamese("vi", "Vietnamese", "Vẽ giấc mơ"),
    Arabic("ar", "Arabic, Persian, Urdu", "ارسم أحلامك"),
    Hebrew("he", "Hebrew", "לצייר חלום"),
    Thai("th", "Thai", "วาดความฝัน"),
    Hindi("hi", "Hindi, Marathi", "सपने बनाओ"),
    Bengali("bn", "Bengali", "স্বপ্ন আঁকো"),
    Tamil("ta", "Tamil", "கனவை வரை"),
    Telugu("te", "Telugu", "కలలు గీయి"),
    Kannada("kn", "Kannada", "ಕನಸು ಬಿಡಿಸು"),
    Malayalam("ml", "Malayalam", "സ്വപ്നം വരയ്ക്കൂ"),
    Gujarati("gu", "Gujarati", "સપના દોરો"),
    Punjabi("pa", "Punjabi", "ਸੁਪਨੇ ਬਣਾਓ"),
    Odia("or", "Odia", "ସ୍ୱପ୍ନ ଆଙ୍କ"),
    Sinhala("si", "Sinhala", "සිහින අඳින්න"),
    Khmer("km", "Khmer", "គូរសុបិន"),
    Burmese("my", "Burmese", "အိပ်မက်ဆွဲ"),
    Lao("lo", "Lao", "ແຕ້ມຄວາມຝັນ"),
    Tibetan("bo", "Tibetan", "རྨི་ལམ།");

    /** Those made for it first, then those that also have its letters. */
    val fonts: List<FontOffer> get() = FontCatalogue.ALL.filter { this in it.langs }.sortedBy { it.langs.first() != this }

    companion object {
        /** The group the letters of [text] belong to; null for plain Latin. */
        fun of(text: String): FontLang? {
            var han = false
            var viet = false
            text.codePoints().forEach { if (Character.isIdeographic(it)) han = true; if (it in 0x1EA0..0x1EF9 || it == 0x1A1 || it == 0x1B0 || it == 0x111) viet = true }
            for (c in text) {
                val s = Character.UnicodeScript.of(c.code)
                BY_SCRIPT[s]?.let { return it }
            }
            return when {
                // Kanji alone may be any of three languages: the device's decides.
                han -> {
                    val l = java.util.Locale.getDefault()
                    when {
                        l.language != "zh" -> Japanese
                        l.script == "Hant" || l.country in setOf("TW", "HK", "MO") -> ChineseTraditional
                        else -> ChineseSimplified
                    }
                }
                viet -> Vietnamese
                else -> null
            }
        }

        private val BY_SCRIPT = mapOf(
            Character.UnicodeScript.HIRAGANA to Japanese, Character.UnicodeScript.KATAKANA to Japanese,
            Character.UnicodeScript.HANGUL to Korean, Character.UnicodeScript.CYRILLIC to Cyrillic,
            Character.UnicodeScript.GREEK to Greek, Character.UnicodeScript.ARABIC to Arabic,
            Character.UnicodeScript.HEBREW to Hebrew, Character.UnicodeScript.THAI to Thai,
            Character.UnicodeScript.DEVANAGARI to Hindi, Character.UnicodeScript.BENGALI to Bengali,
            Character.UnicodeScript.TAMIL to Tamil, Character.UnicodeScript.TELUGU to Telugu,
            Character.UnicodeScript.KANNADA to Kannada, Character.UnicodeScript.MALAYALAM to Malayalam,
            Character.UnicodeScript.GUJARATI to Gujarati, Character.UnicodeScript.GURMUKHI to Punjabi,
            Character.UnicodeScript.ORIYA to Odia, Character.UnicodeScript.SINHALA to Sinhala,
            Character.UnicodeScript.KHMER to Khmer, Character.UnicodeScript.MYANMAR to Burmese,
            Character.UnicodeScript.LAO to Lao, Character.UnicodeScript.TIBETAN to Tibetan
        )
    }
}

/** A free font that can be fetched: [path] in the Google Fonts collection, [sha1] its git blob id there. */
class FontOffer(val path: String, val name: String, val langs: List<FontLang>, val bytes: Int, val sha1: String, val note: String) {
    val url: String get() = FontCatalogue.BASE + path.replace("[", "%5B").replace("]", "%5D").replace(",", "%2C")
    private val key: String get() = path.substringAfterLast('/').substringBeforeLast('.').substringBefore('[').lowercase().filter { it.isLetterOrDigit() }
    /** The picture of the font shown before it is fetched. */
    fun preview(lang: FontLang): String = "fonts/${key}_${lang.code}.webp"
    val size: String get() = if (bytes < 950_000) "${(bytes / 1000 + 5) / 10 * 10} KB" else "%.1f MB".format(bytes / 1e6)
}

/**
 * Free fonts for lettering in many languages. They are not part of the app:
 * each is fetched once, when it is picked, from the public Google Fonts
 * collection (one fixed version of it, every file checked), and then kept on
 * the device like an imported font. All are under the SIL Open Font License.
 */
object FontCatalogue {
    const val BASE = "https://raw.githubusercontent.com/google/fonts/214da10a99e5a6d390cb7465c4bd217f4d3f41ce/ofl/"

    val ALL: List<FontOffer> by lazy {
        LIST.trim().lines().map { line ->
            val p = line.split('|')
            FontOffer(p[0], p[1], p[2].split(' ').map { c -> FontLang.entries.first { it.code == c } }, p[3].toInt(), p[4], p[5])
        }
    }

    /** file | name | languages | bytes | git blob id | what it is like */
    private const val LIST = """
shipporiantique/ShipporiAntique-Regular.ttf|Shippori Antique|ja|7404988|1c2489a2cf1e359e54f6e657842f4be27902c8e5|Manga lettering: gothic kanji with old-style kana
zenantique/ZenAntique-Regular.ttf|Zen Antique|ja cy el|5507920|6179ef193e65ecb4be3670c3de0559707c2cc46e|Manga lettering, sturdy
zenantiquesoft/ZenAntiqueSoft-Regular.ttf|Zen Antique Soft|ja cy el|7095608|0b1ecf6a20191e267ae6f97003703a582ecda103|Manga lettering, soft edges
zenkakugothicnew/ZenKakuGothicNew-Regular.ttf|Zen Kaku Gothic New|ja cy|2360248|9940304caecd27df011ef6d15af9e187713967be|Clean gothic
zenkakugothicnew/ZenKakuGothicNew-Black.ttf|Zen Kaku Gothic New Black|ja cy|2300600|fac5b3b409045cadfb2843356613c138a0c5a736|Clean gothic, very heavy
bizudgothic/BIZUDGothic-Regular.ttf|BIZ UDGothic|ja cy|4667376|dd215603417e88b118d9e69fc1296e50bc764d34|Gothic made for easy reading
mplus1p/MPLUS1p-Black.ttf|M PLUS 1p Black|ja cy el vi|1774332|34479fcab104c307d1e507925fffbcb09f36d151|Modern gothic, very heavy
zenmarugothic/ZenMaruGothic-Regular.ttf|Zen Maru Gothic|ja cy el|3832756|c622402a1acf00c3481334de56439b3703cdcbb6|Rounded and gentle
zenmarugothic/ZenMaruGothic-Black.ttf|Zen Maru Gothic Black|ja cy el|3710324|01755515fd938d1b76eccf0e16c0ba970c9bb678|Rounded, very heavy
mplusrounded1c/MPLUSRounded1c-ExtraBold.ttf|M PLUS Rounded 1c ExtraBold|ja cy el vi|3628252|c258033baf4cf8466d7ca25a213f3c14fdd98ae4|Rounded, heavy
kiwimaru/KiwiMaru-Regular.ttf|Kiwi Maru|ja cy|5065572|9071c06bb0ccb1496c7bb2fdc8ffc44f947dc0d8|Rounded, a little retro
shipporimincho/ShipporiMincho-Regular.ttf|Shippori Mincho|ja|8677284|cfc25ceb7fd744599d6bde767cb2a01e73b510a4|Mincho, for narration
shipporimincho/ShipporiMincho-ExtraBold.ttf|Shippori Mincho ExtraBold|ja|8563208|06e44efe0da2e5e9296081009508f3bb00ff951f|Mincho, heavy and dramatic
zenoldmincho/ZenOldMincho-Regular.ttf|Zen Old Mincho|ja cy el|5442512|0086880c10a9925338a87b1b1e199e1ef6e9ca39|Mincho, classic
hinamincho/HinaMincho-Regular.ttf|Hina Mincho|ja cy vi|6451924|839226e23ab32fd5ca2206f32901e0e53d6d2bb6|Mincho, delicate
kaiseidecol/KaiseiDecol-Regular.ttf|Kaisei Decol|ja cy|4503152|d764a7456778af76d42dc735637654701d943199|Mincho with curls
kaiseiopti/KaiseiOpti-Regular.ttf|Kaisei Opti|ja cy|4503024|4a7909699caa24721cde669da4b2ece07b8e24df|Mincho, warm
yujisyuku/YujiSyuku-Regular.ttf|Yuji Syuku|ja cy|8430348|8a7db48fbf431ea97f14bedf6a4f5472347ab8a0|Brush, formal
yujiboku/YujiBoku-Regular.ttf|Yuji Boku|ja cy|8525588|3a8cb821f00c7c03ac2eb90915898749b9bce4df|Brush, bold ink
yuseimagic/YuseiMagic-Regular.ttf|Yusei Magic|ja|3134968|76e228f8f4cb429e1dc843f461fece77dddb8a49|Marker pen
kleeone/KleeOne-Regular.ttf|Klee One|ja cy|8724204|106bd3dbcfb24f7c971b761d63223b37104d4b6f|Pencil, schoolbook
yomogi/Yomogi-Regular.ttf|Yomogi|ja cy vi|4045904|9ed46e0cdfe749a01ee2bee03852bf39cfcf7c65|Handwriting, light
zenkurenaido/ZenKurenaido-Regular.ttf|Zen Kurenaido|ja cy el|4303112|306f69461d53039c2595f75891dd8a60be2dd65e|Handwriting, thin pen
hachimarupop/HachiMaruPop-Regular.ttf|Hachi Maru Pop|ja cy|4385624|1339bf206111860f1d3867146aa53662bdbd1919|Cute round handwriting
newtegomin/NewTegomin-Regular.ttf|New Tegomin|ja|7450688|adfcf6d90008b8d245f90cf38464bf643133b254|Handwriting, scratchy and eerie
mochiypopone/MochiyPopOne-Regular.ttf|Mochiy Pop One|ja|5163948|f239f79ceabc9badc25538ab578b81fcc1f116fa|Pop, cheerful
pottaone/PottaOne-Regular.ttf|Potta One|ja vi|4918516|c1d300ae4bd292dd9c7e34d7d0a020c30465dca2|Pop, fat brush
rocknrollone/RocknRollOne-Regular.ttf|RocknRoll One|ja|2682824|95f92adda0d50a5255a552e528f4aff05e414b6c|Pop, rounded and lively
reggaeone/ReggaeOne-Regular.ttf|Reggae One|ja cy|2153256|f4f626ef844f87b114e452bbd20a8cbf18fc288d|Shouting, jagged
delagothicone/DelaGothicOne-Regular.ttf|Dela Gothic One|ja cy el vi|2508848|258f93526667223b6fd9476258d42ace60c7bfd6|Shouting, massive
rampartone/RampartOne-Regular.ttf|Rampart One|ja cy|3722352|10ec966a4e51f8d6cfe3f490ca1c13f03aa951c1|3D letters
trainone/TrainOne-Regular.ttf|Train One|ja cy|2152516|0a44ad4e53d9bed760357e8e8f0a6f931496bb46|Outlined stripes
stick/Stick-Regular.ttf|Stick|ja cy|2215036|dd521676508b1b9f0457d27bc687ff87d71f8624|Straight sticks
dotgothic16/DotGothic16-Regular.ttf|DotGothic16|ja cy|2069236|844fc6373c3d5716eb9bde1d0663d8fffa4f8f06|Pixels, like an old game
cherrybombone/CherryBombOne-Regular.ttf|Cherry Bomb One|ja vi|214940|8b7ff30dade72d54e944e32c48fb22620c9ece81|Puffy; kana only, no kanji
darumadropone/DarumadropOne-Regular.ttf|Darumadrop One|ja|359120|53acdae68be4e4ff11eaaf0b8790aaed06bd0149|Dripping; kana only, no kanji
tsukimirounded/TsukimiRounded-Bold.ttf|Tsukimi Rounded Bold|ja|109580|cfb2228f4534ebfa31e1c157263cfcc78f6bfc91|Storybook; kana only, few kanji
slacksideone/SlacksideOne-Regular.ttf|Slackside One|ja|171736|215a51fb616b513334406dc696b40e113e97d651|Wobbly pen; kana only, no kanji
palettemosaic/PaletteMosaic-Regular.ttf|Palette Mosaic|ja|142520|902a9b2f359fc64fb77ce80b6de9b4e416cf7065|Mosaic; kana only, no kanji
comicneue/ComicNeue-Regular.ttf|Comic Neue|la|57248|88e9417f0e247c141adbcaa2464107d8d5b55aa1|Comic lettering, friendly
comicrelief/ComicRelief-Regular.ttf|Comic Relief|la cy el|80324|89bf0faafd3e901f11a5468b2b6bc89b20eb48c1|Comic lettering, round
bangers/Bangers-Regular.ttf|Bangers|la vi|93148|9b0f8c1f1b45e7bb4971b7d6a8604f9aacacdd32|Sound effects, slanted
patrickhand/PatrickHand-Regular.ttf|Patrick Hand|la vi|214772|fb45ccdbd344ab7f9f4ae98792521405e48cda3e|Neat handwriting
gochihand/GochiHand-Regular.ttf|Gochi Hand|la|37352|fc18f60fe362cee411abe6f9c5f2befaecc6076f|Quick handwriting
architectsdaughter/ArchitectsDaughter-Regular.ttf|Architects Daughter|la|43352|d0d88ba0cbf5dcceac4791721becd4d75e64c31f|Drafting handwriting
indieflower/IndieFlower-Regular.ttf|Indie Flower|la vi|108196|547ca58030e8a7de5aca859a11fc00f14511a7ea|Bubbly handwriting
caveatbrush/CaveatBrush-Regular.ttf|Caveat Brush|la|295568|fa60b5653e7607d77a16896a41bac5dba0573b12|Brush pen
fuzzybubbles/FuzzyBubbles-Regular.ttf|Fuzzy Bubbles|la vi|148532|7f48e9382050d3f8d8bfe208f75b5af89a807b3e|Soft bubbles
delius/Delius-Regular.ttf|Delius|la|77488|1564fde4878cb417568a9c8781329ec386802974|Comic, tidy
boogaloo/Boogaloo-Regular.ttf|Boogaloo|la|33960|fafce2699f177e9edbbe417ea65b375c82c4d56a|Cartoon title
lilitaone/LilitaOne-Regular.ttf|Lilita One|la|28092|fdec368cbd478e437f0476a538c3868723aed296|Heavy title
titanone/TitanOne-Regular.ttf|Titan One|la|55712|aabd6ed15716b7828e31dd78d7ab57772ab5adb1|Fat cartoon title
knewave/Knewave-Regular.ttf|Knewave|la|32460|2b9ec11bf057dfc095559f945b84881b56bc8a49|Painted brush, bold
freckleface/FreckleFace-Regular.ttf|Freckle Face|la|121088|b5e4196fc3fb22d33f91890c87259a8430d3efca|Rough and playful
creepster/Creepster-Regular.ttf|Creepster|la|62724|668c59cf43b545294b1fd778ee0cd0f4e18cd02c|Horror title
nosifer/Nosifer-Regular.ttf|Nosifer|la|43272|9a8b085109abe4b4b835c3c5ec50af0207712d58|Dripping blood
metalmania/MetalMania-Regular.ttf|Metal Mania|la|254568|db41a35fadc970e011bc076bba3f511160c80dde|Heavy metal
unifrakturmaguntia/UnifrakturMaguntia-Book.ttf|UnifrakturMaguntia|la|88508|6429ce25445be1568534f5bd7f2b42f42fb6ff17|Old blackletter
sigmarone/SigmarOne-Regular.ttf|Sigmar One|la vi|172512|94b0aeaaf4ef5a314489289b9b6d22acfd137ca1|Very heavy
bungee/Bungee-Regular.ttf|Bungee|la vi|118996|59dfddc539f9ebbaf5134c7b272970d88aba0ba9|Shop sign
vt323/VT323-Regular.ttf|VT323|la vi|153116|afa69098f15bf64849d397f133d9467486904053|Old terminal
pangolin/Pangolin-Regular.ttf|Pangolin|la cy vi|593408|13945d31bcf72a03af53879e20550fbadf9e6aef|Friendly handwriting
balsamiqsans/BalsamiqSans-Regular.ttf|Balsamiq Sans|la cy|407528|8c4302aaba80bd828422bb15027ad3504fbd3bea|Sketchy handwriting
amaticsc/AmaticSC-Regular.ttf|Amatic SC|la cy he vi|151624|fc4c36261a275277319a548a8f395ccc3b79f004|Tall and thin, hand-drawn
caveat/Caveat[wght].ttf|Caveat|la cy|403648|f84acf2ce2d1b3329b194749530dbaec047e6df6|Flowing handwriting
shantellsans/ShantellSans[BNCE,INFM,SPAC,wght].ttf|Shantell Sans|la cy vi|1284736|e40efb056c7f4ff149b5840277adeaaca5aeb8b9|Marker handwriting
playpensans/PlaypenSans[wght].ttf|Playpen Sans|la cy el vi|1567080|b61fea15c1bda9e87c1f399880a4bc3d4fc06269|Neat pen handwriting
lobster/Lobster-Regular.ttf|Lobster|la cy vi|406076|f30b6f66cea410dac2227c04daf40e64c6a8ae4f|Bold script
pacifico/Pacifico-Regular.ttf|Pacifico|la cy vi|329380|27765d02ac13f241b1e207dbda7b2dd1b68280da|Surf script
pressstart2p/PressStart2P-Regular.ttf|Press Start 2P|la cy el|118204|39adf42efa597906e53be689474ac82214112124|Arcade pixels
neucha/Neucha.ttf|Neucha|cy|141432|d495d8361c36203e6d3b31dad61d2d199ad44d05|Comic handwriting
badscript/BadScript-Regular.ttf|Bad Script|cy vi|184216|6a2aabeb4b5f7b2d6885fb8b39241c310e383528|Notebook handwriting
marckscript/MarckScript-Regular.ttf|Marck Script|cy|83664|024294bb007f565dab86593181b4a86aeba56338|Elegant pen
russoone/RussoOne-Regular.ttf|Russo One|cy|39124|ba837270804167268bcd395a8a063ac26a77b72c|Strong title
ruslandisplay/RuslanDisplay-Regular.ttf|Ruslan Display|cy|55048|ab8bbc2c7a25b0717ceb4787347d8655fb3d9ece|Old Slavic title
rubikwetpaint/RubikWetPaint-Regular.ttf|Rubik Wet Paint|cy he|442628|99467661dd2ad3e91fd2449f94c8c7415102220d|Dripping paint
rubikglitch/RubikGlitch-Regular.ttf|Rubik Glitch|cy he|407304|01399b166924f94c2ccf42d781835962c324aac1|Broken signal
rubikbubbles/RubikBubbles-Regular.ttf|Rubik Bubbles|cy he|219564|dbfaaa72f262144e200642ac9245a7fe714f0f58|Bubbles
rubikmonoone/RubikMonoOne-Regular.ttf|Rubik Mono One|cy he|141088|1923947b912685017b6f8ddcca5766f322d89c29|Very heavy
mynerve/Mynerve-Regular.ttf|Mynerve|el vi|279224|6ac99f4e8d2fe3bf7ddfaa863daf71a6a2cfee41|Nervous handwriting
mansalva/Mansalva-Regular.ttf|Mansalva|el vi|355776|ebc942600613bbee91ec2134b2fbadaac4d93cc1|Marker handwriting
jua/Jua-Regular.ttf|Jua|ko|2119352|b2ac41e5b128d1455f3b49262a10a795f09f66d7|Rounded shop sign
dohyeon/DoHyeon-Regular.ttf|Do Hyeon|ko|879764|25a2bec000b834f57887fe2b64225cd076b244d3|Cut-out title
blackhansans/BlackHanSans-Regular.ttf|Black Han Sans|ko|998424|e0d7584294610df5ca721096e03a5c0b1dd2894e|Very heavy title
bagelfatone/BagelFatOne-Regular.ttf|Bagel Fat One|ko|1585984|c5121669c567d0537c97bbed4d4549b0137648cf|Fat and cute
gasoekone/GasoekOne-Regular.ttf|Gasoek One|ko|1061372|115f65e6e05995f4ed51e77fa9e22aa7f528be14|Massive, for shouting
gaegu/Gaegu-Regular.ttf|Gaegu|ko|3165816|1e28823982ecd330be1efa62c1ee56495ddae419|Child's handwriting
nanumpenscript/NanumPenScript-Regular.ttf|Nanum Pen Script|ko|3201664|565747d0573126bb057d0675151c894bf019d7a5|Pen handwriting
nanumbrushscript/NanumBrushScript-Regular.ttf|Nanum Brush Script|ko|3564804|ddebf3ab673d384dad7fa09475887e750563f52f|Brush handwriting
singleday/SingleDay-Regular.ttf|Single Day|ko|816524|e870674a9a6f5d55444a918ec1f97bb044e2cc8d|Cute handwriting
poorstory/PoorStory-Regular.ttf|Poor Story|ko|3966768|ccd03e4977dd6ff4a8e53dc6c5bbd94b4a7f9125|Clumsy handwriting
dokdo/Dokdo-Regular.ttf|Dokdo|ko|2150860|82c8350a940734276dfcd07d05fc456fd7ed89f4|Rough brush
eastseadokdo/EastSeaDokdo-Regular.ttf|East Sea Dokdo|ko|3178684|e31915bc98e70e7190ce33f10e098a25cea68e1a|Wild brush
gugi/Gugi-Regular.ttf|Gugi|ko|990856|e610d01b29dc7643529a1c94d5be991f2f41da0c|Futuristic
cutefont/CuteFont-Regular.ttf|Cute Font|ko|1027936|2a6471827d63e62dc22add4371be748f6e6b8051|Pixel-like and cute
gowundodum/GowunDodum-Regular.ttf|Gowun Dodum|ko vi|7229088|2d87cc83583a37bd7828c638eb9bab6df3cf596c|Soft, for reading
gowunbatang/GowunBatang-Regular.ttf|Gowun Batang|ko vi|8433296|f466518a681280c0d8ee1b35de520c4ea3127630|Serif, for narration
zcoolkuaile/ZCOOLKuaiLe-Regular.ttf|ZCOOL KuaiLe|hs|1514968|3cf6cd927ee910d46875de173efdaac4330e84ac|Comic and cheerful
zcoolxiaowei/ZCOOLXiaoWei-Regular.ttf|ZCOOL XiaoWei|hs|6313808|2d8731a231f2e6625b32d96b87f84852e24f9d82|Serif with character
zcoolqingkehuangyou/ZCOOLQingKeHuangYou-Regular.ttf|ZCOOL QingKe HuangYou|hs|8328684|982a3b80143268592f573feb196791fbc2330e17|Tall title
mashanzheng/MaShanZheng-Regular.ttf|Ma Shan Zheng|hs|5857936|11bbfb9867d70612158229d037e7a5f622bd0e38|Bold brush
zhimangxing/ZhiMangXing-Regular.ttf|Zhi Mang Xing|hs|4063532|d037d1f00395175de01de33e62957c30a008a1b1|Fast brush
liujianmaocao/LiuJianMaoCao-Regular.ttf|Liu Jian Mao Cao|hs|4951804|f380deef04a5ee6d5af2c6fba60d1613d831c1aa|Wild grass script
longcang/LongCang-Regular.ttf|Long Cang|hs|5162508|363bb08696fe4d3827bd36d3d2fbc028d1205161|Pen handwriting
huninn/Huninn-Regular.ttf|Huninn|ht cy vi|4683972|431166640573180f0d67b9bcdb99c2c840332d0d|Rounded and gentle
lxgwmarkergothic/LXGWMarkerGothic-Regular.ttf|LXGW Marker Gothic|ht cy el vi|3187360|aa0f107208bfdd921ee9255bfc3028db3486eefd|Marker gothic
iansui/Iansui-Regular.ttf|Iansui|ht|9420560|1ecd53c7c6badf6c04d9623db769ce59d50f12b7|Pencil handwriting
bpmfhuninn/BpmfHuninn-Regular.ttf|Bpmf Huninn|ht|4809404|9d2f0e0e94b6fe87ee6472af08af748ddcd9a861|Rounded, with bopomofo beside each character
lxgwwenkaitc/LXGWWenKaiTC-Regular.ttf|LXGW WenKai TC|ht cy el vi|13110528|58d7e60237900ffed823f929e13d2b2686483aba|Book kai script
wdxllubrifonttc/WDXLLubrifontTC-Regular.ttf|WDXL Lubrifont TC|ht cy|10345168|af0b465f98e52136baa62a4f7a1f698a44d546fa|Condensed retro title
lalezar/Lalezar-Regular.ttf|Lalezar|ar vi|290016|b4dfd64d62313abebd2e6a0fef81412ab231f045|Film-poster title
rakkas/Rakkas-Regular.ttf|Rakkas|ar|146824|949b454ff4e8a3d8e692743ee863d3657911cc0e|Heavy brush title
marhey/Marhey[wght].ttf|Marhey|ar|198704|b54afeaefdac874cae1952efe3a9e47906907179|Playful and rounded
baloobhaijaan2/BalooBhaijaan2[wght].ttf|Baloo Bhaijaan 2|ar vi|285508|153e138c83079da5eb374f8de4637d1c0df5f2a4|Rounded comic
playpensansarabic/PlaypenSansArabic[wght].ttf|Playpen Sans Arabic|ar|758132|4f807c64e77fef2dd45b8b3c26b5d867fcd86d5c|Pen handwriting
lemonada/Lemonada[wght].ttf|Lemonada|ar vi|189204|7049e67062201a8fe2c45465ae1f6c7ecccb3d78|Curvy
jomhuria/Jomhuria-Regular.ttf|Jomhuria|ar|172276|f77e906fa02b27f1294d4efd0dab05d5ea3ffcc5|Very heavy
blaka/Blaka-Regular.ttf|Blaka|ar|58104|6f1a627e423190a10e25a3e3e0993241e1bfb77c|Blackletter
arefruqaa/ArefRuqaa-Regular.ttf|Aref Ruqaa|ar|110696|49e2c4e29ee2e24c4e36a8857f45a24d13d103f3|Ruqaa handwriting
amiri/Amiri-Regular.ttf|Amiri|ar|431116|14dfa0d6c80db50460d23daa306a7ac92e74676f|Classic naskh, for narration
vazirmatn/Vazirmatn[wght].ttf|Vazirmatn|ar|241328|b02ceb054d5f1f9ac563e79248ce1bf8e35d60ca|Clean, for Persian
gulzar/Gulzar-Regular.ttf|Gulzar|ar|963496|62b1b126aa600f65b6e2ffed3041580cafe46274|Nastaliq, for Urdu
notonastaliqurdu/NotoNastaliqUrdu[wght].ttf|Noto Nastaliq Urdu|ar|690304|896bb7953039c81192d4b62a6968cae1a52bfc52|Nastaliq, for Urdu, formal
playpensanshebrew/PlaypenSansHebrew[wght].ttf|Playpen Sans Hebrew|he|648604|2514a2a81bfca562308c214f43d88fda857d6445|Pen handwriting
solitreo/Solitreo-Regular.ttf|Solitreo|he|96968|7e86409e4ad57755b3c87e8165ddfed1e78c5e78|Cursive
varelaround/VarelaRound-Regular.ttf|Varela Round|he vi|132748|3a54b78fba71fac5143e285b7cd0d01da3d0c177|Rounded
secularone/SecularOne-Regular.ttf|Secular One|he|83916|40958a131f91996090b8a45cb175bfccfe0b009b|Strong title
suezone/SuezOne-Regular.ttf|Suez One|he|70856|ad67cc006febae3935f267bea5390b0315246865|Heavy serif title
karantina/Karantina-Bold.ttf|Karantina Bold|he|48868|0cec31038ad0836bc351a6362a769dd454694af0|Tall poster title
frankruhllibre/FrankRuhlLibre[wght].ttf|Frank Ruhl Libre|he|178468|ff5f0b4c22541808e11e007e568c263a8c11462c|Classic serif
itim/Itim-Regular.ttf|Itim|th la vi|371384|b568b536f1a8cb1711c352b930109a44fbb17bac|Comic handwriting
mali/Mali-Regular.ttf|Mali|th vi|112756|243a12a772b40009436eca7ba923a8c93eb65f6d|Child's handwriting
sriracha/Sriracha-Regular.ttf|Sriracha|th vi|319896|ada2b01c981b0de76b7d621ce93f0df32de708d9|Slanted handwriting
playpensansthai/PlaypenSansThai[wght].ttf|Playpen Sans Thai|th|754920|236c8c16c4b1b466983195895d722893b5a3ef0b|Pen handwriting
pattaya/Pattaya-Regular.ttf|Pattaya|th cy vi|420092|dc55eebc0247730c37cdfe9d799d3892c98cf983|Bold script
charm/Charm-Regular.ttf|Charm|th vi|138160|91423910d8845d658a97574da803a60d36dcfbfe|Elegant pen
chonburi/Chonburi-Regular.ttf|Chonburi|th vi|170492|62b5217d11537dbbfdbfd3ea1bb3503b223d0c57|Display title
mitr/Mitr-Regular.ttf|Mitr|th vi|222416|260fb193b904189416e7a3dbe74a6e5599209161|Rounded
kanit/Kanit-Black.ttf|Kanit Black|th vi|176856|b44d7b4d99427c18e0b5cb8f2f6043395d02f921|Very heavy
baloo2/Baloo2[wght].ttf|Baloo 2|hi vi|683200|bc1b9f1191c0d6d23cb2ce0af66aba82ddbf8d6c|Rounded comic
kalam/Kalam-Regular.ttf|Kalam|hi|427360|0c956a29348e69bff24a1ae8952fd0b42569311c|Handwriting
playpensansdeva/PlaypenSansDeva[wght].ttf|Playpen Sans Deva|hi|1567116|25ebff945a196271e11d6c3195f9e4f63a620a3d|Pen handwriting
dekko/Dekko-Regular.ttf|Dekko|hi|271164|a488a10366ee1c4e69115dff651bec5f566ae35c|Loose handwriting
tillana/Tillana-Regular.ttf|Tillana|hi|329148|600939b85f1fa4658d0efd090bee5131c6e76735|Lively
amita/Amita-Regular.ttf|Amita|hi|215672|6585397dbd8d047a3077e7af95b2c8ba1a77b495|Brush script
modak/Modak-Regular.ttf|Modak|hi|650188|debefc918c5c63fce619c100e3030f161c94081d|Extremely fat
yatraone/YatraOne-Regular.ttf|Yatra One|hi|276324|676ba19fe3225a514af6c7799eaea3aad155086f|Railway-sign title
rozhaone/RozhaOne-Regular.ttf|Rozha One|hi|322828|5286ff2b047f41783d294c8a32ff355d014e3b21|Heavy serif title
tirodevanagarihindi/TiroDevanagariHindi-Regular.ttf|Tiro Devanagari Hindi|hi|423224|9a55b8c823496ca170aad4c4fced67891541fff0|Serif, for narration
galada/Galada-Regular.ttf|Galada|bn|187776|d6eacaa9d805ab1cec3b5241273009523dd18da3|Bold script
balooda2/BalooDa2[wght].ttf|Baloo Da 2|bn vi|451504|2a4e952b1c9d98dd814f22b919f36742df446ce8|Rounded comic
atma/Atma-Regular.ttf|Atma|bn|220344|a7a4b1ffa8c3bfbeb12adc39a4066cbe4e4ee60b|Comic handwriting
alkatra/Alkatra[wght].ttf|Alkatra|bn hi or|949464|f5e74a836c2b9c503f4c4546c81aa6f4db928f28|Painted title
tirobangla/TiroBangla-Regular.ttf|Tiro Bangla|bn|323776|9434b8102c5b1c8ecc6569c757ad56baddcaa552|Serif, for narration
baloothambi2/BalooThambi2[wght].ttf|Baloo Thambi 2|ta vi|307136|e0cfc612ede3dab7e995e38964895b68e1c18701|Rounded comic
kavivanar/Kavivanar-Regular.ttf|Kavivanar|ta|66324|a0002ff1bb10eccc0a47bcbde2072d1ec1d6bad0|Handwriting
coiny/Coiny-Regular.ttf|Coiny|ta vi|156520|f566d5e3421a32f76aed24f19e201c3e371eb9c0|Fat and rounded
arima/Arima[wght].ttf|Arima|ta ml el vi|348480|730ac9d40835f0216c9dbb65eb5fb273d5b6387e|Soft curves
baloobhai2/BalooBhai2[wght].ttf|Baloo Bhai 2|gu vi|710488|f311e78c348d5c94e7daf427b648b0bc99a7eceb|Rounded comic
farsan/Farsan-Regular.ttf|Farsan|gu vi|243932|d22a9d8abf2ea9eb7ebefef386120ad22a599fee|Light and modern
mogra/Mogra-Regular.ttf|Mogra|gu|323028|4fee5bb76051b832621461aaab84eff59f37af2b|Heavy brush title
shrikhand/Shrikhand-Regular.ttf|Shrikhand|gu|220804|e52b55e45676ec8ad4a78a8dc798a6e0155932bf|Fat slanted title
baloopaaji2/BalooPaaji2[wght].ttf|Baloo Paaji 2|pa vi|243180|27b4b5b463fd7c728fa3174afc854253d7a75a5b|Rounded comic
langar/Langar-Regular.ttf|Langar|pa|192308|624fbed46b9cfc933943f92825315bb9e73fe20a|Comic title
tirogurmukhi/TiroGurmukhi-Regular.ttf|Tiro Gurmukhi|pa|150708|0ea0cbb916e2d7e1e07982301047360be147278a|Serif, for narration
balootammudu2/BalooTammudu2[wght].ttf|Baloo Tammudu 2|te vi|669816|1a3aeb84dcc26978563e93cb21143d5f23168e1b|Rounded comic
ramabhadra/Ramabhadra-Regular.ttf|Ramabhadra|te|733308|e0a5ea700decccd798e334fc2cb2f005605a0691|Heavy title
dhurjati/Dhurjati-Regular.ttf|Dhurjati|te|990048|12c91e41973a4704f52984e2089fdb2eaf1ed4a5|Title
gidugu/Gidugu-Regular.ttf|Gidugu|te|460988|1b1e05f455520b5b9090ae6ff2b422f5fb75d4a3|Bold and rounded
lakkireddy/LakkiReddy-Regular.ttf|Lakki Reddy|te|583032|8635acdda5292afb93a577cfd6f832db58f5ab11|Loose brush
balootamma2/BalooTamma2[wght].ttf|Baloo Tamma 2|kn vi|475932|56da7bf77186c1ba4ee785cde7ff6ebcf0a7a45b|Rounded comic
akayakanadaka/AkayaKanadaka-Regular.ttf|Akaya Kanadaka|kn|341876|307d50350d6171c9606fcb8a03b38beb48808a73|Lively handwriting
hubballi/Hubballi-Regular.ttf|Hubballi|kn|187464|4aa652728cadc0a4471ad8e830c5328254f1312b|Thin and rounded
baloochettan2/BalooChettan2[wght].ttf|Baloo Chettan 2|ml vi|339860|4b483cc0701374d652a85df9f4af392ad42dde27|Rounded comic
chilanka/Chilanka-Regular.ttf|Chilanka|ml|352832|a69b0d9e312765843ff4f36d6864afff9efb3bde|Handwriting
manjari/Manjari-Regular.ttf|Manjari|ml|151056|f91af96ce1928cee89c07f28017a7978bdd7cb20|Soft and curvy
baloobhaina2/BalooBhaina2[wght].ttf|Baloo Bhaina 2|or vi|473060|4b744df53236db74dea158a05dfb7024b5ef8dd0|Rounded comic
anekodia/AnekOdia[wdth,wght].ttf|Anek Odia|or|858180|5bf91675104748254762f193ae11f436354fe063|Clean
yaldevi/Yaldevi[wght].ttf|Yaldevi|si|469216|75c842a48e7119ad724c8c1738d639b721a894b6|Clean and modern
gemunulibre/GemunuLibre[wght].ttf|Gemunu Libre|si|256512|654c85559d91d340b55c6c1fb8307d1c22ee77a3|Square title
abhayalibre/AbhayaLibre-Regular.ttf|Abhaya Libre|si|555376|91092a90cd3a572aa669b1fe98084f4623572f6c|Serif, for narration
maname/Maname-Regular.ttf|Maname|si vi|501400|d20b65209a3779a435b4234bd1c9370046856ee5|Old book
koulen/Koulen-Regular.ttf|Koulen|km|56324|872a410e69cbc6df10aded4ba543a5c84585b8e6|Heavy title
moul/Moul-Regular.ttf|Moul|km|166200|606a89aa6b05a8516bc1a01aaa2786d65deea896|Formal title
freehand/Freehand-Regular.ttf|Freehand|km|235540|815e7f8706244fed8cb45169f0851a3ed04c75bf|Handwriting
bokor/Bokor-Regular.ttf|Bokor|km|124128|5ac6d61c4cd1ac1393930c70e5b93c2fc6d403dd|Title
battambang/Battambang-Regular.ttf|Battambang|km|116040|19ef4ced8afd97e20be870c1a252ea25b93aaa57|Clean
padauk/Padauk-Regular.ttf|Padauk|my|498860|a6882fbb2177bec0271a0b10821a33100efe1fc7|Clean
phetsarath/Phetsarath-Regular.ttf|Phetsarath|lo|40544|17980bf590403257970d244fdb549102357e4366|Clean
jomolhari/Jomolhari-Regular.ttf|Jomolhari|bo|2260860|c27b861fa5f120feeaec1bf2fdd01d5871392cf6|Book script
"""
}

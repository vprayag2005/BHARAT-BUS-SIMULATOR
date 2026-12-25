import os
import glob
from PIL import Image

from reportlab.lib.pagesizes import A4
from reportlab.lib import colors
from reportlab.pdfgen import canvas
from reportlab.pdfbase import pdfmetrics
from reportlab.pdfbase.ttfonts import TTFont
from reportlab.platypus import Paragraph
from reportlab.lib.styles import ParagraphStyle

# Register Malayalam capable font
FONT_REGULAR = "Helvetica"
FONT_BOLD = "Helvetica-Bold"
FONT_ITALIC = "Helvetica-Oblique"

MALAYALAM_FONT = "Nirmala"
MALAYALAM_FONT_B = "NirmalaB"

try:
    if os.path.exists("C:/Windows/Fonts/Nirmala.ttf"):
        pdfmetrics.registerFont(TTFont("Nirmala", "C:/Windows/Fonts/Nirmala.ttf"))
        pdfmetrics.registerFont(TTFont("NirmalaB", "C:/Windows/Fonts/NirmalaB.ttf"))
        HAS_MALAYALAM = True
    else:
        HAS_MALAYALAM = False
except Exception as e:
    print(f"Font registration warning: {e}")
    HAS_MALAYALAM = False

PAGE_WIDTH, PAGE_HEIGHT = A4
MARGIN_LEFT = 35
MARGIN_RIGHT = 35
CONTENT_WIDTH = PAGE_WIDTH - MARGIN_LEFT - MARGIN_RIGHT

# Color Palette
COLOR_FOREST = colors.HexColor("#0f3822")
COLOR_EMERALD = colors.HexColor("#1b4d3e")
COLOR_JADE = colors.HexColor("#2d6a4f")
COLOR_GOLD = colors.HexColor("#c59b27")
COLOR_GOLD_LIGHT = colors.HexColor("#f4ecd8")
COLOR_CARD_BG = colors.HexColor("#f4f9f5")
COLOR_CARD_BORDER = colors.HexColor("#b7d5c5")
COLOR_TEXT_DARK = colors.HexColor("#1a2e22")
COLOR_TEXT_MUTED = colors.HexColor("#4a5e52")
COLOR_WHITE = colors.white

trees_data = [
    {
        "num": 1,
        "image_file": "01_coconut.jpg",
        "name_en": "Coconut Palm",
        "name_ml": "തേങ്ങ്",
        "translit": "Thengu",
        "botanical": "Cocos nucifera",
        "family": "Arecaceae",
        "badge": "State Tree of Kerala",
        "height": "20 – 30 meters",
        "foliage": "Pinnate feather-like fronds (4–6 m)",
        "habitat": "Coastal plains, riverbanks & homesteads statewide",
        "significance": "Known as 'Kalpavriksha' (the divine wish-granting tree), the coconut palm defines Kerala's landscape and gives the state its name ('Keralam' = Land of Coconuts). Every single part of the tree is utilized: timber for traditional rafters, fronds for thatched roofing, coir fibers for ropes and geotextiles, and nutrient-dense kernel and sweet water for staple culinary delicacies and pure coconut oil."
    },
    {
        "num": 2,
        "image_file": "02_jackfruit.jpg",
        "name_en": "Jackfruit Tree",
        "name_ml": "പ്ലാവ്",
        "translit": "Plavu",
        "botanical": "Artocarpus heterophyllus",
        "family": "Moraceae",
        "badge": "State Fruit Tree of Kerala",
        "height": "15 – 25 meters",
        "foliage": "Dense, glossy dark-green evergreen canopy",
        "habitat": "Homesteads, midlands and sacred groves throughout Kerala",
        "significance": "Declared Kerala's official state fruit in 2018, Plavu bears the world's largest tree-borne fruit directly on its stout trunk and mature boughs (cauliflory). Its rich golden-yellow wood is the gold standard for traditional temple percussion instruments (Chenda, Maddalam), Kathakali wooden gear, and auspicious household furniture. The fruit is a nutritious superfood consumed from tender unripe stage (Idichakka) to honey-sweet mature pods (Varikka)."
    },
    {
        "num": 3,
        "image_file": "03_mango.jpg",
        "name_en": "Mango Tree",
        "name_ml": "മാവ്",
        "translit": "Mavu",
        "botanical": "Mangifera indica",
        "family": "Anacardiaceae",
        "badge": "Heritage Homestead Tree of Kerala",
        "height": "15 – 30 meters",
        "foliage": "Broad, dense, spreading dome-shaped canopy",
        "habitat": "Sacred groves (Kavu), agrarian valleys & backyard gardens",
        "significance": "The king of homestead trees in Kerala, Mavu provides magnificent cooling shade across rural compounds. Kerala preserves rare indigenous varieties including Chandrakaran, Muvandan, Kilichundan, and Priyoor. Tender green mangoes are indispensable for traditional pickles and spicy fish curries, while ripe pulpy mangoes star in festive Vishu and Onam Sadhya preparations (Mambazha Pulissery)."
    },
    {
        "num": 4,
        "image_file": "04_golden_shower.jpg",
        "name_en": "Golden Shower Tree",
        "name_ml": "കണിക്കൊന്ന",
        "translit": "Kanikkonna",
        "botanical": "Cassia fistula",
        "family": "Fabaceae",
        "badge": "State Flower of Kerala",
        "height": "10 – 20 meters",
        "foliage": "Pinnate leaves with drooping branchlets",
        "habitat": "Deciduous forests, avenues & homesteads across Kerala",
        "significance": "Kanikkonna is Kerala's State Flower and the spiritual centerpiece of Vishu (the traditional Malayali New Year). Its breathtaking cascades of radiant golden blossoms are arranged in the ritual 'Vishukkani' on Vishu morning to symbolize prosperity, illumination, and bountiful harvest. In Ayurvedic pharmacopeia ('Aragvadha'), the bark, leaves, and pulp are prized natural medicines."
    },
    {
        "num": 5,
        "image_file": "05_teak.jpg",
        "name_en": "Teak Tree",
        "name_ml": "തേക്ക്",
        "translit": "Thekku",
        "botanical": "Tectona grandis",
        "family": "Lamiaceae",
        "badge": "World-Famous Malabar Hardwood",
        "height": "30 – 40 meters",
        "foliage": "Massive rough ovate leaves (30–60 cm)",
        "habitat": "Nilambur valley, Western Ghats & forestry plantations",
        "significance": "Kerala's Nilambur region is the historical birthplace of commercial teak forestry, housing the world's oldest teak plantation ('Conolly's Plot', planted in 1844) and the historic Kannimara Teak. Teak wood from Malabar has been prized globally for millenia—from Arab trading dhows (Uru) built in Beypore to British royal navy ships—due to its unmatched durability, natural silica content, and resistance to termites."
    },
    {
        "num": 6,
        "image_file": "06_banyan.jpg",
        "name_en": "Banyan Tree",
        "name_ml": "പേരാൽ",
        "translit": "Peraal / Aal",
        "botanical": "Ficus benghalensis",
        "family": "Moraceae",
        "badge": "Sacred Assembly Tree of Kerala",
        "height": "20 – 30 meters",
        "foliage": "Colossal spreading canopy with descending prop roots",
        "habitat": "Temple premises, village junctions (Althara) & sacred kavus",
        "significance": "A living ecological monument in Kerala, Peraal creates expansive micro-ecosystems supporting hundreds of birds, fruit bats, and pollinators. The tree's characteristic stone platform ('Althara') serves as the traditional social nerve center and assembly ground for village discussions, storytelling, and festival processions across Kerala. Its aerial roots, bark, and milky latex have revered healing virtues in Ayurveda."
    },
    {
        "num": 7,
        "image_file": "07_sacred_fig.jpg",
        "name_en": "Sacred Fig / Peepal",
        "name_ml": "അരയാൽ",
        "translit": "Arayal",
        "botanical": "Ficus religiosa",
        "family": "Moraceae",
        "badge": "Sacred Temple Flora of Kerala",
        "height": "20 – 30 meters",
        "foliage": "Heart-shaped cordate leaves with delicate drip-tips",
        "habitat": "Hindu temple courtyards, sacred groves & pilgrimage routes",
        "significance": "Arayal is the most sacred tree in Kerala's spiritual landscape. Its distinctive glossy heart-shaped leaves flutter constantly even in still air due to flexible elongated petioles, creating a soothing rustling sound known as 'Arayal Sangeetham'. Malayalis traditionally circumambulate the Arayal at temple courtyards at dawn for fresh oxygen, mental peace, and spiritual blessings."
    },
    {
        "num": 8,
        "image_file": "08_tamarind.jpg",
        "name_en": "Tamarind Tree",
        "name_ml": "വാളൻപുളി",
        "translit": "Valanpuli",
        "botanical": "Tamarindus indica",
        "family": "Fabaceae",
        "badge": "Culinary & Shade Heritage of Kerala",
        "height": "18 – 25 meters",
        "foliage": "Fine feathery pinnate foliage forming dense shade",
        "habitat": "Midlands, agrarian roadsides & home compounds",
        "significance": "Valanpuli is an enduring giant of Kerala rural homesteads, capable of living for centuries. Its curved brown pods contain sticky, tart pulp aged and stored in traditional clay jars (Bharani) with rock salt to develop the deep umami flavor essential to authentic Kerala fish curries (Meen Vattichathu), Sambar, and Pulissery. The extremely hard, termite-resistant dark timber is used for butcher blocks and agricultural mortars."
    },
    {
        "num": 9,
        "image_file": "09_gulmohar.jpg",
        "name_en": "Gulmohar / Royal Poinciana",
        "name_ml": "ഗുൽമോഹർ",
        "translit": "Gulmohar",
        "botanical": "Delonix regia",
        "family": "Fabaceae",
        "badge": "Iconic Avenue & Summer Flora",
        "height": "12 – 18 meters",
        "foliage": "Graceful bipinnate lace-like leaves with spreading flat crown",
        "habitat": "Roadside avenues, university campuses & city parks statewide",
        "significance": "During the hot pre-monsoon months of April and May, Gulmohar trees transform Kerala's highways, railway stations, and college campuses into breathtaking fiery canopies of crimson, scarlet, and orange. The flamboyant blossoms signal the arrival of summer vacations and Vishu. Children across Kerala famously peel the flower buds to create 'parrot beaks' and ornamental finger caps."
    },
    {
        "num": 10,
        "image_file": "10_neem.jpg",
        "name_en": "Neem Tree",
        "name_ml": "ആര്യവേപ്പ്",
        "translit": "Aryaveppu",
        "botanical": "Azadirachta indica",
        "family": "Meliaceae",
        "badge": "Premier Ayurvedic Medicinal Tree",
        "height": "15 – 22 meters",
        "foliage": "Pinnate serrated deep-green foliage",
        "habitat": "Courtyards, herbal gardens & temple surroundings",
        "significance": "Regarded as the 'Living Dispensary of Nature' in Kerala, Aryaveppu is planted near residential entryways to naturally purify the circulating air and deter insect pests. In traditional Kerala medicine, its bitter leaves, seeds, and bark are formulated into potent antiseptic washes, natural skin remedies, organic pest deterrents, and immunomodulatory decoctions. Its twigs are the classic antibacterial toothbrushes (Veppin Kol)."
    },
    {
        "num": 11,
        "image_file": "11_breadfruit.jpg",
        "name_en": "Breadfruit Tree",
        "name_ml": "കടപ്ലാവ്",
        "translit": "Kadaplavu",
        "botanical": "Artocarpus altilis",
        "family": "Moraceae",
        "badge": "Beloved Homestead Delicacy Tree",
        "height": "15 – 25 meters",
        "foliage": "Magnificent, deeply lobed sculptural glossy leaves",
        "habitat": "Moist lowland and midland homesteads of Central/South Kerala",
        "significance": "A close relative of the jackfruit, Kadaplavu is an architectural beauty in traditional Kerala gardens with its broad, deeply incised foliage. The tree bears large, starchy, round fruits whose cream-colored flesh is a celebrated culinary staple across Travancore and Cochin. Cooked into delicious Kadaplavu Mezhukkupuratti (stir-fry), crispy fritters, or rich coconut milk curries, it is a cherished seasonal comfort food."
    },
    {
        "num": 12,
        "image_file": "12_rubber.jpg",
        "name_en": "Rubber Tree",
        "name_ml": "റബ്ബർ",
        "translit": "Rubber",
        "botanical": "Hevea brasiliensis",
        "family": "Euphorbiaceae",
        "badge": "Economic Backbone of Midland Kerala",
        "height": "20 – 30 meters",
        "foliage": "Trifoliate spirally arranged leaves forming layered canopy",
        "habitat": "Midland hills & undulating slopes of Kottayam, Pathanamthitta & Idukki",
        "significance": "Introduced in the early 20th century, the rubber tree revolutionized Kerala's agrarian economy, with Kerala now producing over 75% of India's natural rubber. Thousands of smallholder farming families depend on early-morning tapping of the milky white latex from spiraled incisions on the trunk. The expansive emerald rubber plantations define the iconic undulating landscape of Central Kerala."
    },
    {
        "num": 13,
        "image_file": "13_mahogany.jpg",
        "name_en": "Mahogany Tree",
        "name_ml": "മഹാഗണി",
        "translit": "Mahogany",
        "botanical": "Swietenia macrophylla",
        "family": "Meliaceae",
        "badge": "Prestige Timber Tree of Kerala",
        "height": "30 – 45 meters",
        "foliage": "Dense, symmetrical crown with glossy even-pinnate leaves",
        "habitat": "Agroforestry borders, rubber estate windbreaks & forest reserves",
        "significance": "Big-leaf mahogany is widely cultivated across Kerala homestead boundaries as an exceptionally reliable living green investment. The tree develops a tall, straight, fluted trunk producing lustrous reddish-brown timber that deepens with age. Highly prized by Kerala carpenters for doors, carved temple panels, and premium heirloom furniture due to its dimensional stability and fine polishing grain."
    },
    {
        "num": 14,
        "image_file": "14_rosewood.jpg",
        "name_en": "Indian Rosewood",
        "name_ml": "ഈട്ടി / വീട്ടി",
        "translit": "Eeti / Veetti",
        "botanical": "Dalbergia latifolia",
        "family": "Fabaceae",
        "badge": "Supreme Hardwood of the Western Ghats",
        "height": "25 – 40 meters",
        "foliage": "Gently drooping branches with rounded pinnate leaflets",
        "habitat": "Moist deciduous forests of Wayanad, Palakkad & Western Ghats",
        "significance": "Known in Malayalam as Eeti or Veetti, Indian Rosewood is the crown jewel of Kerala's native forest timbers. Its heartwood exhibits a rich purplish-brown hue accented by dark blackish-purple grain lines. Strictly regulated due to its extraordinary commercial and conservation value, it has been the choice material for royal thrones, traditional Kerala temple woodwork, and resonant concert musical instruments."
    },
    {
        "num": 15,
        "image_file": "15_amla.jpg",
        "name_en": "Indian Gooseberry / Amla",
        "name_ml": "നെല്ലി",
        "translit": "Nelli",
        "botanical": "Phyllanthus emblica",
        "family": "Phyllanthaceae",
        "badge": "Sacred Rasayana Tree of Kerala",
        "height": "8 – 18 meters",
        "foliage": "Delicate, feathery light-green bipinnate-like leaves",
        "habitat": "Dry deciduous tracts, foothills & traditional herbal gardens",
        "significance": "Nelli holds a supreme position in Kerala Ayurveda as a divine rejuvenating tonic (Rasayana). It is the prime ingredient in the classical formulation Chyavanaprash and Triphala. Packed with unmatched concentrations of stable Vitamin C and polyphenols, fresh gooseberries are enjoyed with salt and chili or preserved in spiced brine (Uppilitta Nellikka). It is also tied to Adi Shankara's celebrated Kanakadhara Stotram legend."
    },
    {
        "num": 16,
        "image_file": "16_jamun.jpg",
        "name_en": "Jamun / Java Plum",
        "name_ml": "ഞാവൽ",
        "translit": "Njaval",
        "botanical": "Syzygium cumini",
        "family": "Myrtaceae",
        "badge": "Wild Forest & Sacred Grove Tree",
        "height": "15 – 30 meters",
        "foliage": "Dense, glossy dark-green foliage emitting a turpentine aroma",
        "habitat": "Riverbanks, wetlands, sacred kavus & forest edges",
        "significance": "Njaval is an imposing evergreen tree with smooth grayish-white bark, deeply rooted in Indian mythology and Kerala ecology. In the monsoon months, it produces heavy clusters of glossy oval berries that turn from green to deep purplish-black. In Kerala herbal medicine, the seeds and bark are world-renowned for regulating blood sugar levels and soothing digestive inflammation."
    },
    {
        "num": 17,
        "image_file": "17_cashew.jpg",
        "name_en": "Cashew Tree",
        "name_ml": "കശുമാവ്",
        "translit": "Kasumavu",
        "botanical": "Anacardium occidentale",
        "family": "Anacardiaceae",
        "badge": "Historic Cash Crop of Coastal Kerala",
        "height": "8 – 14 meters",
        "foliage": "Broad, sprawling umbrella canopy with leathery oval leaves",
        "habitat": "Coastal laterite plateaus of Kollam, Kannur & Kasaragod",
        "significance": "Introduced by Portuguese traders in the 16th century to prevent coastal soil erosion, the cashew tree became the foundation of Kerala's industrial legacy, establishing Kollam as the 'Cashew Capital of the World'. The tree displays the unusual botanical spectacle of the kidney-shaped nut developing externally suspended beneath a swollen, fragrant, juicy false fruit called the cashew apple (Kashu Manga)."
    },
    {
        "num": 18,
        "image_file": "18_sandalwood.jpg",
        "name_en": "Sandalwood Tree",
        "name_ml": "ചന്ദനം",
        "translit": "Chandanam",
        "botanical": "Santalum album",
        "family": "Santalaceae",
        "badge": "Aromatic Treasure of Marayoor",
        "height": "8 – 15 meters",
        "foliage": "Slender drooping branches with shiny elliptic leaves",
        "habitat": "Rain-shadow scrub forests of Marayoor (Idukki district)",
        "significance": "Kerala is blessed with the world's most fragrant and valuable natural sandalwood forest at Marayoor, guarded rigorously under state forest protection. A hemiparasitic tree that draws nutrients from the roots of neighboring host plants, Chandanam slowly develops heartwood saturated with sweet, woody santalol essential oil. Essential for temple sandal-paste offerings (Kalabham) and classical perfumery."
    },
    {
        "num": 19,
        "image_file": "19_red_sandalwood.jpg",
        "name_en": "Red Sandalwood / Coral Wood",
        "name_ml": "മഞ്ചാടിക്കുരു",
        "translit": "Manjadikkuru",
        "botanical": "Adenanthera pavonina",
        "family": "Fabaceae",
        "badge": "Temple Folklore & Heritage Flora",
        "height": "12 – 20 meters",
        "foliage": "Spreading feathery bipinnate foliage with light shade",
        "habitat": "Homesteads, temple precincts & avenue walkways across Kerala",
        "significance": "Beloved in Malayali childhood folklore, the Manjadi tree produces twisted brown seed pods that rupture open to display brilliant, gleaming scarlet seeds. At the revered Guruvayur Sri Krishna Temple, a giant bronze Uruli filled with Manjadikkuru welcomes devotees, where children immerse their hands to seek divine blessings and intellectual wisdom. The hard red timber is also used for building and ornamental carvings."
    },
    {
        "num": 20,
        "image_file": "20_devil_tree.jpg",
        "name_en": "Blackboard Tree / Devil's Tree",
        "name_ml": "ഏഴിലം പാല",
        "translit": "Ezhilam Pala",
        "botanical": "Alstonia scholaris",
        "family": "Apocynaceae",
        "badge": "Legendary Fragrance & Folklore Tree",
        "height": "20 – 35 meters",
        "foliage": "Tiered horizontal branches with 7 whorled leaves at each node",
        "habitat": "Sacred kavus, temple paths & forest canopies across Kerala",
        "significance": "Named 'Ezhilam' for its characteristic whorls of seven leaves, this tall evergreen tree holds a mythical place in Kerala folklore, traditionally linked to celestial spirits and Yakshis. During late autumn (Thulam), its clusters of greenish-white flowers unleash an intoxicating, pervasive spicy-sweet perfume that wafts across Kerala nights. The light white wood was traditionally used to make school writing slates."
    },
    {
        "num": 21,
        "image_file": "21_ashoka.jpg",
        "name_en": "Ashoka Tree",
        "name_ml": "അശോകം",
        "translit": "Asokam",
        "botanical": "Saraca asoca",
        "family": "Fabaceae",
        "badge": "Sacred Western Ghats Rainforest Flora",
        "height": "8 – 15 meters",
        "foliage": "Lush, drooping flushes of young foliage turning deep glossy green",
        "habitat": "Evergreen stream banks and sacred groves of the Western Ghats",
        "significance": "The true wild Ashoka ('that which removes sorrow') is an endangered rainforest tree of Kerala's Western Ghats. In spring, gorgeous vibrant clusters of fragrant orange-yellow flowers burst directly from its mature woody branches and trunk, deepening to fiery vermilion. In Ayurveda, its bark is the master ingredient in Ashokarishtam, revered for thousands of years for female wellness and hormonal health."
    },
    {
        "num": 22,
        "image_file": "22_ironwood.jpg",
        "name_en": "Indian Ironwood / Nagakeshar",
        "name_ml": "നാഗമരം",
        "translit": "Naga Maram / Nanku",
        "botanical": "Mesua ferrea",
        "family": "Calophyllaceae",
        "badge": "Evergreen Western Ghats Splendor",
        "height": "20 – 30 meters",
        "foliage": "Conical crown with dazzling blood-red young flushes of leaves",
        "habitat": "Tropical wet evergreen forests of Silent Valley and Wayanad",
        "significance": "Naga Maram is renowned for the phenomenal hardness and density of its heavy, deep red heartwood ('Ironwood'). Its young leaf flushes emerge in dazzling cascades of bright pinkish-crimson before turning dark lustrous green. The tree bears large, snowy-white flowers with bright golden centers that emit a divine fragrance. Its fragrant stamens (Nagakeshara) are a vital ingredient in classical Ayurvedic oils and soaps."
    },
    {
        "num": 23,
        "image_file": "23_flame_of_forest.jpg",
        "name_en": "Flame of the Forest / Palash",
        "name_ml": "പ്ലാശ്",
        "translit": "Plasu / Chamatha",
        "botanical": "Butea monosperma",
        "family": "Fabaceae",
        "badge": "Vedic Ritual & Spring Splendor",
        "height": "10 – 18 meters",
        "foliage": "Distinctive trifoliate leathery leaves with rounded leaflets",
        "habitat": "Deciduous scrub tracts, riverbanks & open grasslands",
        "significance": "When Plasu sheds its leaves in late winter, it erupts into an astonishing sea of brilliant vermilion-orange blossoms shaped like parrot beaks, earning its poetic title 'Flame of the Forest'. In Kerala's Vedic traditions, its dry holy twigs (Chamatha) are the indispensable sacred fuel for temple homams and sacrificial fires (Yajnas). The flowers provide natural herbal water colors used during spring festivals."
    },
    {
        "num": 24,
        "image_file": "24_champak.jpg",
        "name_en": "Champak Tree",
        "name_ml": "ചെമ്പകം",
        "translit": "Chembakam",
        "botanical": "Magnolia champaca",
        "family": "Magnoliaceae",
        "badge": "Celestial Fragrance of Kerala Kavus",
        "height": "25 – 35 meters",
        "foliage": "Tall pyramidal canopy with large undulating glossy leaves",
        "habitat": "Temple compounds, village homesteads & moist evergreen tracts",
        "significance": "Immortalized in Malayalam literature, poetry, and classical music, Chembakam is celebrated for its extraordinary heavenly fragrance. Its starry golden-yellow blossoms are worn by Malayali women in their hair and offered to temple deities during daily pujas. The flowers yield precious natural essential oils used in world-famous perfumes ('Joy'), while its fine-grained olive-brown timber is used in traditional woodwork."
    },
    {
        "num": 25,
        "image_file": "25_bamboo.jpg",
        "name_en": "Bamboo",
        "name_ml": "മുള",
        "translit": "Mula / Illi",
        "botanical": "Bambusa vulgaris",
        "family": "Poaceae",
        "badge": "Green Gold of Kerala Riverbanks",
        "height": "15 – 30 meters",
        "foliage": "Soaring cathedral arches with delicate, rustling feathery leaves",
        "habitat": "Riverbanks, canal borders, rural boundaries & foothill valleys",
        "significance": "The giant clumping bamboo is an indispensable pillar of Kerala's village ecology and artisanal heritage. Its strong, flexible, hollow culms line rivers throughout Kerala, providing critical soil erosion defense during heavy monsoon torrents. For generations, Kerala's traditional craftspeople have transformed bamboo into agricultural baskets (Kotta), winnowing trays (Muran), house thatch, scaffoldings, and classical musical flutes."
    }
]

def draw_cover(c):
    # Background deep rich green gradient effect
    c.setFillColor(COLOR_FOREST)
    c.rect(0, 0, PAGE_WIDTH, PAGE_HEIGHT, fill=True, stroke=False)
    
    # Outer decorative gold border
    c.setStrokeColor(COLOR_GOLD)
    c.setLineWidth(2.5)
    c.rect(20, 20, PAGE_WIDTH - 40, PAGE_HEIGHT - 40, fill=False, stroke=True)
    
    # Inner thin border
    c.setStrokeColor(colors.HexColor("#7a9a83"))
    c.setLineWidth(0.8)
    c.rect(26, 26, PAGE_WIDTH - 52, PAGE_HEIGHT - 52, fill=False, stroke=True)
    
    # Top emblem / category header
    c.setFillColor(COLOR_GOLD)
    c.setFont(FONT_BOLD, 12)
    c.drawCentredString(PAGE_WIDTH / 2, 780, "FLORA OF GOD'S OWN COUNTRY")
    
    c.setFont(FONT_REGULAR, 9)
    c.setFillColor(colors.HexColor("#b8d8c3"))
    c.drawCentredString(PAGE_WIDTH / 2, 765, "KERALA BOTANICAL & FORESTRY HERITAGE SERIES")
    
    # Gold decorative separator line
    c.setStrokeColor(COLOR_GOLD)
    c.setLineWidth(1)
    c.line(PAGE_WIDTH / 2 - 120, 755, PAGE_WIDTH / 2 + 120, 755)
    
    # Main Titles
    c.setFont(FONT_BOLD, 38)
    c.setFillColor(COLOR_WHITE)
    c.drawCentredString(PAGE_WIDTH / 2, 705, "TOP 25 TREES")
    
    c.setFont(FONT_BOLD, 42)
    c.setFillColor(COLOR_GOLD)
    c.drawCentredString(PAGE_WIDTH / 2, 655, "OF KERALA")
    
    c.setFont(FONT_BOLD, 13)
    c.setFillColor(COLOR_WHITE)
    c.drawCentredString(PAGE_WIDTH / 2, 620, "A Complete Photographic Field Identification Guide")
    
    c.setFont(FONT_ITALIC, 11)
    c.setFillColor(colors.HexColor("#d5ebd9"))
    c.drawCentredString(PAGE_WIDTH / 2, 602, "Featuring Full-Habitus Tree Photographs (Entire Tree View)")
    
    # Central Feature Card - Table of contents summary
    box_x = 42
    box_y = 115
    box_w = PAGE_WIDTH - 84
    box_h = 465
    
    c.setFillColor(colors.HexColor("#14432a"))
    c.roundRect(box_x, box_y, box_w, box_h, 8, fill=True, stroke=False)
    c.setStrokeColor(COLOR_GOLD)
    c.setLineWidth(1)
    c.roundRect(box_x, box_y, box_w, box_h, 8, fill=False, stroke=True)
    
    # Card Header
    c.setFillColor(COLOR_GOLD)
    c.setFont(FONT_BOLD, 12)
    c.drawString(box_x + 20, box_y + box_h - 26, "FEATURED TREE SPECIES DIRECTORY")
    c.setFont(FONT_REGULAR, 9)
    c.setFillColor(colors.HexColor("#a3c4b0"))
    c.drawRightString(box_x + box_w - 20, box_y + box_h - 26, "25 Full-Page Profiles")
    
    c.setStrokeColor(colors.HexColor("#2a593e"))
    c.line(box_x + 20, box_y + box_h - 35, box_x + box_w - 20, box_y + box_h - 35)
    
    # Two-column directory listing
    col1_x = box_x + 20
    col2_x = box_x + (box_w / 2) + 10
    
    row_height = 31
    for i, t in enumerate(trees_data):
        is_col2 = i >= 13
        cur_x = col2_x if is_col2 else col1_x
        row_idx = (i - 13) if is_col2 else i
        cur_y = box_y + box_h - 60 - (row_idx * row_height)
        
        # Tree number pill
        c.setFillColor(COLOR_GOLD)
        c.roundRect(cur_x, cur_y - 2, 22, 14, 3, fill=True, stroke=False)
        c.setFillColor(COLOR_FOREST)
        c.setFont(FONT_BOLD, 8)
        c.drawCentredString(cur_x + 11, cur_y + 2, f"{t['num']:02d}")
        
        # Names
        c.setFillColor(COLOR_WHITE)
        c.setFont(FONT_BOLD, 9.5)
        c.drawString(cur_x + 28, cur_y + 4, t["name_en"])
        
        c.setFont(FONT_REGULAR, 8)
        c.setFillColor(colors.HexColor("#cbd5ce"))
        c.drawString(cur_x + 28, cur_y - 6, f"{t['translit']} ({t['botanical']})")
    
    # Footer metadata
    c.setFont(FONT_REGULAR, 8.5)
    c.setFillColor(colors.HexColor("#8fa896"))
    c.drawCentredString(PAGE_WIDTH / 2, 75, "Comprehensive Educational Reference  •  Native, Homestead & Forest Trees")
    c.drawCentredString(PAGE_WIDTH / 2, 58, "High-Resolution Image Archive  •  Kerala Biodiversity & Cultural Heritage")
    c.setFont(FONT_BOLD, 9)
    c.setFillColor(COLOR_GOLD)
    c.drawCentredString(PAGE_WIDTH / 2, 40, "2026 EDITION")


def draw_tree_page(c, tree, total_pages):
    # Top banner background (Emerald)
    c.setFillColor(COLOR_FOREST)
    c.rect(0, PAGE_HEIGHT - 90, PAGE_WIDTH, 90, fill=True, stroke=False)
    
    # Gold accent line under header
    c.setStrokeColor(COLOR_GOLD)
    c.setLineWidth(2)
    c.line(0, PAGE_HEIGHT - 90, PAGE_WIDTH, PAGE_HEIGHT - 90)
    
    # Tree number and badge
    header_y = PAGE_HEIGHT - 26
    c.setFillColor(COLOR_GOLD)
    c.roundRect(MARGIN_LEFT, header_y - 3, 72, 16, 3, fill=True, stroke=False)
    c.setFillColor(COLOR_FOREST)
    c.setFont(FONT_BOLD, 9)
    c.drawCentredString(MARGIN_LEFT + 36, header_y + 1.5, f"TREE #{tree['num']:02d} OF 25")
    
    # Category badge
    c.setFillColor(colors.HexColor("#26583d"))
    c.roundRect(MARGIN_LEFT + 80, header_y - 3, 200, 16, 3, fill=True, stroke=False)
    c.setFillColor(COLOR_WHITE)
    c.setFont(FONT_BOLD, 8.5)
    c.drawString(MARGIN_LEFT + 88, header_y + 1.5, tree['badge'])
    
    # Page indicator on top right
    c.setFont(FONT_REGULAR, 8.5)
    c.setFillColor(colors.HexColor("#b3d1be"))
    c.drawRightString(PAGE_WIDTH - MARGIN_RIGHT, header_y + 1.5, f"Kerala Flora Guide  |  Page {tree['num'] + 1} of {total_pages}")
    
    # Tree English Name
    c.setFillColor(COLOR_WHITE)
    c.setFont(FONT_BOLD, 21)
    c.drawString(MARGIN_LEFT, PAGE_HEIGHT - 56, tree['name_en'].upper())
    
    # Subtitle with Malayalam name & botanical info
    c.setFont(FONT_REGULAR, 10.5)
    c.setFillColor(colors.HexColor("#e8f4ed"))
    
    # Render with Nirmala for Malayalam script if available
    sub_text_x = MARGIN_LEFT
    sub_text_y = PAGE_HEIGHT - 75
    
    if HAS_MALAYALAM:
        c.setFont(MALAYALAM_FONT_B, 11)
        c.setFillColor(COLOR_GOLD)
        c.drawString(sub_text_x, sub_text_y, tree['name_ml'])
        ml_width = c.stringWidth(tree['name_ml'], MALAYALAM_FONT_B, 11)
        
        c.setFont(FONT_REGULAR, 10)
        c.setFillColor(COLOR_WHITE)
        rest_text = f"  ({tree['translit']})   •   "
        c.drawString(sub_text_x + ml_width, sub_text_y, rest_text)
        rest_width = c.stringWidth(rest_text, FONT_REGULAR, 10)
        
        c.setFont(FONT_ITALIC, 10)
        c.setFillColor(COLOR_GOLD)
        bot_text = f"{tree['botanical']}"
        c.drawString(sub_text_x + ml_width + rest_width, sub_text_y, bot_text)
        bot_width = c.stringWidth(bot_text, FONT_ITALIC, 10)
        
        c.setFont(FONT_REGULAR, 9.5)
        c.setFillColor(colors.HexColor("#c2dac9"))
        fam_text = f"   •   Family: {tree['family']}"
        c.drawString(sub_text_x + ml_width + rest_width + bot_width, sub_text_y, fam_text)
    else:
        full_sub = f"{tree['translit']}   •   {tree['botanical']}   •   Family: {tree['family']}"
        c.drawString(sub_text_x, sub_text_y, full_sub)
        
    # ==========================================
    # CENTRAL FULL-TREE IMAGE AREA
    # ==========================================
    img_area_top = PAGE_HEIGHT - 100
    img_area_bottom = 205
    img_area_height = img_area_top - img_area_bottom  # ~547 pt!
    img_area_width = CONTENT_WIDTH                    # 525 pt
    
    # Draw an outer matte frame
    c.setFillColor(colors.HexColor("#fafdfb"))
    c.setStrokeColor(COLOR_CARD_BORDER)
    c.setLineWidth(1)
    c.rect(MARGIN_LEFT, img_area_bottom, img_area_width, img_area_height, fill=True, stroke=True)
    
    # Load and scale the image
    img_path = os.path.join("tree_images", tree["image_file"])
    if os.path.exists(img_path):
        try:
            with Image.open(img_path) as im:
                orig_w, orig_h = im.size
                
            # Leave 10pt padding inside the matte frame
            max_w = img_area_width - 16
            max_h = img_area_height - 28 # leave room for caption bar
            
            aspect = orig_w / orig_h
            if max_w / max_h > aspect:
                # Height is the constraint
                draw_h = max_h
                draw_w = max_h * aspect
            else:
                # Width is the constraint
                draw_w = max_w
                draw_h = max_w / aspect
                
            draw_x = MARGIN_LEFT + (img_area_width - draw_w) / 2
            draw_y = img_area_bottom + 22 + (max_h - draw_h) / 2
            
            # Subtle drop shadow / border around the image
            c.setStrokeColor(colors.HexColor("#234832"))
            c.setLineWidth(1.2)
            c.rect(draw_x - 1, draw_y - 1, draw_w + 2, draw_h + 2, fill=False, stroke=True)
            
            # Draw the image
            c.drawImage(img_path, draw_x, draw_y, width=draw_w, height=draw_h, preserveAspectRatio=True)
            
        except Exception as e:
            print(f"Error drawing image {img_path}: {e}")
            c.setFont(FONT_ITALIC, 11)
            c.setFillColor(COLOR_TEXT_MUTED)
            c.drawCentredString(PAGE_WIDTH / 2, img_area_bottom + img_area_height / 2, f"Image not available: {e}")
    else:
        c.setFont(FONT_ITALIC, 11)
        c.setFillColor(COLOR_TEXT_MUTED)
        c.drawCentredString(PAGE_WIDTH / 2, img_area_bottom + img_area_height / 2, "Image not found")
        
    # Bottom image caption bar
    c.setFillColor(COLOR_CARD_BG)
    c.rect(MARGIN_LEFT, img_area_bottom, img_area_width, 18, fill=True, stroke=False)
    c.setStrokeColor(COLOR_CARD_BORDER)
    c.setLineWidth(0.6)
    c.line(MARGIN_LEFT, img_area_bottom + 18, MARGIN_LEFT + img_area_width, img_area_bottom + 18)
    
    c.setFont(FONT_BOLD, 7.5)
    c.setFillColor(COLOR_EMERALD)
    c.drawString(MARGIN_LEFT + 10, img_area_bottom + 5.5, "WHOLE TREE HABITUS")
    c.setFont(FONT_REGULAR, 7.5)
    c.setFillColor(COLOR_TEXT_MUTED)
    c.drawString(MARGIN_LEFT + 120, img_area_bottom + 5.5, "|  Full standing profile showing complete canopy, trunk architecture & base")
    c.drawRightString(MARGIN_LEFT + img_area_width - 10, img_area_bottom + 5.5, "Authentic Field Photography")
    
    # ==========================================
    # BOTTOM INFORMATION CARD
    # ==========================================
    card_y = 35
    card_h = 160
    card_w = CONTENT_WIDTH
    
    # Card Background
    c.setFillColor(COLOR_CARD_BG)
    c.roundRect(MARGIN_LEFT, card_y, card_w, card_h, 6, fill=True, stroke=False)
    c.setStrokeColor(COLOR_CARD_BORDER)
    c.setLineWidth(1)
    c.roundRect(MARGIN_LEFT, card_y, card_w, card_h, 6, fill=False, stroke=True)
    
    # Top 3 Attribute Badges Grid
    badge_y = card_y + card_h - 32
    col_w = (card_w - 24) / 3
    
    attrs = [
        ("TYPICAL HEIGHT", tree["height"], "📏"),
        ("FOLIAGE & CROWN", tree["foliage"], "🌿"),
        ("HABITAT IN KERALA", tree["habitat"], "📍")
    ]
    
    for i, (label, val, icon) in enumerate(attrs):
        bx = MARGIN_LEFT + 8 + (i * (col_w + 4))
        c.setFillColor(COLOR_WHITE)
        c.roundRect(bx, badge_y - 2, col_w, 28, 4, fill=True, stroke=False)
        c.setStrokeColor(colors.HexColor("#d5e5db"))
        c.setLineWidth(0.6)
        c.roundRect(bx, badge_y - 2, col_w, 28, 4, fill=False, stroke=True)
        
        c.setFont(FONT_BOLD, 6.5)
        c.setFillColor(COLOR_JADE)
        c.drawString(bx + 6, badge_y + 16, f"{icon}  {label}")
        
        c.setFont(FONT_REGULAR, 7.5)
        c.setFillColor(COLOR_TEXT_DARK)
        # Truncate if too long for box
        val_str = val if len(val) < 42 else val[:39] + "..."
        c.drawString(bx + 6, badge_y + 4, val_str)
        
    # Divider line
    c.setStrokeColor(colors.HexColor("#cbe0d3"))
    c.setLineWidth(0.8)
    c.line(MARGIN_LEFT + 12, card_y + card_h - 42, MARGIN_LEFT + card_w - 12, card_y + card_h - 42)
    
    # Detailed Description Heading
    c.setFont(FONT_BOLD, 8.5)
    c.setFillColor(COLOR_FOREST)
    c.drawString(MARGIN_LEFT + 12, card_y + card_h - 55, "SIGNIFICANCE, IDENTIFICATION & USES IN KERALA:")
    
    # Description Body Paragraph with Platypus Paragraph for crisp auto-wrapping
    style = ParagraphStyle(
        name="TreeDesc",
        fontName=FONT_REGULAR,
        fontSize=8.5,
        leading=12,
        textColor=COLOR_TEXT_DARK
    )
    p = Paragraph(tree["significance"], style)
    p_w, p_h = p.wrap(card_w - 24, 85)
    p.drawOn(c, MARGIN_LEFT + 12, card_y + 12)
    
    # ==========================================
    # FOOTER
    # ==========================================
    c.setFont(FONT_REGULAR, 7.5)
    c.setFillColor(COLOR_TEXT_MUTED)
    c.drawString(MARGIN_LEFT, 20, "Top 25 Trees of Kerala  |  Complete Visual & Botanical Guide")
    c.drawRightString(PAGE_WIDTH - MARGIN_RIGHT, 20, f"Page {tree['num'] + 1} of {total_pages}")


def main():
    output_pdf = "Kerala_Top_25_Trees.pdf"
    print(f"Creating PDF: {output_pdf}...")
    
    c = canvas.Canvas(output_pdf, pagesize=A4)
    c.setTitle("Top 25 Trees of Kerala - Complete Visual Guide")
    c.setAuthor("Kerala Botanical Field Series")
    c.setSubject("Photographic identification guide of top 25 trees in Kerala showing full tree habitus")
    
    total_pages = len(trees_data) + 1  # 1 cover + 25 tree profiles = 26 pages
    
    # Page 1: Cover Page
    print("Generating Cover Page...")
    draw_cover(c)
    c.showPage()
    
    # Pages 2 to 26: Individual Tree Pages
    for t in trees_data:
        print(f"Generating Page {t['num'] + 1}: {t['name_en']}...")
        draw_tree_page(c, t, total_pages)
        c.showPage()
        
    c.save()
    print(f"\nPDF successfully generated: {output_pdf}")
    print(f"File size: {os.path.getsize(output_pdf) / (1024 * 1024):.2f} MB")

if __name__ == "__main__":
    main()

package app.nexusvpn.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** Landmark silhouettes on a 100 x 50 board whose ground is y = 50. */
private val LANDMARKS = mapOf(
    // Windmill and canal houses
    "NL" to "M5 50V34L11 27L17 34V50Z M19 50V30L25 23L31 30V50Z M33 50V36L39 31L45 36V50Z M62 50L67 24H77L82 50Z M66 24L72 17L78 24Z M71 19L53 3L56 1L73 18Z M73 18L90 1L93 3L75 20Z M73 20L92 37L89 39L71 22Z M71 22L55 39L52 37L69 20Z",
    // Statue of Liberty and towers
    "US" to "M8 50V28H18V50Z M20 50V18L25 12L30 18V50Z M32 50V32H42V50Z M58 50V42H62V36H78V42H82V50Z M65 36L68 18H73L76 36Z M67 17A3.5 3.5 0 1 1 74 17A3.5 3.5 0 1 1 67 17Z M73 21L80 6L83 7L76 24Z M79 6L82 0L84 6Z M66 13L63 8L68 11L70 6L72 11L77 8L74 14Z",
    // Brandenburg Gate
    "DE" to "M14 50V22H86V50H79V27H72V50H65V27H58V50H53V27H47V50H42V27H35V50H28V27H21V50Z M18 22V17H82V22Z M40 17V12H60V17Z M44 12L47 4L50 10L53 4L56 12Z",
    // Big Ben
    "GB" to "M10 50V36H16V31H20V36H26V31H30V36H55V50Z M62 50V16H76V50Z M60 16V8H78V16Z M62 8L69 0L76 8Z M80 50V36H92V50Z",
    // Eiffel Tower
    "FR" to "M30 50Q45 34 47 0H53Q55 34 70 50H60Q50 34 40 50Z M42 28H58V31H42Z M38 39H62V42H38Z",
    // Mosque
    "TR" to "M14 50V8L17 2L20 8V50Z M80 50V8L83 2L86 8V50Z M28 50V34H72V50Z M32 34Q32 16 50 14Q68 16 68 34Z M49 14V7H51V14Z",
    // Burj Khalifa
    "AE" to "M45 50V30H47V18H49V0H51V12H53V24H55V50Z M20 50V30L28 22V50Z M66 50Q84 40 74 14Q92 30 86 50Z",
    // Fuji and torii
    "JP" to "M2 50L30 18H40L68 50Z M70 20H98L96 25H72Z M75 25H79V50H75Z M89 25H93V50H89Z M73 30H95V33H73Z",
    // Marina Bay Sands
    "SG" to "M28 50L31 16H39L40 50Z M46 50L47 16H55L56 50Z M62 50L63 16H71L74 50Z M22 15Q50 8 86 11L78 16H26Z",
    // CN Tower
    "CA" to "M46 50L49 20H44L46 15H49V0H51V15H54L56 20H51L54 50Z M14 50V32H24V50Z M26 50V26H34V50Z M66 50Q68 30 82 30Q92 34 92 50Z",
    // Cathedral
    "FI" to "M22 50V32H78V50Z M42 32V22H58V32Z M43 22Q43 10 50 9Q57 10 57 22Z M49 9V2H51V9Z M26 32V27Q31 18 36 27V32Z M64 32V27Q69 18 74 27V32Z",
    // Old town gables
    "SE" to "M12 50V24L19 14L26 24V50Z M28 50V28H31V22H35V16L39 22H43V28H46V50Z M48 50V20L56 10L64 20V50Z M66 50V30Q74 16 82 30V50Z",
    // Alps
    "CH" to "M2 50L28 18L38 30L56 2L66 24L74 18L98 50Z",
    // Colosseum
    "IT" to "M16 50V18H60V26H74V34H84V50H76V42Q72 36 68 42V50H60V42Q56 36 52 42V50H44V42Q40 36 36 42V50H28V42Q24 36 20 42V50Z",
    // Sagrada Familia
    "ES" to "M28 50V22L32 6L36 22V50Z M40 50V16L44 0L48 16V50Z M52 50V16L56 0L60 16V50Z M64 50V22L68 6L72 22V50Z M36 50V34H64V50Z",
    // Saint Basil's
    "RU" to "M42 50V24H58V50Z M42 24Q36 14 50 3Q64 14 58 24Z M22 50V32H34V50Z M22 32Q18 24 28 16Q38 24 34 32Z M66 50V32H78V50Z M66 32Q62 24 72 16Q82 24 78 32Z",
    // Taj Mahal
    "IN" to "M10 50V14H14V50Z M86 50V14H90V50Z M26 50V30H74V50Z M36 30Q30 14 50 5Q70 14 64 30Z",
    // Skyline
    "HK" to "M10 50V28H18V50Z M20 50V14L30 4V50Z M33 50V22H42V50Z M45 50V8H49V2H51V8H55V50Z M58 50V26L70 18V50Z M73 50V32H86V50Z",
    // Palace of Culture
    "PL" to "M28 50V32H38V20H45V12H48L50 0L52 12H55V20H62V32H72V50Z",
    // Vienna cathedral
    "AT" to "M20 50V32L40 18L60 32V50Z M64 50V26H68L71 0L74 26H78V50Z",
)

/** Draws the country's landmark faintly on the right side, leaving room for the signal bars. */
internal fun Modifier.landmark(country: String?): Modifier {
    val data = LANDMARKS[country?.uppercase()] ?: return this
    return drawWithCache {
        val path = PathParser().parsePathString(data).toPath()
        val unit = minOf(size.height * 1.15f / 50f, size.width * 0.4f / 100f)
        val brush = Brush.verticalGradient(listOf(Color(0xFF9AA8FF), Color(0xFF6A2CFF)), 0f, 50f)
        onDrawBehind {
            translate(size.width - 100f * unit - 70.dp.toPx(), size.height - 50f * unit) {
                scale(unit, unit, pivot = androidx.compose.ui.geometry.Offset.Zero) {
                    drawPath(path, brush, alpha = 0.42f)
                }
            }
        }
    }
}

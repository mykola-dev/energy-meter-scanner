package ds.meterscanner.ui.main

import androidx.compose.foundation.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object MeterLayout {
    val screen = 16.dp
    val section = 12.dp
    val compact = 8.dp
    val controlHeight = 54.dp
    val photoWidth = 92.dp
    const val photoAspect = 3.6f
}

private val meterTypography = Typography(
    headlineMedium = TextStyle(fontWeight = FontWeight.Bold, fontSize = 28.sp, letterSpacing = (-0.8).sp, lineHeight = 32.sp),
    headlineLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 34.sp, letterSpacing = (-0.9).sp, lineHeight = 38.sp, fontFeatureSettings = "tnum"),
    titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 19.sp, lineHeight = 24.sp, fontFeatureSettings = "tnum"),
    labelLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
)
private val meterShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp)
)

val accent: Color @Composable get() = MaterialTheme.colorScheme.primary
val subtle: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant

@Composable
fun MeterTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val colors = if (dark) darkColorScheme(
        primary = MeterPalette.lime, onPrimary = MeterPalette.forest,
        background = Color(0xff0c1715), surface = Color(0xff192b26),
        onBackground = Color(0xffe9f6ee), onSurface = Color(0xffe9f6ee),
        surfaceVariant = Color(0xff243f36), onSurfaceVariant = Color(0xffabc3b8),
        secondaryContainer = MeterPalette.lime, onSecondaryContainer = MeterPalette.forest,
        outlineVariant = Color(0xff314a41), tertiary = Color(0xffffb379)
    ) else lightColorScheme(
        primary = Color(0xff046856), background = Color(0xfff3f5f0), surface = Color.White,
        onBackground = Color(0xff112721), onSurface = Color(0xff112721),
        surfaceVariant = Color(0xffdcece2), onSurfaceVariant = Color(0xff51685e),
        secondaryContainer = MeterPalette.lime, onSecondaryContainer = MeterPalette.forest,
        outlineVariant = Color(0xffdae4dc), tertiary = Color(0xffa4471a)
    )
    MaterialTheme(colorScheme = colors, typography = meterTypography, shapes = meterShapes, content = content)
}

@Composable
fun Heading(title: String, back: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min=MeterLayout.controlHeight),verticalAlignment = Alignment.CenterVertically) {
        if (back != null) IconButton(back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack,tr("Назад","Back")) }
        Text(title,Modifier.weight(1f),style = MaterialTheme.typography.headlineMedium)
        actions()
    }
}

@Composable
fun Primary(text: String, enabled: Boolean = true, click: () -> Unit) {
    Button(click,Modifier.fillMaxWidth().heightIn(min=MeterLayout.controlHeight),enabled,
        colors=ButtonDefaults.buttonColors(containerColor=MeterPalette.lime,contentColor=MeterPalette.forest)) {
        Text(text,fontSize=17.sp,fontWeight=FontWeight.Bold)
    }
}

// CSS source: docs/rethink/meter.css
object MeterPalette {
    val lime=Color(0xff9fe870)
    val forest=Color(0xff163300)
    val panel=Color(0xff102d27)
    val mutedOnPanel=Color(0xffc8dfd6)
}

@Composable
fun InstrumentScale() {
    Canvas(Modifier.fillMaxWidth().height(18.dp)) {
        for(i in 0..40) {
            val x=size.width*i/40
            drawLine(if(i%5==0) MeterPalette.lime else MeterPalette.mutedOnPanel.copy(alpha=.48f),
                Offset(x,size.height),Offset(x,if(i%5==0) 0f else size.height*.62f),1.dp.toPx())
        }
    }
}

@Composable
fun Segments(labels:List<String>, selected:Int, filled:Boolean=true, choose:(Int)->Unit) {
    Surface(color=if(filled) MaterialTheme.colorScheme.surface else Color.Transparent,shape=CircleShape) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal=3.dp),
            horizontalArrangement=Arrangement.spacedBy(2.dp,Alignment.CenterHorizontally)) {
            labels.forEachIndexed { i,label ->
                val active=i==selected
                Surface(onClick={choose(i)},shape=CircleShape,
                    modifier=Modifier.heightIn(min=44.dp).widthIn(min=48.dp),
                    color=if(!active) Color.Transparent else if(filled) MeterPalette.panel else MaterialTheme.colorScheme.surfaceVariant) {
                    Box(Modifier.padding(horizontal=if(filled) 16.dp else 7.dp),contentAlignment=Alignment.Center) {
                        Text(label,color=if(active && filled) MeterPalette.lime else if(active) accent else subtle,
                            fontSize=if(filled) 15.sp else 14.sp,fontWeight=if(active) FontWeight.Bold else FontWeight.Medium)
                    }
                }
            }
        }
    }
}

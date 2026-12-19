package ds.meterscanner.ui.main

import androidx.compose.foundation.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import ds.meterscanner.R
import androidx.compose.ui.res.painterResource
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.RectangleShape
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
    val touch = 48.dp
    val actionPadding = PaddingValues(horizontal=16.dp,vertical=12.dp)
    val section = 12.dp
    val compact = 8.dp
    val controlHeight = 52.dp
    val photoWidth = 76.dp
    const val photoAspect = 3.6f
}

private val meterTypography = Typography(
    headlineMedium = TextStyle(fontFeatureSettings = "tnum", fontWeight = FontWeight.Bold, fontSize = 26.sp, letterSpacing = (-0.8).sp, lineHeight = 32.sp),
    headlineLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 30.sp, letterSpacing = (-0.9).sp, lineHeight = 38.sp, fontFeatureSettings = "tnum"),
    titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 24.sp, fontFeatureSettings = "tnum"),
    bodyMedium = TextStyle(fontSize=14.sp,lineHeight=20.sp,fontFeatureSettings="tnum"),
    labelLarge = TextStyle(fontFeatureSettings = "tnum", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
)
private val meterShapes = Shapes(
    extraSmall = RoundedCornerShape(0.dp),
    small = RoundedCornerShape(0.dp),
    medium = RoundedCornerShape(0.dp),
    large = RoundedCornerShape(0.dp),
    extraLarge = RoundedCornerShape(0.dp)
)

val accent: Color @Composable get() = MaterialTheme.colorScheme.primary
val subtle: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant

@Composable
fun MeterTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val colors = if (dark) darkColorScheme(
        primary = MeterPalette.lime, onPrimary = MeterPalette.forest,
        background = Color(0xff10150e), surface = Color(0xff20271d),
        onBackground = Color(0xffe9f6ee), onSurface = Color(0xffe9f6ee),
        surfaceVariant = Color(0xff32432a), onSurfaceVariant = Color(0xffbdcbb4),
        secondaryContainer = MeterPalette.lime, onSecondaryContainer = MeterPalette.forest,
        outlineVariant = Color(0xff42503b), tertiary = Color(0xffff996d)
    ) else lightColorScheme(
        primary = Color(0xff39671b), background = Color(0xfff2f5f2), surface = Color.White,
        onBackground = Color(0xff192314), onSurface = Color(0xff192314),
        surfaceVariant = Color(0xffe4efd7), onSurfaceVariant = Color(0xff51685e),
        secondaryContainer = MeterPalette.lime, onSecondaryContainer = MeterPalette.forest,
        outlineVariant = Color(0xffdae4dc), tertiary = Color(0xffad370e)
    )
    MaterialTheme(colorScheme = colors, typography = meterTypography, shapes = meterShapes, content = content)
}

@Composable
fun Heading(title: String, back: (() -> Unit)? = null, wideActions: Boolean = false, actions: @Composable RowScope.() -> Unit = {}) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stacked = wideActions && maxWidth.value / LocalDensity.current.fontScale < 325
        @Composable fun RowScope.Title() {
            if (back!=null) IconButton(back,shape=RectangleShape) { Icon(Icons.AutoMirrored.Outlined.ArrowBack,tr("Назад","Back")) }
            Text(title,Modifier.weight(1f),style=MaterialTheme.typography.headlineMedium)
            if(LocalDemo.current && back==null) {
                Text(tr("ДЕМО","DEMO"),Modifier.padding(horizontal=4.dp)
                    .background(MaterialTheme.colorScheme.surfaceVariant,RoundedCornerShape(0.dp))
                    .padding(horizontal=8.dp,vertical=4.dp),color=accent,fontSize=10.sp,
                    lineHeight=14.sp,fontWeight=FontWeight.Bold)
            }
        }
        Column {
            Row(Modifier.fillMaxWidth().heightIn(min=56.dp),verticalAlignment=Alignment.CenterVertically) {
                Title()
                if(!stacked) actions()
            }
            if(stacked) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End,
                verticalAlignment=Alignment.CenterVertically, content=actions)
        }
    }
}

@Composable
fun Primary(text: String, enabled: Boolean = true, click: () -> Unit) {
    Button(click,Modifier.fillMaxWidth().heightIn(min=MeterLayout.controlHeight),enabled,shape=RectangleShape,contentPadding=MeterLayout.actionPadding,
        colors=ButtonDefaults.buttonColors(containerColor=MeterPalette.orange,contentColor=Color.Black)) {
        Text(text,fontSize=16.sp,fontWeight=FontWeight.SemiBold)
    }
}

@Composable
fun MeterTextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentPadding: PaddingValues = ButtonDefaults.TextButtonContentPadding,
    content: @Composable RowScope.() -> Unit
) = TextButton(onClick, modifier, enabled, shape=RectangleShape, contentPadding=contentPadding, content=content)

object MeterPalette {
    val green=Color(0xff7cb342)
    val orange=Color(0xffe64a19)
    val lime=Color(0xffb3df79)
    val forest=Color(0xff163300)
    val panel=Color(0xff203916)
    val mutedOnPanel=Color(0xffd3e2c7)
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
    val measure=rememberTextMeasurer()
    val dark=isSystemInDarkTheme()
    val style=MaterialTheme.typography.labelLarge.copy(fontSize=if(filled) 14.sp else 13.sp)
    val density=LocalDensity.current
    Surface(color=if(filled) MaterialTheme.colorScheme.surface else Color.Transparent, shape=MaterialTheme.shapes.medium) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(if(filled) 4.dp else 0.dp)) {
            val widths=labels.map { label ->
                val text=measure.measure(label,style.copy(fontWeight=FontWeight.Bold),maxLines=1).size.width
                with(density) { (text.toDp()+if(filled) 24.dp else 14.dp).coerceAtLeast(MeterLayout.touch) }
            }
            val columns=if(widths.sumOf { it.value.toDouble() }+2*(labels.size-1)<=maxWidth.value)
                labels.size else (labels.size+1)/2
            Column(Modifier.fillMaxWidth().selectableGroup(),verticalArrangement=Arrangement.spacedBy(2.dp)) {
                labels.indices.chunked(columns).forEach { indices ->
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(2.dp)) {
                        indices.forEach { i ->
                            val active=i==selected
                            Surface(onClick={ choose(i) },shape=RoundedCornerShape(0.dp),
                                modifier=Modifier.weight(widths[i].value).fillMaxHeight().heightIn(min=MeterLayout.touch)
                                    .semantics { this.selected=active; role=Role.Tab },
                                color=if(!active) Color.Transparent else if(filled && dark) MeterPalette.lime else if(filled) MeterPalette.panel else MaterialTheme.colorScheme.surfaceVariant) {
                                Box(Modifier.padding(horizontal=6.dp,vertical=8.dp),contentAlignment=Alignment.Center) {
                                    Text(labels[i],style=style,textAlign=TextAlign.Center,
                                        color=if(active && filled && dark) MeterPalette.forest else if(active && filled) MeterPalette.lime else if(active) accent else subtle,
                                        fontWeight=if(active) FontWeight.Bold else FontWeight.Medium)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

val LocalDemo = staticCompositionLocalOf { false }

@Composable
fun Glyph(id:Int, description:String?=null, size:Int=22) {
    Icon(painterResource(id),description,Modifier.size(size.dp))
}

@Composable
fun SectionLabel(icon:Int, label:String) {
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        Glyph(icon,size=19)
        Text(label,style=MaterialTheme.typography.titleMedium)
    }
}

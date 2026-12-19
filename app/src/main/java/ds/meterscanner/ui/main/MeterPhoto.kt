package ds.meterscanner.ui.main

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage

@Composable
fun MeterPhoto(model: Any?, sample: Double?, modifier: Modifier, compact: Boolean = false) {
    val shape = if (compact) MaterialTheme.shapes.small else MaterialTheme.shapes.medium
    Box(modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center) {
        when {
            model != null -> key(model) {
                var attempt by remember { mutableIntStateOf(0) }
                var loading by remember { mutableStateOf(true) }
                var error by remember { mutableStateOf(false) }
                key(attempt) {
                    AsyncImage(model, tr("Фото лічильника", "Meter photo"), Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit,
                        onSuccess = { loading=false; error=false },
                        onError = { loading=false; error=true })
                }
                if (loading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth=2.dp)
                if (error) {
                    if (compact) Icon(Icons.Outlined.Refresh, tr("Фото не завантажилося","Photo unavailable"))
                    else MeterTextButton({ loading=true; error=false; attempt++ }) {
                        Icon(Icons.Outlined.Refresh, null)
                        Text(tr(" Повторити завантаження"," Retry photo"))
                    }
                }
            }
            sample != null -> DemoRegister(sample,compact)
            else -> Text("—",color=subtle)
        }
    }
}

@Composable
private fun DemoRegister(value:Double, compact:Boolean) {
    val digits=value.toLong().toString().padStart(5,'0')
    val gradient=remember { Brush.verticalGradient(listOf(Color(0xff10191b), Color(0xff3e4849), Color(0xff101719))) }
    Row(Modifier.fillMaxSize().background(Color(0xff101819)).semantics {
        contentDescription=tr("Ілюстрація лічильника","Sample register")
    }.padding(if(compact) 2.dp else 7.dp),
        horizontalArrangement=Arrangement.spacedBy(if(compact) 1.dp else 4.dp)) {
        digits.forEach { digit ->
            Box(Modifier.weight(1f).fillMaxHeight().background(gradient), contentAlignment=Alignment.Center) {
                val size=with(LocalDensity.current) { (if(compact) 16.dp else 46.dp).toSp() }
                Text(digit.toString(), fontFamily=FontFamily.Monospace, fontSize=size, lineHeight=size,
                    color=Color(0xfffffaf0), fontWeight=FontWeight.Bold)
            }
        }
    }
}

@Composable
fun PhotoViewer(model: Any?, sample: Double?, close: () -> Unit) {
    Dialog(close,properties=DialogProperties(usePlatformDefaultWidth=false)) {
        var scale by remember { mutableFloatStateOf(1f) }
        var offset by remember { mutableStateOf(Offset.Zero) }
        var size by remember { mutableStateOf(IntSize.Zero) }
        val state=rememberTransformableState { zoom,pan,_ ->
            scale=(scale*zoom).coerceIn(1f,6f)
            val bound=size.width*(scale-1)/2
            val yBound=(size.width*scale/MeterLayout.photoAspect-size.height).coerceAtLeast(0f)/2
            offset=Offset((offset.x+pan.x).coerceIn(-bound,bound),(offset.y+pan.y).coerceIn(-yBound,yBound))
        }
        Box(Modifier.fillMaxSize().background(Color.Black).onSizeChanged {size=it}.transformable(state),
            contentAlignment=Alignment.Center) {
            MeterPhoto(model,sample,Modifier.fillMaxWidth().aspectRatio(MeterLayout.photoAspect).graphicsLayer {
                scaleX=scale; scaleY=scale
                translationX=offset.x; translationY=offset.y
            })
            IconButton(close,Modifier.align(Alignment.TopEnd).systemBarsPadding().padding(12.dp).size(48.dp),
                shape=MaterialTheme.shapes.small, colors=IconButtonDefaults.iconButtonColors(containerColor=Color.White.copy(alpha=.15f))) {
                Icon(Icons.Outlined.Close,tr("Закрити","Close"),tint=Color.White)
            }
            if (sample!=null) Text(tr("ДЕМО · ілюстрація","DEMO · illustration"),
                Modifier.align(Alignment.BottomCenter).padding(24.dp),color=Color.White)
        }
    }
}

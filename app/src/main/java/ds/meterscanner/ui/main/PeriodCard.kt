package ds.meterscanner.ui.main

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ds.meterscanner.R
import ds.meterscanner.domain.analytics.*
import java.time.Duration
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.round

private const val pageSize = 6

@Composable
private fun Arrows(previous: (() -> Unit)?, next: (() -> Unit)?) {
    val colors = IconButtonDefaults.filledTonalIconButtonColors(
        containerColor = MaterialTheme.colorScheme.surfaceVariant, contentColor = accent
    )
    FilledTonalIconButton({ previous?.invoke() }, Modifier.size(48.dp), enabled = previous != null, colors = colors, shape=MaterialTheme.shapes.small) {
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, tr("Назад","Previous"))
    }
    Spacer(Modifier.width(4.dp))
    FilledTonalIconButton({ next?.invoke() }, Modifier.size(48.dp), enabled = next != null, colors = colors, shape=MaterialTheme.shapes.small) {
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, tr("Далі","Next"))
    }
}

/** The header and its rows share a single clipped surface. Bound composition on long seasons. */
@Composable
private fun Disclosure(
    label: String, icon: Int, count: Int, expanded: Boolean,
    toggle: () -> Unit, row: @Composable (Int) -> Unit
) {
    val angle by animateFloatAsState(if(expanded) 180f else 0f, label="Disclosure")
    val state = if(expanded) tr("Розгорнуто","Expanded") else tr("Згорнуто","Collapsed")
    Surface(shape=MaterialTheme.shapes.medium, color=MaterialTheme.colorScheme.background) {
        Column {
            Surface(
                onClick=toggle, modifier=Modifier.fillMaxWidth().semantics { stateDescription=state },
                shape=MaterialTheme.shapes.medium,
                color=if(expanded) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent,
                contentColor=accent
            ) {
                Row(Modifier.heightIn(min=52.dp).padding(horizontal=12.dp,vertical=12.dp),
                    verticalAlignment=Alignment.CenterVertically, horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    Glyph(icon,size=20)
                    Text(label,Modifier.weight(1f),style=MaterialTheme.typography.labelLarge)
                    Text(count.toString(),style=MaterialTheme.typography.labelLarge)
                    Icon(Icons.Outlined.KeyboardArrowDown,null,Modifier.size(20.dp).rotate(angle))
                }
            }
            if(expanded) {
                var page by rememberSaveable(count) { mutableIntStateOf(0) }
                val first = page * pageSize
                val limit = minOf(count,first+pageSize)
                for(i in first until limit) {
                    if(i != first) HorizontalDivider(Modifier.padding(horizontal=12.dp))
                    row(i)
                }
                if(count>pageSize) {
                    HorizontalDivider(Modifier.padding(horizontal=12.dp))
                    Row(Modifier.padding(start=12.dp,end=8.dp,top=8.dp,bottom=8.dp),
                        verticalAlignment=Alignment.CenterVertically) {
                        Text("${first+1}–$limit / $count",Modifier.weight(1f),color=subtle)
                        Arrows(if(page>0) ({ page-- }) else null, if(limit<count) ({ page++ }) else null)
                    }
                }
            }
        }
    }
}

@Composable
internal fun PeriodCard(
    b: Bucket, step: Step, metric: ChartMetric, zone: ZoneId, unit: String,
    correction: Boolean, temperature: Boolean, start: Long, end: Long,
    previous: (() -> Unit)?, next: (() -> Unit)?, open: (String) -> Unit, reveal: () -> Unit
) {
    val meter=metric==ChartMetric.METER
    val compact=androidx.compose.ui.platform.LocalDensity.current.fontScale>1.15f
    var panel by rememberSaveable(b.start,step,metric,start,end) { mutableIntStateOf(0) }
    fun toggle(which:Int) {
        panel=if(panel==which) 0 else which
        if(panel!=0) reveal()
    }
    Surface(Modifier.fillMaxWidth(),shape=MaterialTheme.shapes.large) {
        Column(Modifier.padding(12.dp)) {
            Row(Modifier.fillMaxWidth().padding(start=8.dp), verticalAlignment=Alignment.CenterVertically) {
                Text(b.title(step,zone).replaceFirstChar { it.titlecase() },
                    Modifier.weight(1f).padding(end=8.dp),style=MaterialTheme.typography.titleMedium)
                Arrows(previous,next)
            }
            Column(Modifier.fillMaxWidth().padding(horizontal=8.dp,vertical=12.dp),
                verticalArrangement=Arrangement.spacedBy(4.dp)) {
                Text(if(meter) tr("На лічильнику","Meter reading") else step.caption(),
                    color=subtle,style=MaterialTheme.typography.labelLarge)
                FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,
                    verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    Text(b.display(metric,unit),Modifier.align(Alignment.CenterVertically).padding(end=8.dp),
                        style=MaterialTheme.typography.headlineMedium)
                    if(temperature && b.temperature!=null) {
                        Row(Modifier.align(Alignment.CenterVertically),verticalAlignment=Alignment.CenterVertically) {
                            Glyph(R.drawable.journal_temp,size=18)
                            Text(" "+(round(b.temperature*10)/10).fmt()+" °C",style=MaterialTheme.typography.labelLarge)
                        }
                    }
                }
                CompositionLocalProvider(LocalContentColor provides subtle, LocalTextStyle provides MaterialTheme.typography.bodyMedium) {
                    if(meter) {
                        if(correction && b.closing!=metric.value(b))
                            Text(tr("З поправкою","Adjusted")+" · "+(b.closing?.fmt(unit) ?: "—")+" $unit")
                    } else {
                        if(b.incomplete && step!=Step.READING) {
                            val a=maxOf(b.start,start,b.sources.first().reading.time)
                            val z=minOf(b.end,end,b.sources.last().reading.time)
                            val format=if(step==Step.DAY) "HH:mm" else if(compact) "dd.MM.yy" else "dd MMM yy"
                            val finish=if(step!=Step.DAY && z.local(zone).toLocalTime()==LocalTime.MIDNIGHT) z-1 else z
                            Text(tr("Частково","Partial")+" · "+a.label(zone,format)+" – "+finish.label(zone,format))
                        }
                        val average=b.daily
                        if(step!=Step.DAY && average!=null && !b.gap)
                            Text(tr("У середньому","Daily average")+" · "+average.dailyText(unit)+" $unit"+tr("/добу","/day"))
                        if(b.split && b.amount!=null) {
                            val days=Duration.ofMillis(b.longestSplitMs).toDays()
                            if(days>=7) Text(tr("Найдовша пауза між замірами","Longest reading gap")+" · $days "+tr("дн.","days"))
                            else Text(tr("Розподілено між замірами","Interpolated between readings"))
                        }
                        if(b.gap) Text(tr("Частина витрати невідома","Missing consumption data"))
                        else if(b.corrected) Text(tr("З поправкою","Adjusted"))
                        if(b.provisional) Text(tr("Попередня оцінка","Provisional estimate"))
                    }
                }
            }
            Disclosure(tr("Вихідні заміри","Source readings"),R.drawable.journal_history,
                b.sources.size,panel==1,{ toggle(1) }) { i ->
                val p=b.sources[i]
                Surface(onClick={ open(p.reading.id) },color=Color.Transparent) {
                    Row(Modifier.fillMaxWidth().heightIn(min=60.dp).padding(12.dp),
                        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(p.reading.time.label(zone,if(compact) "dd.MM.yy" else "dd MMM yyyy"),style=MaterialTheme.typography.bodyMedium)
                            Text(p.reading.time.label(zone,"HH:mm"),style=MaterialTheme.typography.bodySmall,color=subtle)
                        }
                        Column(Modifier.weight(1f),horizontalAlignment=Alignment.End) {
                            Text(p.reading.value.fmt(unit)+" $unit",style=MaterialTheme.typography.labelLarge)
                            if(p.corrected) {
                                Text("${p.raw?.signed(unit)} → ${p.delta?.signed(unit) ?: "—"}",color=subtle,fontSize=12.sp)
                                Text("Δ ${p.offset.signed(unit)}",color=subtle,fontSize=12.sp)
                            }
                        }
                        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight,tr("Відкрити замір","Open reading"),
                            Modifier.size(18.dp),tint=subtle)
                    }
                }
            }
            if(!meter && b.parts.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Disclosure(tr("Розрахунок","Consumption breakdown"),R.drawable.journal_table,
                    b.parts.size,panel==2,{ toggle(2) }) { i ->
                    val part=b.parts[i]
                    Row(Modifier.fillMaxWidth().padding(12.dp),verticalAlignment=Alignment.CenterVertically,
                        horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1.25f)) {
                            Text(part.start.label(zone,"dd MMM · HH:mm"),style=MaterialTheme.typography.bodySmall)
                            Text(part.end.label(zone,"dd MMM · HH:mm"),style=MaterialTheme.typography.bodySmall,color=subtle)
                        }
                        Text((if(part.estimated) "≈ " else "")+part.amount.fmt(unit)+" $unit",
                            Modifier.weight(1f),style=MaterialTheme.typography.labelLarge,
                            textAlign=androidx.compose.ui.text.style.TextAlign.End)
                    }
                }
            }
        }
    }
}

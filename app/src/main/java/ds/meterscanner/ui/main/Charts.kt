package ds.meterscanner.ui.main

import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import ds.meterscanner.R
import ds.meterscanner.db.model.Snapshot
import ds.meterscanner.domain.analytics.*
import ds.meterscanner.domain.analytics.ChartMetric.*
import ds.meterscanner.domain.analytics.Range
import kotlinx.coroutines.*
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.*
import android.widget.Toast
import android.app.DatePickerDialog
import kotlin.math.*
import androidx.compose.foundation.gestures.*
import androidx.compose.ui.input.pointer.pointerInput

class ChartOptions(private val store: SharedPreferences,val zone: ZoneId) {
    var step by mutableStateOf(Step.valueOf(store.getString("step","MONTH")!!))
    var range by mutableStateOf(Range.valueOf(store.getString("range","SEASON")!!))
    var from by mutableLongStateOf(store.getLong("from",0))
    var until by mutableLongStateOf(store.getLong("until",Long.MAX_VALUE))
    var metric by mutableStateOf(ChartMetric.restored(store.getInt("metric",0)))
    var temperature by mutableStateOf(store.getBoolean("temperature",true))
    var cursor by mutableLongStateOf(Long.MAX_VALUE)
    var zoom by mutableIntStateOf(14)
    fun persist() = store.edit {
        putString("step",step.name);putString("range",range.name);putInt("metric",metric.key)
        putBoolean("temperature",temperature);putLong("from",from);putLong("until",until)
    }
    fun season() { step=Step.MONTH;range=Range.SEASON;metric=CONSUMPTION;cursor=Long.MAX_VALUE;persist() }
}

private fun Step.title() = when(this) {
    Step.DAY -> tr("Дні","Days")
    Step.WEEK -> tr("Тижні","Weeks")
    Step.MONTH -> tr("Місяці","Months")
    Step.SEASON -> tr("Сезони","Seasons")
    Step.YEAR -> tr("Роки","Years")
    Step.READING -> tr("Між замірами","Intervals")
}

private fun Range.title() = when(this) {
    Range.SEASON -> tr("Цей сезон","This season")
    Range.YEAR -> tr("Останній рік","Last year")
    Range.ALL -> tr("Уся історія","All time")
    Range.CUSTOM -> tr("Обрати дати","Custom dates")
}

internal fun Bucket.title(step: Step,zone: ZoneId) = when(step) {
    Step.WEEK -> start.label(zone,"dd MMM")+" – "+(end-1).label(zone,"dd MMM yyyy")
    Step.SEASON -> start.label(zone,"MMM yyyy")+" – "+(end-1).label(zone,"MMM yyyy")
    Step.YEAR -> start.label(zone,"yyyy")
    Step.MONTH -> start.label(zone,"LLLL yyyy")
    Step.DAY -> start.label(zone,"dd MMM yyyy")
    Step.READING -> start.label(zone)
}

internal fun Step.caption() = when(this) {
    Step.DAY -> tr("За день","Daily total")
    Step.WEEK -> tr("За тиждень","Weekly total")
    Step.MONTH -> tr("За місяць","Monthly total")
    Step.SEASON -> tr("За сезон","Season total")
    Step.YEAR -> tr("За рік","Yearly total")
    Step.READING -> tr("Від попереднього заміру","Since previous reading")
}

internal fun Bucket.display(metric:ChartMetric,unit:String,showUnit:Boolean=true):String {
    val prefix = when {
        metric==METER || amount==null -> ""
        gap -> tr("Відомо ","Known ")
        corrected || split -> "≈ "
        else -> ""
    }
    return prefix+(metric.value(this)?.fmt(unit) ?: "—")+if(showUnit) " $unit" else ""
}

// One immutable result per series/range/metric. The cursor never invalidates it.
private class ChartFrame(
    val rows: List<Bucket>, val total:String, val incomplete:Boolean,
    val values:List<Double?>, val raw:List<Double>, val peaks:FloatArray, val hasGap:Boolean
) {
    // Keep the scrubber stationary when a viewport has no temperature samples.
    val adjusted = rows.any { it.corrected }
    val hasInterpolatedOnly = rows.any { it.interpolatedOnly }
    val hasTemperature = rows.any { it.temperature != null }
}

@Composable
private fun chartFrame(points:List<Point>, step:Step, metric:ChartMetric, zone:ZoneId,
                       start:Long, end:Long, suffix:String): ChartFrame? {
    // Do not pass the whole series as a Compose group key: List.hashCode walks it.
    val request=remember(points,step,metric,zone,start,end,suffix) { Any() }
    return key(request) {
        produceState<ChartFrame?>(null) {
            value=withContext(Dispatchers.Default) {
                val rows=buckets(points,step,zone,start,end)
                ensureActive()
                val totals=if(step==Step.READING && metric!=METER) buckets(points,Step.YEAR,zone,start,end) else rows
                val values=rows.map { if(metric==METER) it.closing else it.amount }
                val raw=if(metric==METER) rows.map { it.sources.last().reading.value } else emptyList()
                val group=(rows.size+159)/160
                val peaks=if(group==0) FloatArray(0) else {
                    val max=values.maxOf { abs(it ?: 0.0) }.coerceAtLeast(.001)
                    FloatArray((rows.size+group-1)/group) { bin ->
                        var peak=0.0
                        for(i in bin*group until minOf(rows.size,(bin+1)*group)) peak=maxOf(peak,abs(values[i] ?: 0.0))
                        (peak/max).toFloat()
                    }
                }
                ChartFrame(rows,totalText(totals,metric,suffix),totals.any { it.provisional || it.gap },
                    values,raw,peaks,rows.any { it.gap })
            }
        }.value
    }
}

@Composable
fun Overview(points: List<Point>,zone: ZoneId,unit: String,now: Long,settings:()->Unit,
             scan:()->Unit,manual:()->Unit,details:()->Unit,charts:(Long)->Unit) {
    val last=points.lastOrNull()
    val season=chartFrame(points,Step.MONTH,CONSUMPTION,zone,Range.SEASON.start(now,zone),Long.MAX_VALUE,unit)
    Column(Modifier.fillMaxSize(), verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Heading(tr("Огляд","Overview")) {
            IconButton(settings,shape=RectangleShape) { Icon(Icons.Outlined.Settings,tr("Налаштування","Settings")) }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom=16.dp),
            verticalArrangement=Arrangement.spacedBy(16.dp)) {
            Surface(shape=MaterialTheme.shapes.large,color=MeterPalette.panel,contentColor=Color.White) {
                Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    if(last!=null) {
                        Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(onClick=details).padding(8.dp)) {
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                Glyph(R.drawable.journal_meter,size=20)
                                Spacer(Modifier.width(8.dp))
                                Text(tr("Останній показ","Latest reading"),Modifier.weight(1f),style=MaterialTheme.typography.labelLarge)
                                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight,tr("Відкрити замір","Open reading"))
                            }
                            val v=last.reading.value
                            val digits=v.registerText(unit)
                            Row(verticalAlignment=Alignment.CenterVertically,modifier=Modifier.padding(vertical=6.dp)) {
                                Text(digits,Modifier.weight(1f,false),fontSize=if(digits.length>6) 34.sp else 48.sp,
                                    letterSpacing=(-1).sp,fontWeight=FontWeight.SemiBold,style=MaterialTheme.typography.headlineLarge)
                                Text("  $unit",fontSize=18.sp,color=MeterPalette.mutedOnPanel)
                            }
                            Text(last.reading.time.label(zone),color=MeterPalette.mutedOnPanel,fontSize=13.sp)
                        }
                        if(last.raw!=null) {
                            HorizontalDivider(color=Color.White.copy(alpha=.16f))
                            val elapsed=Duration.ofMillis(last.reading.time-points[points.lastIndex-1].reading.time)
                            val duration=if(elapsed.toHours()>=48) "${elapsed.toDays()} "+tr("дн.","d")
                                else "${elapsed.toHours()} "+tr("год","h")+if(elapsed.toMinutes()%60==0L) "" else " ${elapsed.toMinutes()%60} "+tr("хв","min")
                            Row(Modifier.padding(8.dp),verticalAlignment=Alignment.CenterVertically) {
                                Text((if(last.corrected) "≈ " else "")+(last.delta?.signed(unit) ?: "—")+" $unit",
                                    color=MeterPalette.lime,fontWeight=FontWeight.Bold)
                                Text(tr("  за ","  in ")+duration,color=MeterPalette.mutedOnPanel,fontSize=13.sp,modifier=Modifier.weight(1f))
                                last.reading.temperature?.let {
                                    Glyph(R.drawable.journal_temp,size=16)
                                    Text(" $it °C",fontSize=14.sp)
                                }
                            }
                        }
                    } else {
                        SectionLabel(R.drawable.journal_meter,tr("Перший замір","First reading"))
                        Text(tr("Наведи камеру на п’ять чорних цифр або введи їх вручну.","Scan the five black digits or enter a reading manually."),color=MeterPalette.mutedOnPanel)
                    }
                    Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        Button(scan,Modifier.weight(1f).heightIn(min=52.dp),shape=RectangleShape,
                            colors=ButtonDefaults.buttonColors(containerColor=MeterPalette.orange,contentColor=Color.Black),
                            contentPadding=MeterLayout.actionPadding) {
                            Glyph(R.drawable.journal_scan)
                            Spacer(Modifier.width(10.dp))
                            Text(tr("Сканувати","Scan meter"),fontSize=16.sp,fontWeight=FontWeight.Bold)
                        }
                        Surface(onClick=manual,Modifier.size(52.dp),shape=RectangleShape,
                            color=Color.White.copy(alpha=.13f),contentColor=Color.White) {
                            Box(contentAlignment=Alignment.Center) { Icon(Icons.Outlined.Edit,tr("Ввести вручну","Enter manually"),Modifier.size(20.dp)) }
                        }
                    }
                }
            }
            if(last!=null) Surface(onClick={charts(Long.MAX_VALUE)},shape=MaterialTheme.shapes.large) {
                Column(Modifier.fillMaxWidth().padding(18.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        SectionLabel(R.drawable.journal_bars,tr("Цей сезон","This season"))
                        Spacer(Modifier.weight(1f))
                        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight,tr("Відкрити графік","Open chart"),tint=accent)
                    }
                    if(season==null) LinearProgressIndicator(Modifier.fillMaxWidth())
                    else if(season.rows.isNotEmpty()) {
                        Text(season.total,style=MaterialTheme.typography.headlineLarge)
                        Plot(season,0,season.rows.size,Step.MONTH,CONSUMPTION,zone,-1,false,124) { charts(season.rows[it].start) }
                        Legend(season,false)
                    } else Text(tr("За сезон бракує замірів","Not enough readings this season"))
                }
            }
        }
    }
}

private fun totalText(data: List<Bucket>,metric:ChartMetric,unit: String): String {
    if(metric==METER) return (data.lastOrNull()?.let { metric.value(it) }?.fmt(unit) ?: "—")+" "+unit
    val n = if(data.none { it.amount!=null }) null else data.sumOf { it.amount ?: 0.0 }
    val prefix=when {
        n==null -> ""
        data.any { it.gap } -> tr("Відомо ","Known ")
        data.any { it.corrected } || data.firstOrNull()?.cutStart==true || data.lastOrNull()?.cutEnd==true -> "≈ "
        else -> ""
    }
    return prefix+(n?.fmt(unit) ?: "—")+" "+unit
}

@Composable
private fun ReadingKey(label: String, color: Color, dashed: Boolean) {
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        Canvas(Modifier.size(22.dp,12.dp)) {
            val dash=if(dashed) PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(),3.dp.toPx())) else null
            drawLine(color,Offset(0f,center.y),Offset(size.width,center.y),2.dp.toPx(),pathEffect=dash)
        }
        Text(label,color=subtle,fontSize=13.sp)
    }
}

@Composable
private fun Legend(frame:ChartFrame,temp:Boolean) {
    FlowRow(horizontalArrangement=Arrangement.spacedBy(14.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
        @Composable fun key(label:String, dot:Boolean) {
            val tint=if(dot) MaterialTheme.colorScheme.tertiary else accent
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                Canvas(Modifier.size(12.dp)) {
                    if(dot) drawCircle(tint,3.dp.toPx()) else for(i in 0..2) {
                        val x=size.width*i/4
                        drawLine(tint,Offset(x,size.height*.85f),Offset(x+size.width/2,size.height*.15f),1.5.dp.toPx())
                    }
                }
                Text(label,color=subtle,fontSize=12.sp)
            }
        }
        if(frame.adjusted) key(tr("Поправка","Adjusted"),true)
        if(frame.hasInterpolatedOnly) key(tr("Без замірів","No readings"),false)
        if(temp && frame.hasTemperature) Text(tr("Внизу · °C","Below · °C"),color=subtle,fontSize=12.sp)
    }
}

@Composable
private fun Plot(frame:ChartFrame, left:Int, count:Int, step: Step,metric:ChartMetric,zone: ZoneId,selected: Int,
                 temperature: Boolean,height: Int=172,preview:IntState?=null,select:(Int)->Unit) {
    if(count==0) return
    val data=frame.rows.subList(left,left+count)
    val ink=accent
    val temperatureInk=subtle
    val guide=subtle.copy(alpha=.14f)
    val secondary=MaterialTheme.colorScheme.tertiary
    val background=MaterialTheme.colorScheme.surface
    val dash=remember { PathEffect.dashPathEffect(floatArrayOf(10f,6f)) }
    val showTemp=temperature && frame.hasTemperature
    val space=if(showTemp) 40 else 0
    val currentSelect by rememberUpdatedState(select)
    val currentLeft by rememberUpdatedState(left)
    Box(Modifier.fillMaxWidth().height((height+space).dp)) {
        Canvas(Modifier.matchParentSize().pointerInput(frame,count) {
            detectTapGestures { pos ->
                val offset=currentLeft
                val ratio=(pos.x/size.width).coerceIn(0f,1f)
                val target=if(metric==METER && count>1) {
                    val t0=frame.rows[offset].start
                    val length=(frame.rows[offset+count-1].start-t0).coerceAtLeast(1L)
                    (0 until count).minBy { i -> abs((frame.rows[offset+i].start-t0).toDouble()/length-(ratio*count-.5f)/(count-1)) }
                } else (ratio*count).toInt().coerceAtMost(count-1)
                currentSelect(target)
            }
        }) {
            // Only viewport projection is done during drawing. No history-wide scans.
            val hover=preview?.intValue ?: -1
            val first=if(hover>=0) (hover-count/2).coerceIn(0,frame.rows.size-count) else left
            val focus=if(hover>=0) hover-first else selected
            val data=frame.rows.subList(first,first+count)
            val values=frame.values.subList(first,first+count)
            val raw=if(metric==METER) frame.raw.subList(first,first+count) else emptyList()
            val spanMs=(data.last().start-data.first().start).coerceAtLeast(1)
            fun fraction(i: Int) = if(metric==METER && spanMs>1)
                (0.5f+(count-1)*((data[i].start-data.first().start).toDouble()/spanMs).toFloat())/count
                else (i+.5f)/count
            var min=if(metric==METER) raw.first() else 0.0
            var max=min
            var minT=Double.POSITIVE_INFINITY
            var maxT=Double.NEGATIVE_INFINITY
            for(i in 0 until count) {
                values[i]?.let { min=minOf(min,it);max=maxOf(max,it) }
                if(metric==METER) { min=minOf(min,raw[i]);max=maxOf(max,raw[i]) }
                data[i].temperature?.let { minT=minOf(minT,it);maxT=maxOf(maxT,it) }
            }
            max=maxOf(min+.001,max)
            val span=maxOf(1.0,maxT-minT)
            val w=size.width/count
            val h=height.dp.toPx()-16.dp.toPx()
            fun y(v: Double)=8.dp.toPx()+h*((max-v)/(max-min)).toFloat()
            fun x(i: Int)=size.width*fraction(i)
            for(i in 0..3) {
                val level=8.dp.toPx()+h*i/3
                drawLine(guide,Offset(0f,level),Offset(size.width,level),1.dp.toPx())
            }
            if(metric!=METER) drawLine(guide,Offset(0f,y(0.0)),Offset(size.width,y(0.0)),1.dp.toPx())
            data.forEachIndexed { i,b ->
                val cx=x(i)
                if(i==focus) drawRect(MeterPalette.orange.copy(alpha=.09f),Offset(cx-w/2,0f),
                    androidx.compose.ui.geometry.Size(w,size.height))
                val v=values[i]
                if (v!=null && metric!=METER) {
                    val a=y(v)
                    val zero=y(0.0)
                    val top=minOf(a,zero)
                    val bottom=maxOf(a,zero,top+2.dp.toPx())
                    val half=w*.39f
                    val color=if(i==focus) MeterPalette.orange else if(v<0) secondary else MeterPalette.green
                    drawRect(color,Offset(cx-half,top),androidx.compose.ui.geometry.Size(2*half,bottom-top))
                    if(b.interpolatedOnly) clipRect(cx-half,top,cx+half,bottom) {
                        var yy=top
                        while(yy<bottom+half*2) {
                            drawLine(background.copy(alpha=.72f),Offset(cx-half,yy),Offset(cx+half,yy-half*2),1.4.dp.toPx())
                            yy+=7.dp.toPx()
                        }
                    }
                    if(b.corrected) drawCircle(secondary,3.dp.toPx(),Offset(cx,a-5.dp.toPx()))
                }
                if(metric==METER && v!=null) {
                    if(i>0 && b.amount!=null) {
                        drawLine(secondary,Offset(x(i-1),y(raw[i-1])),Offset(cx,y(raw[i])),2.dp.toPx())
                        drawLine(ink,Offset(x(i-1),y(values[i-1]!!)),Offset(cx,y(v)),2.dp.toPx(),
                            pathEffect=dash)
                    }
                    drawCircle(secondary,3.dp.toPx(),Offset(cx,y(raw[i])))
                    drawCircle(ink,3.dp.toPx(),Offset(cx,y(v)))
                }
                if(showTemp) b.temperature?.let {
                    drawCircle(temperatureInk,2.5.dp.toPx(),Offset(cx,size.height-6.dp.toPx()-((it-minT)/span).toFloat()*32.dp.toPx()))
                }
            }
        }
    }
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
        if (step==Step.MONTH && count<=6 && androidx.compose.ui.platform.LocalDensity.current.fontScale<=1.15f) {
            for (month in data) Box(Modifier.weight(1f),contentAlignment=Alignment.Center) {
                Text(month.start.label(zone,"MMM"),color=subtle,fontSize=12.sp)
            }
        } else {
        val pattern=when(step) { Step.SEASON->"MMM yy"; Step.YEAR->"yyyy"; Step.MONTH->"MMM yy";else->"dd.MM.yy" }
        Text(data.first().start.label(zone,pattern),color=subtle,fontSize=13.sp)
        if(showTemp) Text("°C",color=subtle)
        if(!showTemp && count>=4) Text(data[count/2].start.label(zone,pattern),color=subtle,fontSize=13.sp)
        if(count>1) Text(data.last().start.label(zone,pattern),color=subtle,fontSize=13.sp)
        }
    }
}

@Composable
private fun <T> RowScope.ChartChoice(
    label: String, options: List<T>, current: T, title: (T) -> String, choose: (T) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box(Modifier.weight(1f).fillMaxHeight()) {
        Row(Modifier.fillMaxSize().heightIn(min=MeterLayout.touch)
            .clickable(role=Role.Button) { expanded=true }
            .padding(horizontal=4.dp,vertical=8.dp),
            horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically) {
            Text(label,Modifier.weight(1f,fill=false).clearAndSetSemantics { contentDescription=title(current) },
                style=MaterialTheme.typography.labelLarge,color=accent)
            Icon(Icons.Outlined.ArrowDropDown,null,Modifier.size(18.dp),tint=MeterPalette.orange)
        }
        DropdownMenu(expanded,{ expanded=false },shape=RectangleShape,containerColor=MaterialTheme.colorScheme.surface) {
            options.forEach { option ->
                DropdownMenuItem(
                    text={ Text(title(option)) },
                    modifier=Modifier.semantics { selected=option==current },
                    trailingIcon={ if(option==current) Icon(Icons.Outlined.Check,null,tint=accent) },
                    onClick={ expanded=false; choose(option) }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Charts(points: List<Point>,c: ChartOptions,unit: String,now: Long,correction:Boolean,
           toggle:()->Unit,open:(String)->Unit) {
    val context=LocalContext.current
    val zone=c.zone
    var table by rememberSaveable { mutableStateOf(false) }
    val metric=c.metric
    val step=if(metric==METER) Step.READING else c.step
    val start=if(c.range==Range.CUSTOM)c.from else c.range.start(now,zone)
    val end=if(c.range==Range.CUSTOM)c.until else Long.MAX_VALUE
    val result=chartFrame(points,step,metric,zone,start,end,unit)
    val data=result?.rows.orEmpty()
    val scope=rememberCoroutineScope()
    var csv by remember { mutableStateOf("") }
    val export=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if(uri!=null) scope.launch {
            val ok=runCatching { withContext(Dispatchers.IO) {
                checkNotNull(context.contentResolver.openOutputStream(uri)).bufferedWriter().use { it.write(csv) }
            } }.isSuccess
            Toast.makeText(context,if(ok) tr("Збережено","Saved") else tr("Помилка запису","Write failed"),Toast.LENGTH_LONG).show()
        }
    }
    fun pick(date: LocalDate, action:(LocalDate)->Unit) {
        DatePickerDialog(context,{_,y,m,d->action(LocalDate.of(y,m+1,d))},date.year,date.monthValue-1,date.dayOfMonth).show()
    }
    val cursor=c.cursor
    val index=if(cursor==Long.MAX_VALUE) data.lastIndex.coerceAtLeast(0) else {
        val found=data.binarySearchBy(cursor) { it.start }
        if(found>=0) found else (-found-2).coerceAtLeast(0)
    }
    var anchor by remember(result,c.zoom) { mutableIntStateOf(-1) }
    val left=if(anchor>=0 && index in anchor until anchor+c.zoom) anchor
        else (index-c.zoom/2).coerceIn(0,maxOf(0,data.size-c.zoom))
    val visibleCount=minOf(data.size,c.zoom)
    val preview=remember(result) { mutableIntStateOf(-1) }
    fun select(i:Int) { data.getOrNull(i)?.let { anchor=left; c.cursor=it.start } }
    val listState=rememberLazyListState()
    if(table && data.isNotEmpty()) ModalBottomSheet(onDismissRequest={table=false},sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true),
        containerColor=MaterialTheme.colorScheme.surface) {
        Row(Modifier.padding(horizontal=20.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically) {
            SectionLabel(R.drawable.journal_table,if(metric==METER) tr("Покази","Meter readings") else step.title())
            Spacer(Modifier.weight(1f))
            Text(unit,color=subtle)
        }
        HorizontalDivider()
        // Match History. Open on the current period with its older neighbours below it.
        LazyColumn(state=rememberLazyListState(data.lastIndex-index),modifier=Modifier.navigationBarsPadding(),
            contentPadding=PaddingValues(bottom=16.dp)) {
            itemsIndexed(data.asReversed()) { position,row ->
                val i=data.lastIndex-position
                Row(Modifier.fillMaxWidth().background(if(i==index) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent)
                    .clickable { select(i);table=false;scope.launch { listState.scrollToItem(0) } }
                    .padding(horizontal=20.dp,vertical=15.dp),verticalAlignment=Alignment.CenterVertically) {
                    Text(row.title(step,zone).replaceFirstChar { it.titlecase() },Modifier.weight(1f).padding(end=8.dp),style=MaterialTheme.typography.bodyMedium)
                    Column(Modifier.weight(1f),horizontalAlignment=Alignment.End) {
                        Text(row.display(metric,unit,showUnit=false),style=MaterialTheme.typography.titleMedium)
                        if(c.temperature && row.temperature!=null) Text("${(round(row.temperature*10)/10).fmt()} °C",color=subtle,fontSize=13.sp)
                    }
                }
            }
        }
    }
    // Do not clamp the restored scroll position to a temporary one-item loading list.
    if(result==null) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        return
    }
    LazyColumn(state=listState,verticalArrangement=Arrangement.spacedBy(12.dp),contentPadding=PaddingValues(bottom=24.dp)) {
        item {
            Surface {
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), verticalAlignment=Alignment.CenterVertically) {
                    ChartChoice(if(metric==METER) tr("Покази","Meter") else tr("Обсяг","Usage"),
                        listOf(CONSUMPTION,METER),metric,
                        { if(it==METER) tr("Покази лічильника","Meter readings") else tr("Споживання","Consumption") }) {
                        c.metric=it
                        c.persist()
                    }
                    if(metric!=METER) {
                        VerticalDivider(Modifier.height(22.dp))
                        val steps=listOf(Step.DAY,Step.WEEK,Step.MONTH,Step.SEASON,Step.YEAR,Step.READING)
                        ChartChoice(if(step==Step.READING) tr("Заміри","Intervals") else step.title(),steps,step,{ it.title() }) {
                            c.step=it
                            if(it in listOf(Step.YEAR,Step.SEASON) && c.range!=Range.CUSTOM) c.range=Range.ALL
                            c.persist()
                        }
                    }
                    VerticalDivider(Modifier.height(22.dp))
                    val rangeLabel=when(c.range) {
                        Range.SEASON -> tr("Сезон","Season")
                        Range.YEAR -> tr("12 міс.","12 mo")
                        Range.ALL -> tr("Усе","All time")
                        Range.CUSTOM -> tr("Дати","Dates")
                    }
                    ChartChoice(rangeLabel,Range.entries,c.range,{ it.title() }) { r ->
                        fun applyRange() {
                            c.range=r
                            c.cursor=Long.MAX_VALUE
                            c.persist()
                        }
                        if(r==Range.CUSTOM) pick(now.local(zone).toLocalDate().minusMonths(1)) { a ->
                            pick(now.local(zone).toLocalDate()) { b ->
                                c.from=minOf(a,b).millis(zone)
                                c.until=maxOf(a,b).plusDays(1).millis(zone)
                                applyRange()
                            }
                        } else applyRange()
                    }
                }
            }
        }
        if(data.isEmpty()) item {
            Text(tr("За цей період бракує замірів","Not enough readings in this period"))
            MeterTextButton({c.range=Range.ALL;c.persist()}) { Text(Range.ALL.title()) }
        } else {
            val b=data[index]
            item {
                Surface(shape=MaterialTheme.shapes.large) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                Text((if(LocalDemo.current) tr("ДЕМО · ","DEMO · ") else "") + if(metric==METER) tr("Останній показ","Last meter reading") else tr("Усього за період","Total for selected range"),color=subtle,style=MaterialTheme.typography.labelMedium)
                Text(result.total,style=MaterialTheme.typography.headlineLarge)
                val first=maxOf(start,points.firstOrNull()?.reading?.time ?: start)
                val last=minOf(end,points.lastOrNull()?.reading?.time ?: end)
                if(last>=first) Text(first.label(zone,"dd.MM.yy")+" — "+last.label(zone,"dd.MM.yy · HH:mm"),color=subtle,fontSize=13.sp)
                if(metric==CONSUMPTION && result.incomplete) Text(tr("Попередньо · неповні дані","Provisional · incomplete data"),color=accent)
                if(metric==METER && correction) {
                    FlowRow(horizontalArrangement=Arrangement.spacedBy(16.dp)) {
                        ReadingKey(tr("Покази","Meter"), MaterialTheme.colorScheme.tertiary, dashed=false)
                        ReadingKey(tr("З поправкою","Adjusted"), accent, dashed=true)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Column(Modifier.pointerInput(c) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed=false)
                        var zoom=c.zoom.toFloat()
                        do {
                            val event=awaitPointerEvent()
                            if(event.changes.count { it.pressed }>=2) {
                                zoom=(zoom/event.calculateZoom()).coerceIn(4f,90f)
                                c.zoom=zoom.roundToInt()
                                event.changes.forEach { it.consume() }
                            }
                        } while(event.changes.any { it.pressed })
                    }
                }) {
                    Plot(result,left,visibleCount,step,metric,zone,index-left,c.temperature,preview=preview) { select(it+left) }
                }
                if(metric!=METER) {
                    Spacer(Modifier.height(8.dp))
                    Legend(result,c.temperature)
                }
                if(data.size>4) Row(Modifier.padding(top=8.dp),verticalAlignment=Alignment.CenterVertically) {
                    IconButton({c.zoom=minOf(90,c.zoom*2)},shape=RectangleShape) { Text("−",Modifier.semantics { contentDescription=tr("Зменшити масштаб","Zoom out") },fontSize=24.sp) }
                    Scrubber(result,preview,index,left,visibleCount,zone,Modifier.weight(1f)) { target ->
                        anchor=(target-visibleCount/2).coerceIn(0,data.size-visibleCount)
                        c.cursor=data[target].start
                    }
                    IconButton({c.zoom=maxOf(4,c.zoom/2)},shape=RectangleShape) { Icon(Icons.Outlined.Add,tr("Збільшити масштаб","Zoom in")) }
                }
                }
                }
            }
            item(key="period") {
                PeriodCard(
                    b, step, metric, zone, unit, correction, c.temperature, start, end,
                    previous = if(index>0) ({ select(index-1) }) else null,
                    next = if(index<data.lastIndex) ({ select(index+1) }) else null,
                    open = open,
                    reveal = {
                        scope.launch {
                            withFrameNanos { }
                            val period=listState.layoutInfo.visibleItemsInfo.find { it.key=="period" }
                            if(period!=null) listState.animateScrollToItem(period.index)
                        }
                    }
                )
            }
            item {
                Surface(shape=MaterialTheme.shapes.large) {
                    Column(Modifier.padding(8.dp)) {
                        FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                            ChartToggle(tr("Поправка","Correction"), correction, toggle)
                            ChartToggle(tr("Температура","Temperature"),c.temperature) {
                                c.temperature=!c.temperature
                                c.persist()
                            }
                        }
                        HorizontalDivider(Modifier.padding(horizontal=8.dp,vertical=4.dp))
                        FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
                            ChartAction(R.drawable.journal_table,tr("Таблиця","Table")) { table=true }
                            ChartAction(R.drawable.journal_download,tr("Експорт CSV","Export CSV")) {
                                if(result.hasGap) Toast.makeText(context,tr("Неповні інтервали пропущено","Intervals with gaps omitted"),Toast.LENGTH_LONG).show()
                                scope.launch {
                                    csv=withContext(Dispatchers.Default) { data.mapNotNull { row ->
                                        val p=row.sources.last()
                                        if(row.gap) null else if(step==Step.READING) {
                                            if(p.corrected && p.delta==null) null else
                                                listOf(row.start.label(zone,"dd-MM-yyyy"),p.reading.value,p.adjusted,p.delta ?: 0.0,p.reading.temperature,p.offset).joinToString(";")
                                        } else if(row.amount==null||row.closing==null) null else
                                            listOf(row.start.label(zone,"dd-MM-yyyy"),row.closing,row.closing,row.amount,row.temperature?.toInt(),0.0).joinToString(";")
                                    }.joinToString("\n") }
                                    export.launch("meter_data.csv")
                                }
                            }
                        }
                    }
                }
            }

        }
    }
}

@Composable
private fun ChartToggle(label: String, checked: Boolean, click: () -> Unit) {
    Row(Modifier.clip(MaterialTheme.shapes.medium)
        .toggleable(checked,role=Role.Checkbox) { click() }
        .heightIn(min=MeterLayout.touch).padding(horizontal=12.dp,vertical=8.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        Checkbox(checked,null)
        Text(label,style=MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun ChartAction(icon: Int,label: String,click: () -> Unit) {
    MeterTextButton(click,Modifier.heightIn(min=MeterLayout.touch),contentPadding=MeterLayout.actionPadding) {
        Glyph(icon,size=18)
        Spacer(Modifier.width(8.dp))
        Text(label)
    }
}

/** Dragging repaints the viewport and mini chart only. Commit the details on release. */
@Composable
private fun Scrubber(frame: ChartFrame, preview: MutableIntState, index:Int, left:Int,
                     count:Int, zone:ZoneId, modifier:Modifier, commit:(Int)->Unit) {
    val last=frame.rows.lastIndex
    val tint=accent
    val onCommit by rememberUpdatedState(commit)
    val label=tr("Позиція на графіку","Chart position")
    Box(modifier.height(48.dp),contentAlignment=Alignment.Center) {
        Canvas(Modifier.fillMaxSize().semantics {
            contentDescription=label
            progressBarRangeInfo=ProgressBarRangeInfo(index.toFloat(),0f..last.toFloat())
            setProgress { onCommit(it.roundToInt().coerceIn(0,last)); true }
        }.pointerInput(frame) {
            awaitEachGesture {
                val down=awaitFirstDown()
                fun at(x:Float)=(x/size.width*last).roundToInt().coerceIn(0,last)
                preview.intValue=at(down.position.x)
                try {
                    val complete=drag(down.id) { change ->
                        preview.intValue=at(change.position.x)
                        change.consume()
                    }
                    if(complete) onCommit(preview.intValue)
                } finally { preview.intValue=-1 }
            }
        }) {
            val active=preview.intValue
            val start=if(active<0) left else (active-count/2).coerceIn(0,last+1-count)
            val width=size.width/frame.peaks.size
            val base=size.height*.87f
            frame.peaks.forEachIndexed { i,n ->
                val x=(i+.5f)*width
                drawLine(tint.copy(alpha=.40f),Offset(x,base),Offset(x,base-size.height*.74f*n),width*.76f)
            }
            drawRect(tint.copy(alpha=.15f),Offset(start*size.width/(last+1),0f),
                androidx.compose.ui.geometry.Size(count*size.width/(last+1),size.height))
            val x=((if(active<0) index else active)*size.width/last).coerceIn(2.dp.toPx(),maxOf(2.dp.toPx(),size.width-2.dp.toPx()))
            drawLine(MeterPalette.orange,Offset(x,4.dp.toPx()),Offset(x,size.height-4.dp.toPx()),4.dp.toPx())
        }
        DragLabel(preview,frame,zone)
    }
}

@Composable
private fun DragLabel(preview:IntState,frame:ChartFrame,zone:ZoneId) {
    val target=preview.intValue
    if(target>=0) Surface(color=MeterPalette.panel,shape=MaterialTheme.shapes.small) {
        Text(frame.rows[target].start.label(zone,"dd.MM.yyyy"),Modifier.padding(horizontal=10.dp,vertical=4.dp),
            fontSize=13.sp,color=MeterPalette.lime)
    }
}

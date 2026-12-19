package ds.meterscanner.ui.main

import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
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
import ds.meterscanner.BuildConfig
import ds.meterscanner.db.model.Snapshot
import ds.meterscanner.domain.analytics.*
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
    var metric by mutableIntStateOf(store.getInt("metric",0))
    var temperature by mutableStateOf(store.getBoolean("temperature",true))
    var cursor by mutableLongStateOf(Long.MAX_VALUE)
    var zoom by mutableIntStateOf(14)
    fun persist() = store.edit {
        putString("step",step.name);putString("range",range.name);putInt("metric",metric)
        putBoolean("temperature",temperature);putLong("from",from);putLong("until",until)
    }
    fun season() { step=Step.MONTH;range=Range.SEASON;metric=0;cursor=Long.MAX_VALUE;persist() }
}

private fun Step.title() = when(this) {
    Step.DAY -> tr("Дні","Days")
    Step.WEEK -> tr("Тижні","Weeks")
    Step.MONTH -> tr("Місяці","Months")
    Step.YEAR -> tr("Роки","Years")
    Step.READING -> tr("Заміри","Readings")
}

private fun Range.title() = when(this) {
    Range.SEASON -> tr("Сезон","Season")
    Range.YEAR -> tr("Останній рік","Last year")
    Range.ALL -> tr("Уся історія","All time")
    Range.CUSTOM -> tr("Обрати дати","Custom dates")
}

private fun Bucket.title(step: Step,zone: ZoneId) = when(step) {
    Step.WEEK -> start.label(zone,"dd MMM")+" – "+(end-1).label(zone,"dd MMM yyyy")
    Step.YEAR -> start.label(zone,"yyyy")
    Step.MONTH -> start.label(zone,"LLLL yyyy")
    Step.DAY -> start.label(zone,"dd MMM yyyy")
    Step.READING -> start.label(zone)
}

private fun Bucket.value(metric: Int) = when(metric) {
    1 -> daily
    2 -> closing
    else -> amount
}

// One immutable result per series/range/metric. The cursor never invalidates it.
private class ChartFrame(
    val rows: List<Bucket>, val total:String, val incomplete:Boolean,
    val values:List<Double?>, val raw:List<Double>, val peaks:FloatArray, val hasGap:Boolean
) {
    // Keep the scrubber stationary when a viewport has no temperature samples.
    val hasTemperature = rows.any { it.temperature != null }
}

@Composable
private fun chartFrame(points:List<Point>, step:Step, metric:Int, zone:ZoneId,
                       start:Long, end:Long, suffix:String): ChartFrame? {
    // Do not pass the whole series as a Compose group key: List.hashCode walks it.
    val request=remember(points,step,metric,zone,start,end,suffix) { Any() }
    return key(request) {
        produceState<ChartFrame?>(null) {
            value=withContext(Dispatchers.Default) {
                val rows=buckets(points,step,zone,start,end)
                ensureActive()
                val totals=if(step==Step.READING && metric!=2) buckets(points,Step.YEAR,zone,start,end) else rows
                val values=rows.map { it.value(metric) }
                val raw=if(metric==2) rows.map { it.sources.last().reading.value } else emptyList()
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
             scan:()->Unit,manual:()->Unit,details:()->Unit,charts:()->Unit) {
    val last=points.lastOrNull()
    val season=chartFrame(points,Step.MONTH,0,zone,Range.SEASON.start(now,zone),Long.MAX_VALUE,unit)
    Column(Modifier.fillMaxSize(), verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Heading(tr("Огляд","Overview")) {
            IconButton(settings) { Icon(Icons.Outlined.Settings,tr("Налаштування","Settings")) }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(14.dp)) {
            if(last!=null) {
                Surface(onClick=details,shape=MaterialTheme.shapes.large,color=MeterPalette.panel,contentColor=Color.White) {
                    Column(Modifier.fillMaxWidth().padding(20.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                        Text(last.reading.time.label(zone),color=MeterPalette.mutedOnPanel,fontSize=14.sp)
                        val v=last.reading.value
                        val digits=if(v%1==0.0) v.toLong().toString().padStart(5,'0') else v.fmt()
                        Row(verticalAlignment=Alignment.Bottom) {
                            Text(digits,Modifier.weight(1f,false),fontSize=if(digits.length>6) 37.sp else 60.sp,
                                letterSpacing=(-2).sp,fontWeight=FontWeight.Bold)
                            Text("  $unit",Modifier.padding(bottom=9.dp),fontSize=20.sp,color=MeterPalette.mutedOnPanel)
                        }
                        InstrumentScale()
                        if(last.raw!=null) {
                            val elapsed=Duration.ofMillis(last.reading.time-points[points.lastIndex-1].reading.time)
                            val duration=if(elapsed.toHours()>=48) "${elapsed.toDays()} "+tr("діб","d")+" ${elapsed.toHours()%24} "+tr("год","h")
                            else "${elapsed.toHours()} "+tr("год","h")+" ${elapsed.toMinutes()%60} "+tr("хв","min")
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                                Text("${last.raw.signed()} $unit",color=MeterPalette.lime,fontWeight=FontWeight.Bold)
                                Text(duration,color=MeterPalette.mutedOnPanel)
                            }
                        }
                        if(last.corrected) Text(tr("Оцінка","Estimate")+"  "+(last.delta?.signed() ?: "—")+" $unit")
                    }
                }
                Surface(shape=MaterialTheme.shapes.large) {
                    Column(Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=10.dp)) {
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Text(tr("Цей сезон","This season"),Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                            TextButton(charts) { Text(tr("Деталі →","Details →")) }
                        }
                        if(season==null) LinearProgressIndicator(Modifier.fillMaxWidth())
                        else if(season.rows.isNotEmpty()) {
                            Text(season.total,style=MaterialTheme.typography.headlineLarge)
                            Plot(season,0,season.rows.size,Step.MONTH,0,zone,-1,false,112) { charts() }
                            Text(tr("До ","Through ")+last.reading.time.label(zone),color=subtle,fontSize=12.sp)
                        } else Text(tr("За сезон бракує замірів","Not enough readings this season"))
                    }
                }
            } else {
                Text(tr("Додай перший показ","Add your first reading"),style=MaterialTheme.typography.headlineMedium)
                Text(tr("Наведи камеру на п’ять чорних цифр або введи їх вручну.","Scan the five black digits or enter a reading manually."))
            }
        }
        Row(horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Primary(tr("Сканувати","Scan"),click=scan) }
            FilledTonalIconButton(manual,Modifier.size(54.dp),colors=IconButtonDefaults.filledTonalIconButtonColors(
                containerColor=MaterialTheme.colorScheme.surface,contentColor=accent)) {
                Icon(Icons.Outlined.Edit,tr("Ввести вручну","Enter manually"))
            }
        }
        Spacer(Modifier.height(2.dp))
    }
}

private fun totalText(data: List<Bucket>,metric: Int,unit: String): String {
    val sum=data.sumOf { it.amount ?: 0.0 }
    val days=data.sumOf { it.covered }/86400000.0
    val n = when {
        metric==2 -> data.lastOrNull()?.closing
        days==0.0 -> null
        metric==1 -> sum/days
        else -> sum
    }
    val prefix=when {
        n==null -> ""
        data.any { it.gap } -> tr("Відомо ","Known ")
        data.any { it.corrected } || data.firstOrNull()?.cutStart==true || data.lastOrNull()?.cutEnd==true -> "≈ "
        else -> ""
    }
    return prefix+(n?.fmt() ?: "—")+" "+unit
}

@Composable
private fun Plot(frame:ChartFrame, left:Int, count:Int, step: Step,metric: Int,zone: ZoneId,selected: Int,
                 temperature: Boolean,height: Int=160,preview:IntState?=null,select:(Int)->Unit) {
    if(count==0) return
    val data=frame.rows.subList(left,left+count)
    val ink=accent
    val guide=subtle.copy(alpha=.14f)
    val secondary=MaterialTheme.colorScheme.tertiary
    val background=MaterialTheme.colorScheme.surface
    val dash=remember { PathEffect.dashPathEffect(floatArrayOf(10f,6f)) }
    val showTemp=temperature && frame.hasTemperature
    val space=if(showTemp) 44 else 0
    val currentSelect by rememberUpdatedState(select)
    val currentLeft by rememberUpdatedState(left)
    Box(Modifier.fillMaxWidth().height((height+space).dp)) {
        Canvas(Modifier.matchParentSize().pointerInput(frame,count) {
            detectTapGestures { pos ->
                val offset=currentLeft
                val ratio=(pos.x/size.width).coerceIn(0f,1f)
                val target=if(metric==2 && count>1) {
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
            val raw=if(metric==2) frame.raw.subList(first,first+count) else emptyList()
            val spanMs=(data.last().start-data.first().start).coerceAtLeast(1)
            fun fraction(i: Int) = if(metric==2 && spanMs>1)
                (0.5f+(count-1)*((data[i].start-data.first().start).toDouble()/spanMs).toFloat())/count
                else (i+.5f)/count
            var min=if(metric==2) raw.first() else 0.0
            var max=min
            var minT=Double.POSITIVE_INFINITY
            var maxT=Double.NEGATIVE_INFINITY
            for(i in 0 until count) {
                values[i]?.let { min=minOf(min,it);max=maxOf(max,it) }
                if(metric==2) { min=minOf(min,raw[i]);max=maxOf(max,raw[i]) }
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
            if(metric!=2) drawLine(guide,Offset(0f,y(0.0)),Offset(size.width,y(0.0)),1.dp.toPx())
            data.forEachIndexed { i,b ->
                val cx=x(i)
                if(i==focus) drawRect(ink.copy(alpha=.09f),Offset(cx-w/2,0f),androidx.compose.ui.geometry.Size(w,size.height))
                val v=values[i]
                if (v!=null && metric!=2) {
                    val a=y(v)
                    val zero=y(0.0)
                    val top=minOf(a,zero)
                    val bottom=maxOf(a,zero,top+2.dp.toPx())
                    val half=w*.39f
                    val color=if(v<0) secondary else if(i==focus || (focus<0 && i==count-1)) ink else ink.copy(alpha=.56f)
                    drawRoundRect(color,Offset(cx-half,top),androidx.compose.ui.geometry.Size(2*half,bottom-top),
                        androidx.compose.ui.geometry.CornerRadius(3.dp.toPx()))
                    if(b.corrected || (b.split && (step==Step.DAY || b.sources.size<=2))) clipRect(cx-half,top,cx+half,bottom) {
                        var yy=top
                        while(yy<bottom+half*2) {
                            drawLine(background.copy(alpha=.8f),Offset(cx-half,yy),Offset(cx+half,yy-half*2),1.4.dp.toPx())
                            yy+=7.dp.toPx()
                        }
                    }
                    if(b.corrected) drawCircle(secondary,3.dp.toPx(),Offset(cx,a-5.dp.toPx()))
                }
                if(metric==2 && v!=null) {
                    if(i>0 && b.amount!=null) {
                        drawLine(secondary,Offset(x(i-1),y(raw[i-1])),Offset(cx,y(raw[i])),2.dp.toPx())
                        drawLine(ink,Offset(x(i-1),y(values[i-1]!!)),Offset(cx,y(v)),2.dp.toPx(),
                            pathEffect=dash)
                    }
                    drawCircle(secondary,3.dp.toPx(),Offset(cx,y(raw[i])))
                    drawCircle(ink,3.dp.toPx(),Offset(cx,y(v)))
                }
                if(showTemp) b.temperature?.let {
                    drawCircle(secondary,3.dp.toPx(),Offset(cx,size.height-6.dp.toPx()-((it-minT)/span).toFloat()*32.dp.toPx()))
                }
            }
        }
    }
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
        val pattern=when(step) { Step.YEAR->"yyyy"; Step.MONTH->"MMM yy";else->"dd.MM.yy" }
        Text(data.first().start.label(zone,pattern),color=subtle,fontSize=13.sp)
        if(showTemp) Text("°C",color=MaterialTheme.colorScheme.tertiary)
        if(!showTemp && count>=4) Text(data[count/2].start.label(zone,pattern),color=subtle,fontSize=13.sp)
        if(count>1) Text(data.last().start.label(zone,pattern),color=subtle,fontSize=13.sp)
    }
}

@Composable
fun Charts(points: List<Point>,c: ChartOptions,unit: String,now: Long,correction:Boolean,
           toggle:()->Unit,open:(String)->Unit) {
    val context=LocalContext.current
    val zone=c.zone
    var menu by remember { mutableStateOf(false) }
    var table by rememberSaveable { mutableStateOf(false) }
    var details by rememberSaveable { mutableStateOf(false) }
    val metric=c.metric
    val step=if(metric==2) Step.READING else c.step
    val start=if(c.range==Range.CUSTOM)c.from else c.range.start(now,zone)
    val end=if(c.range==Range.CUSTOM)c.until else Long.MAX_VALUE
    val suffix=unit+if(metric==1) tr("/добу","/day") else ""
    val result=chartFrame(points,step,metric,zone,start,end,suffix)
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
    LazyColumn(verticalArrangement=Arrangement.spacedBy(10.dp),contentPadding=PaddingValues(bottom=24.dp)) {
        item {
            Heading(tr("Графіки","Charts")) {
                Box {
                    TextButton({menu=true}) { Text(c.range.title()+" ▾") }
                    DropdownMenu(menu,{menu=false}) {
                        Range.entries.forEach { r ->
                            DropdownMenuItem({Text(r.title())},{
                                menu=false
                                if(r==Range.CUSTOM) pick(now.local(zone).toLocalDate().minusMonths(1)) { a ->
                                    pick(now.local(zone).toLocalDate()) { b ->
                                        c.from=minOf(a,b).millis(zone); c.until=maxOf(a,b).plusDays(1).millis(zone)
                                        c.range=r;c.cursor=Long.MAX_VALUE;c.persist()
                                    }
                                } else { c.range=r;c.cursor=Long.MAX_VALUE;c.persist() }
                            })
                        }
                    }
                }
            }
            Segments(listOf(tr("Витрата","Usage"),tr("За добу","Daily rate"),tr("Покази","Readings")),metric) {
                c.metric=it; c.persist()
            }
            if(metric!=2) {
                val steps=listOf(Step.DAY,Step.WEEK,Step.MONTH,Step.YEAR,Step.READING)
                Segments(steps.map { it.title() },steps.indexOf(step),filled=false) {
                    c.step=steps[it]
                    if(c.step==Step.YEAR && c.range==Range.SEASON) c.range=Range.ALL
                    c.persist()
                }
            }
        }
        if(result==null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        else if(data.isEmpty()) item {
            Text(tr("За цей період бракує замірів","Not enough readings in this period"))
            TextButton({c.range=Range.ALL;c.persist()}) { Text(Range.ALL.title()) }
        } else {
            val b=data[index]
            item {
                Surface(shape=MaterialTheme.shapes.large) {
                Column(Modifier.fillMaxWidth().padding(horizontal=14.dp,vertical=12.dp)) {
                Text(result.total,style=MaterialTheme.typography.headlineLarge)
                val first=maxOf(start,points.firstOrNull()?.reading?.time ?: start)
                val last=minOf(end,points.lastOrNull()?.reading?.time ?: end)
                if(last>=first) Text(first.label(zone,"dd.MM.yy")+" — "+last.label(zone),color=subtle,fontSize=13.sp)
                if(result.incomplete) Text(tr("Попередньо · неповні дані","Provisional · incomplete data"),color=accent)
                if(metric==2 && correction) Text(tr("Суцільна · покази     Пунктир · з поправкою","Solid · meter     Dashed · adjusted"),color=subtle,fontSize=13.sp)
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
                if(data.size>4) Row(verticalAlignment=Alignment.CenterVertically) {
                    IconButton({c.zoom=minOf(90,c.zoom*2)}) { Text("−",fontSize=24.sp) }
                    Scrubber(result,preview,index,left,visibleCount,zone,Modifier.weight(1f)) { target ->
                        anchor=(target-visibleCount/2).coerceIn(0,data.size-visibleCount)
                        c.cursor=data[target].start
                    }
                    IconButton({c.zoom=maxOf(4,c.zoom/2)}) { Icon(Icons.Outlined.Add,"+") }
                }
                }
                }
                Spacer(Modifier.height(12.dp))
                Surface(shape=MaterialTheme.shapes.large,color=MeterPalette.panel,contentColor=Color.White) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            IconButton({select(index-1)},enabled=index>0) { Icon(Icons.Outlined.KeyboardArrowLeft,tr("Назад","Previous")) }
                            Text(b.title(step,zone),Modifier.weight(1f),fontWeight=FontWeight.SemiBold)
                            IconButton({select(index+1)},enabled=index<data.lastIndex) { Icon(Icons.Outlined.KeyboardArrowRight,tr("Далі","Next")) }
                        }
                        Text((if(b.split||b.corrected)"≈ " else "")+(b.value(metric)?.fmt() ?: "—")+" $suffix",fontSize=23.sp,fontWeight=FontWeight.Bold)
                        if(b.split && b.amount!=null) Text(tr("Розподілено між замірами","Interpolated between readings"))
                        if(b.gap) Text(tr("Частина витрати невідома","Missing consumption data"))
                        else if(b.corrected) Text(tr("З поправкою","Adjusted"))
                        if(b.provisional) Text(tr("Попередня оцінка","Provisional estimate"))
                        if(metric==2) Text(tr("На лічильнику","Meter")+" · "+b.sources.last().reading.value.fmt())
                        if(b.incomplete && step!=Step.READING) Text(tr("Покриття","Covered")+" · "+(b.covered/86400000.0).fmt()+tr(" діб"," days"))
                        if(c.temperature && b.temperature!=null) Text("${b.temperature.fmt()} °C")
                        TextButton({details=!details},colors=ButtonDefaults.textButtonColors(contentColor=MeterPalette.lime)) { Text(tr("Вихідні заміри","Source readings")+" · ${b.sources.size} ▾") }
                    }
                }
            }
            if(details) items(b.sources) { p ->
                TextButton({open(p.reading.id)},Modifier.fillMaxWidth()) {
                    Text(p.reading.time.label(zone)+" · "+p.reading.value.fmt()+
                        if(p.corrected) "\n${p.raw?.signed()} → ${p.delta?.signed() ?: "—"} · Δ ${p.offset.signed()}" else "")
                }
            }
            item {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Checkbox(correction,{toggle()});Text(tr("Поправка","Correction"))
                    Checkbox(c.temperature,{c.temperature=it;c.persist()});Text("°C")
                }
                Row {
                    TextButton({table=!table}) { Text(tr("Таблиця","Table")) }
                    TextButton({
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
                    }) { Text(tr("Експорт CSV","Export CSV")) }
                }
            }
            if(table) itemsIndexed(data) { i,row ->
                TextButton({select(i)},Modifier.fillMaxWidth()) { Text(row.title(step,zone)+"   "+(row.value(metric)?.fmt() ?: "—")+" $suffix") }
            }
        }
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
            val x=(if(active<0) index else active)*size.width/last
            drawLine(tint,Offset(x,4.dp.toPx()),Offset(x,size.height-4.dp.toPx()),4.dp.toPx())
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

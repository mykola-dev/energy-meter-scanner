package ds.meterscanner.ui.main

import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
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
import ds.meterscanner.BuildConfig
import ds.meterscanner.R
import ds.meterscanner.db.model.Snapshot
import ds.meterscanner.domain.analytics.*
import ds.meterscanner.domain.analytics.Range
import kotlinx.coroutines.*
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale
import androidx.fragment.app.FragmentActivity
import ds.meterscanner.ui.common.pickDateTime
import java.io.File
import android.util.Patterns

@Composable
private fun Form(content:@Composable ColumnScope.()->Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom=24.dp),
        verticalArrangement=Arrangement.spacedBy(MeterLayout.section),content=content)
}

@Composable
private fun Field(label:String,value:String,type:KeyboardType=KeyboardType.Text,
                  hidden:Boolean=false,icon:Int?=null,change:(String)->Unit) {
    Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Text(label,style=MaterialTheme.typography.labelLarge,color=subtle)
        OutlinedTextField(value,change,Modifier.fillMaxWidth().semantics { contentDescription=label },singleLine=true,
            leadingIcon=icon?.let { { Glyph(it,size=20) } },
            colors=OutlinedTextFieldDefaults.colors(
                unfocusedBorderColor=MaterialTheme.colorScheme.outlineVariant,
                unfocusedContainerColor=MaterialTheme.colorScheme.surface,
                focusedContainerColor=MaterialTheme.colorScheme.surface,
                unfocusedLeadingIconColor=subtle,focusedLeadingIconColor=accent),
            shape=MaterialTheme.shapes.medium,keyboardOptions=KeyboardOptions(keyboardType=type),
            visualTransformation=if(hidden) PasswordVisualTransformation() else VisualTransformation.None)
    }
}

@Composable
fun Login(vm:MainViewModel) {
    var email by rememberSaveable { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var show by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    val scope=rememberCoroutineScope()
    fun submit(register:Boolean) {
        error=!Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches()||pass.isBlank()
        if(error) return
        busy=true
        scope.launch {
            try {
                if(register) vm.auth.signUp(email.trim(),pass) else vm.auth.signIn(email.trim(),pass)
            } catch(e: Exception) {error=true}
            finally {busy=false}
        }
    }
    Box(Modifier.systemBarsPadding().imePadding().padding(24.dp)) {
        Form {
            Spacer(Modifier.height(18.dp))
            Surface(shape=MaterialTheme.shapes.large,color=MeterPalette.panel,contentColor=Color.White) {
                Column(Modifier.fillMaxWidth().padding(20.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        Glyph(R.drawable.journal_scan,size=30)
                        Text(tr("Лічильник","Meter Scanner"),style=MaterialTheme.typography.headlineLarge)
                    }
                    InstrumentScale()
                    Text(tr("Увійди, щоб відкрити свої заміри й фото.","Sign in to access your readings and photos."),color=MeterPalette.mutedOnPanel)
                }
            }
            Field("Email",email,KeyboardType.Email) {email=it}
            Field(tr("Пароль","Password"),pass,KeyboardType.Password,!show) {pass=it}
            Toggle(tr("Показати пароль","Show password"),show) {show=it}
            if(error) Text(tr("Перевір пошту, пароль і мережу","Check your email, password and connection"),color=MaterialTheme.colorScheme.error)
            if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            Primary(tr("Увійти","Sign in"),!busy) {submit(false)}
            MeterTextButton({submit(true)},Modifier.fillMaxWidth(),enabled=!busy) { Text(tr("Створити акаунт","Create account")) }
            OutlinedButton({ busy=true; scope.launch { try { vm.openDemo() } finally { busy=false } } },Modifier.fillMaxWidth().heightIn(min=48.dp),shape=MaterialTheme.shapes.medium,enabled=!busy) {Glyph(R.drawable.journal_bars,size=18);Spacer(Modifier.width(8.dp));Text(tr("Відкрити демо","Explore demo"))}
        }
    }
}

private class EditContext(val time:Long,val others:List<Reading>,val previous:Snapshot?,val duplicate:Boolean,val waiting:Boolean,val changed:Boolean)

@Composable
fun Entry(vm: MainViewModel,s:Session,log:Log,original:Snapshot?,initial:String,crop:String?,time:Long,
          zone:ZoneId,unit:String,correction:Boolean,scan:()->Unit,close:()->Unit) {
    val activity=LocalActivity.current as FragmentActivity
    val scope=rememberCoroutineScope()
    var value by rememberSaveable { mutableStateOf(initial) }
    var outside by rememberSaveable { mutableStateOf(original?.outsideTemp?.toString().orEmpty()) }
    var boiler by rememberSaveable { mutableStateOf((original?.boilerTemp ?: vm.prefs.boilerTemp).toString()) }
    var stamp by rememberSaveable { mutableLongStateOf(time) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    var discard by rememberSaveable { mutableStateOf(false) }
    var zoom by remember { mutableStateOf(false) }
    val parsed=value.replace(',','.').toDoubleOrNull()?.takeIf { it.isFinite() && it>=0 }
    val context by produceState<EditContext?>(null,log,original,stamp) {
        val selectedTime=stamp
        this.value=withContext(Dispatchers.Default) {
            val others=log.entries.filterNot { it.id==original?.id }
            EditContext(selectedTime,others.map { Reading(it.id!!,it.timestamp,it.value) },
                others.lastOrNull { it.timestamp<selectedTime }, others.any { it.timestamp==selectedTime },
                original!=null && log.pending.any { it.key==original.id },
                original!=null && !log.loading && original!=log.entries.find { it.id==original.id })
        }
    }
    val ready=context?.takeIf { it.time==stamp }
    val previous=ready?.previous
    val duplicate=ready?.duplicate==true
    val waiting=ready?.waiting==true
    val changed=ready?.changed==true
    val valid=ready!=null && parsed!=null && !duplicate && boiler.toIntOrNull()!=null &&
        (outside.isBlank() || outside.toIntOrNull()!=null) && stamp<=System.currentTimeMillis()
    val image=crop?.let(::File) ?: original?.let { vm.photo(s,log,it) }
    val sample=original?.takeIf { s.demo && it.id?.startsWith("demo")==true }?.value
    fun back() {
        if(!busy) {
            if(crop!=null || value!=initial || time!=stamp || outside!=original?.outsideTemp?.toString().orEmpty() ||
                boiler!=(original?.boilerTemp ?: vm.prefs.boilerTemp).toString()) discard=true else close()
        }
    }
    BackHandler { back() }
    if(discard) AlertDialog({discard=false},title={Text(tr("Відкинути зміни?","Discard changes?"))},
        confirmButton={MeterTextButton(close){Text(tr("Відкинути","Discard"))}},
        dismissButton={MeterTextButton({discard=false}){Text(tr("Назад","Back"))}})
    if(zoom) PhotoViewer(image,sample) { zoom=false }
    Form {
        Heading(if(original==null) tr("Новий замір","New reading") else tr("Показ лічильника","Reading"),::back)
        if (image!=null || sample!=null) {
            MeterPhoto(image, sample, Modifier.fillMaxWidth().aspectRatio(MeterLayout.photoAspect).clip(MaterialTheme.shapes.medium).clickable { zoom=true })
            Text(if (sample!=null) tr("Ілюстрація · демозамір","Illustration · sample reading")
                else tr("Торкнися фото для збільшення","Tap photo to enlarge"), color=subtle,
                style=MaterialTheme.typography.bodySmall)
        } else if (original!=null) Text(tr("Знімок не збережено","No photo saved"),color=subtle)
        Field(tr("Показ","Reading")+" · $unit",value,KeyboardType.Decimal,icon=R.drawable.journal_meter) {value=it}
        MeterTextButton({
            activity.pickDateTime(stamp,zone) { stamp=it }
        },Modifier.heightIn(min=MeterLayout.touch),contentPadding=MeterLayout.actionPadding) {
            Icon(Icons.Outlined.DateRange,null,Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(stamp.label(zone))
        }
        if(duplicate) Text(tr("У цей час уже є замір","Duplicate timestamp"),color=MaterialTheme.colorScheme.error)
        if(stamp>System.currentTimeMillis()) Text(tr("Майбутня дата","Future date"),color=MaterialTheme.colorScheme.error)
        if(previous!=null && parsed!=null) {
            val diff=parsed-previous.value
            FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Text(tr("Попередній","Previous")+" · "+previous.value.fmt(unit),color=subtle,style=MaterialTheme.typography.bodyMedium)
                Text("(${diff.signed(unit)} $unit)",color=accent,style=MaterialTheme.typography.labelLarge)
            }
            if(diff<0) {
                Text(if(-diff>=vm.prefs.correctionThreshold) tr("Великий спад · звір цифри","Large decrease · check digits")
                    else tr("Показ зменшився","Reading decreased"),color=MaterialTheme.colorScheme.error)
                if(correction && !duplicate) {
                    val estimate=key(ready,parsed) {
                        produceState<Point?>(null) {
                            this.value=withContext(Dispatchers.Default) {
                                val input=ready.others+Reading("",ready.time,parsed)
                                prepare(input,true,System.currentTimeMillis()).find { it.reading.id=="" }
                            }
                        }.value
                    }
                    Text(tr("Оцінка витрати","Usage estimate")+" · "+(estimate?.delta?.fmt(unit) ?: "—")+" $unit")
                }
            }
        }
        Field(tr("Надворі · °C","Outside · °C"),outside,KeyboardType.Text,icon=R.drawable.journal_temp) {outside=it}
        Field(tr("Котел · °C","Boiler · °C"),boiler,KeyboardType.Text,icon=R.drawable.journal_temp) {boiler=it}
        if(changed) Text(tr("Запис змінився. Відкрий його знову.","Reading changed. Reopen it."),color=MaterialTheme.colorScheme.error)
        if(waiting) Text(tr("Очікує синхронізації","Waiting for sync"))
        if(error) Text(tr("Не вдалося зберегти","Save failed"))
        Primary(tr("Зберегти","Save"),valid&&!changed&&!busy&&!waiting&&!log.loading&&!log.error) {
            busy=true
            scope.launch {
                try {
                    val row=Snapshot(parsed!!,outside.toIntOrNull(),boiler.toInt(),original?.image,stamp,original?.id)
                    vm.change(s,original,row,crop,initial.isNotEmpty() && original==null && stamp==time)
                    close()
                } catch(e:Exception) {error=true;busy=false}
            }
        }
        if(original==null) MeterTextButton(scan,Modifier.fillMaxWidth(),enabled=!busy) { Glyph(R.drawable.journal_scan,size=18);Spacer(Modifier.width(8.dp));Text(tr("Сканувати й зберегти","Scan and save")) }
    }
}

@Composable
private fun Toggle(label:String,value:Boolean,change:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
        .toggleable(value,role=Role.Checkbox,onValueChange=change).heightIn(min=52.dp)
        .padding(horizontal=12.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically) {
        Text(label,Modifier.weight(1f))
        Checkbox(value,null)
    }
}

@Composable
fun Settings(vm:MainViewModel,s:Session,log:Log,unit:String,changeUnit:(String)->Unit,back:()->Unit) {
    val prefs=vm.prefs
    var photos by remember { mutableStateOf(prefs.saveImages) }
    var weather by remember { mutableStateOf(prefs.saveTemperature) }
    var city by remember { mutableStateOf(prefs.city) }
    val scope=rememberCoroutineScope()
    @Composable fun number(label:String,initial:Int,range:IntRange,save:(Int)->Unit) {
        var input by rememberSaveable { mutableStateOf(initial.toString()) }
        Field(label,input,if(range.first<0) KeyboardType.Text else KeyboardType.Number) {
            input=it
            it.toIntOrNull()?.takeIf { n->n in range }?.let(save)
        }
        if(input.toIntOrNull()?.let {it in range}!=true) Text(tr("Некоректне число","Invalid number"),color=MaterialTheme.colorScheme.error)
    }
    Form {
        Heading(tr("Налаштування","Settings"),back)
        if(!s.demo) Text(s.email,color=subtle)
        for(op in log.pending) {
            Text((op.after ?: op.before)!!.date+" · "+(op.error ?: tr("У черзі","Queued")))
            if(op.error!=null) Row {
                MeterTextButton({vm.queue(s).schedule(op.key,true)}) {Text(tr("Повторити","Retry"))}
                if(op.error=="conflict") MeterTextButton({scope.launch(Dispatchers.IO){vm.queue(s).remove(op.key)}}) {
                    Text(tr("Лишити серверну версію","Keep server version"))
                }
            }
        }
        SectionLabel(R.drawable.journal_meter,tr("Облік","Meter"))
        val units=listOf(tr("од.","units"),"м³",tr("кВт·год","kWh"))
        Segments(units,units.indexOf(unit)) { changeUnit(units[it]) }
        number(tr("Поріг попередження","Warning threshold"),prefs.correctionThreshold,0..Int.MAX_VALUE){prefs.correctionThreshold=it}
        Text(tr("Поправка діє на всі спади незалежно від порога.","Correction applies to all decreases regardless of threshold."),color=subtle)
        HorizontalDivider()
        SectionLabel(R.drawable.journal_scan,tr("Камера","Camera"))
        Text(tr("Після збігу кадрів показ збережеться автоматично.","Matching frames save the reading automatically."),color=subtle,style=MaterialTheme.typography.bodyMedium)
        number(tr("Збігів поспіль","Matching frames"),prefs.scanVotes,1..100){prefs.scanVotes=it}
        number(tr("Впевненість · %","Confidence · %"),prefs.minConfidence,0..100){prefs.minConfidence=it}
        Toggle(tr("Зберігати фото","Save images"),photos){photos=it;prefs.saveImages=it}
        if(photos) number("JPEG · %",prefs.jpegQuality,0..100){prefs.jpegQuality=it}
        HorizontalDivider()
        SectionLabel(R.drawable.journal_temp,tr("Температура","Temperature"))
        number(tr("Котел · °C","Boiler · °C"),prefs.boilerTemp,-273..1000){prefs.boilerTemp=it}
        Toggle(tr("Погода","Weather"),weather){weather=it;prefs.saveTemperature=it}
        if(weather) Field(tr("Місто","City"),city){city=it;if(it.isNotBlank()) prefs.city=it.trim()}
        Text("v${BuildConfig.VERSION_NAME}",color=subtle,style=MaterialTheme.typography.bodySmall)
        MeterTextButton({vm.logout(s)},contentPadding=MeterLayout.actionPadding) {Text(if(s.demo) tr("Вийти з демо","Exit demo") else tr("Вийти","Sign out"))}
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun History(vm:MainViewModel,s:Session,log:Log,points:List<Point>,zone:ZoneId,unit:String,
            edit:(Snapshot?)->Unit,scan:()->Unit) {
    var filter by rememberSaveable { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var confirm by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val scope=rememberCoroutineScope()
    val filtered by produceState<Pair<Map<String,Point>,List<Snapshot>>?>(null,log,points,filter) {
        val choice=filter
        this.value=withContext(Dispatchers.Default) {
            val index=points.associateBy { it.reading.id }
            val pending=log.pending.mapTo(hashSetOf()) { it.key }
            index to log.entries.asReversed().filter { row ->
                val p=index[row.id]
                when(choice) {
                    1 -> (p?.raw ?: 0.0)<0
                    2 -> p?.corrected==true
                    3 -> p?.conflict==true || row.id in pending
                    else -> true
                }
            }
        }
    }
    val map=filtered?.first.orEmpty()
    val rows=filtered?.second.orEmpty()
    BackHandler(selected.isNotEmpty()) {selected=emptySet()}
    if(confirm) AlertDialog({confirm=false},
        title={ Text(tr("Видалити заміри","Delete readings")+" (${selected.size})?") },
        text={Text(tr("Витрату буде перераховано.","Usage will be recalculated."))},
        dismissButton={MeterTextButton({confirm=false}){Text(tr("Скасувати","Cancel"))}},
        confirmButton={MeterTextButton({
            confirm=false;busy=true
            val targets=rows.filter { it.id in selected }
            scope.launch {
                try { for(row in targets) vm.change(s,row,null) }
                catch(e:Exception){failure=true}
                finally {selected=emptySet();busy=false}
            }
        }){Text(tr("Видалити","Delete"))}})
    Column {
        Heading(if(selected.isEmpty()) tr("Історія","History")+" · ${rows.size}" else tr("Обрано","Selected")+" · ${selected.size}",wideActions=true) {
            if(selected.isEmpty()) {
                IconButton(scan,shape=MaterialTheme.shapes.small){Glyph(R.drawable.journal_scan,tr("Сканувати","Scan"))}
                IconButton({edit(null)},shape=MaterialTheme.shapes.small){Icon(Icons.Outlined.Add,tr("Додати","Add"))}
            } else {
                IconButton({selected=emptySet()},shape=MaterialTheme.shapes.small){Icon(Icons.Outlined.Close,tr("Скасувати","Cancel"))}
                IconButton({confirm=true},shape=MaterialTheme.shapes.small,enabled=!busy && log.pending.none { it.key in selected }) {
                    Icon(Icons.Outlined.Delete,tr("Видалити","Delete"))
                }
            }
        }
        if(failure) Text(tr("Помилка видалення","Delete failed"))
        Segments(listOf(tr("Усі","All"),tr("Спади","Drops"),tr("Поправки","Adjusted"),tr("Проблеми","Issues")),filter,filled=false) {
            filter=it;selected=emptySet()
        }
        Spacer(Modifier.height(8.dp))
        if(filtered!=null && rows.isEmpty() && !log.loading) Text(tr("Немає замірів","No readings"),color=subtle)
        Surface(shape=MaterialTheme.shapes.large) {
        LazyColumn {
            items(rows,key={it.id!!},contentType={"reading"}) { row ->
                val id=row.id!!
                val p=map[id]
                fun toggle(){ selected=if(id in selected) selected-id else selected+id }
                Row(Modifier.fillMaxWidth().background(if(id in selected) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent).combinedClickable(onLongClick={toggle()},onClick={
                    if(selected.isEmpty()) edit(row) else toggle()
                }).padding(horizontal=16.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically) {
                    if(selected.isNotEmpty()) Checkbox(id in selected,null,Modifier.padding(end=12.dp))
                    else {
                        val sample = row.takeIf { s.demo && id.startsWith("demo") }?.value
                        MeterPhoto(vm.photo(s,log,row),sample,Modifier.width(MeterLayout.photoWidth)
                            .aspectRatio(MeterLayout.photoAspect), compact=true)
                        Spacer(Modifier.width(MeterLayout.compact))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(row.value.fmt(unit)+" $unit",style=MaterialTheme.typography.titleMedium)
                        Text(row.timestamp.label(zone,"dd.MM.yy · HH:mm"),color=subtle,fontSize=12.sp)
                    }
                    Column(horizontalAlignment=Alignment.End) {
                        Text(p?.raw?.signed(unit) ?: "—",color=if((p?.raw ?: 0.0)<0) MaterialTheme.colorScheme.tertiary else accent,fontWeight=FontWeight.SemiBold)
                        if(p?.corrected==true) Text("≈ "+(p.delta?.fmt(unit) ?: "—"))
                        row.outsideTemp?.let { Text("$it °C",fontSize=12.sp,color=subtle) }
                    }
                }
                HorizontalDivider(Modifier.padding(horizontal=16.dp))
            }
        }
        }
    }
}

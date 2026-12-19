package ds.meterscanner.ui.main

import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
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
import coil3.compose.AsyncImage
import ds.meterscanner.R
import ds.meterscanner.db.model.Snapshot
import ds.meterscanner.domain.analytics.*
import ds.meterscanner.domain.analytics.Range
import kotlinx.coroutines.*
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import android.Manifest
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.fragment.app.FragmentActivity
import ds.meterscanner.ui.scanner.ScanContract
import org.koin.androidx.viewmodel.ext.android.viewModel
import androidx.core.content.edit

fun tr(uk: String, en: String) = if (Locale.getDefault().language == "uk") uk else en
private val labels = java.util.concurrent.ConcurrentHashMap<Pair<Locale,String>,DateTimeFormatter>()

fun Long.label(zone: ZoneId, pattern: String = "dd MMM yyyy · HH:mm") =
    local(zone).format(labels.computeIfAbsent(Locale.getDefault() to pattern) { (locale,fmt) ->
        DateTimeFormatter.ofPattern(fmt,locale)
    })

class MainActivity : FragmentActivity() {
    private val vm: MainViewModel by viewModel()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MeterTheme {
                val session by vm.session.collectAsStateWithLifecycle(Session("",""))
                Surface(Modifier.fillMaxSize(), color=MaterialTheme.colorScheme.background) {
                    val s = session
                    when {
                        s == null -> Login(vm)
                        s.uid.isEmpty() -> Box(contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                        else -> key(s.uid) { CompositionLocalProvider(LocalDemo provides s.demo) { Journal(vm,s) } }
                    }
                }
            }
        }
    }
}

@Composable
private fun Journal(vm: MainViewModel,s: Session) {
    val store = LocalContext.current.getSharedPreferences("journal_${s.uid}",0)
    var revision by remember { mutableIntStateOf(0) }
    val log by remember(revision) { vm.log(s) }.collectAsStateWithLifecycle(Log(emptyList(),loading=true))
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var page by rememberSaveable { mutableStateOf("") }
    var correction by remember { mutableStateOf(store.getBoolean("correct",true)) }
    var unit by remember { mutableStateOf(store.getString("unit",if(s.demo) "м³" else tr("од.","units"))!!) }
    val zone = remember(revision) {
        val id = store.getString("zone",null) ?: ZoneId.systemDefault().id.also { store.edit { putString("zone",it) } }
        ZoneId.of(id)
    }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now=System.currentTimeMillis(); delay(60000) } }
    val rows = log.entries
    // Recompute when readings change or a future-dated reading actually becomes current.
    val points by produceState<List<Point>>(emptyList(),rows,correction) {
        val input = withContext(Dispatchers.Default) {
            rows.map { Reading(it.id!!,it.timestamp,it.value,it.outsideTemp) }
        }
        while (isActive) {
            val at = System.currentTimeMillis()
            val (series,next) = withContext(Dispatchers.Default) {
                prepare(input,correction,at) to input.firstOrNull { it.time>at }?.time
            }
            value = series
            if (next == null) break
            delay((next-at).coerceAtLeast(1L))
        }
    }
    var originalJson by rememberSaveable { mutableStateOf<String?>(null) }
    val gson = remember { com.google.gson.Gson() }
    var crop by rememberSaveable { mutableStateOf<String?>(null) }
    var text by rememberSaveable { mutableStateOf("") }
    var time by rememberSaveable { mutableLongStateOf(0L) }
    var denied by rememberSaveable { mutableStateOf(false) }
    val messages = remember { SnackbarHostState() }
    val noticeScope = rememberCoroutineScope()
    val capture by vm.scanState.collectAsStateWithLifecycle()
    var scanOwner by rememberSaveable { mutableStateOf<String?>(null) }
    val scanner = rememberLauncherForActivityResult(ScanContract()) { scan ->
        if (scan != null && scanOwner == s.uid) {
            crop?.let { java.io.File(it).delete() }
            originalJson=null; crop=null; time=scan.time; text=""; page=""
            if (scan.value.isEmpty()) page="edit"
            else vm.submitScan(s,scan,log)
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) scanner.launch(Unit) else denied=true
    }
    val scan:()->Unit = {
        if (capture == null) {
            scanOwner=s.uid
            permission.launch(Manifest.permission.CAMERA)
        }
    }
    LaunchedEffect(capture) {
        val result=capture ?: return@LaunchedEffect
        if(result.outcome==MainViewModel.Outcome.SAVING) return@LaunchedEffect
        vm.acknowledge(result)
        if(result.owner!=s.uid) {
            result.scan.imagePath?.let { java.io.File(it).delete() }
            return@LaunchedEffect
        }
        val message=when(result.outcome) {
            MainViewModel.Outcome.SAVED -> {
                now=System.currentTimeMillis()
                tr("Збережено","Saved")+" · "+result.scan.value+" "+unit
            }
            MainViewModel.Outcome.DUPLICATE -> tr("Цей замір уже є в історії","Already recorded")
            else -> {
                crop=result.scan.imagePath; time=result.scan.time; text=result.scan.value; page="edit"
                tr("Не вдалося зберегти автоматично","Could not save automatically")
            }
        }
        noticeScope.launch { messages.showSnackbar(message) }
    }
    fun close() {
        crop?.let { java.io.File(it).delete() }
        page=""; crop=null; originalJson=null; text=""
    }
    fun edit(row: Snapshot?) {
        originalJson=row?.let { gson.toJson(it) }
        time=row?.timestamp ?: System.currentTimeMillis()
        text=row?.value?.toBigDecimal()?.stripTrailingZeros()?.toPlainString().orEmpty()
        page="edit"
    }
    val state = rememberSaveableStateHolder()
    val chart = remember(zone) { ChartOptions(store,zone) }
    val tabs = listOf(tr("Огляд","Overview"),tr("Графіки","Charts"),tr("Історія","History"))
    val icons = listOf(R.drawable.journal_home,R.drawable.journal_bars,R.drawable.journal_history)
    BackHandler(page.isNotEmpty() || tab!=0) { if (page.isNotEmpty()) close() else tab=0 }
    Scaffold(modifier=Modifier.imePadding(),snackbarHost={ SnackbarHost(messages) },bottomBar={
        if (page.isEmpty()) Surface {
            Row(Modifier.fillMaxWidth().navigationBarsPadding().selectableGroup().height(IntrinsicSize.Min)) {
                tabs.forEachIndexed { i, label ->
                    val active = tab == i
                    val tint = if (active) accent else subtle
                    Column(Modifier.weight(1f).fillMaxHeight().selectable(active, role=Role.Tab) { tab=i },
                        horizontalAlignment=Alignment.CenterHorizontally) {
                        Spacer(Modifier.fillMaxWidth().height(3.dp).background(if(active) MeterPalette.orange else Color.Transparent))
                        Spacer(Modifier.height(7.dp))
                        CompositionLocalProvider(LocalContentColor provides tint) {
                            Glyph(icons[i])
                            Text(label, Modifier.padding(top=2.dp,bottom=8.dp), style=MaterialTheme.typography.labelMedium,
                                fontWeight=if(active) FontWeight.Bold else FontWeight.Medium)
                        }
                    }
                }
            }
        }
    }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().padding(horizontal=MeterLayout.screen)) {
            if (log.loading || capture!=null) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (log.error) MeterTextButton({ revision++ }) { Text(tr("Помилка читання · Повторити","Read failed · Retry")) }
            if (log.pending.isNotEmpty() && page.isEmpty()) MeterTextButton({page="settings"}) {
                Text(tr("На пристрої · очікують","On device · pending")+" ${log.pending.size}  →")
            }
            if (denied) MeterTextButton({denied=false;edit(null)}) {
                Text(tr("Немає доступу до камери · Ввести вручну","Camera denied · Enter manually"))
            }
            when(page) {
                "edit" -> {
                    val original=remember(originalJson) { originalJson?.let { gson.fromJson(it,Snapshot::class.java) } }
                    key(time,crop,originalJson) {
                        Entry(vm,s,log,original,text,crop,time,zone,unit,correction,scan) {
                            now=System.currentTimeMillis();close()
                        }
                    }
                }
                "settings" -> Settings(vm,s,log,unit,{ unit=it;store.edit { putString("unit",it) } },::close)
                else -> state.SaveableStateProvider(tab) {
                    when(tab) {
                        0 -> Overview(points,zone,unit,now,{page="settings"},scan,{edit(null)},
                            { rows.findLast { it.id==points.lastOrNull()?.reading?.id }?.let { edit(it) } },{chart.season();chart.cursor=it;tab=1})
                        1 -> Charts(points,chart,unit,now,correction,{
                            correction=!correction;store.edit { putBoolean("correct",correction) }
                        }) { id -> rows.find { it.id==id }?.let { edit(it) } }
                        else -> History(vm,s,log,points,zone,unit,::edit,scan)
                    }
                }
            }
        }
    }
}

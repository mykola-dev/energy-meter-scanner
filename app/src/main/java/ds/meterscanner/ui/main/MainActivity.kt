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
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import android.Manifest
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.fragment.app.FragmentActivity
import ds.meterscanner.ui.scanner.ScanContract
import org.koin.androidx.viewmodel.ext.android.viewModel
import androidx.core.content.edit

fun tr(uk: String, en: String) = if (Locale.getDefault().language == "uk") uk else en
private val numericFormat = ThreadLocal.withInitial {
    java.text.NumberFormat.getNumberInstance().apply { maximumFractionDigits = 3 }
}
private val labels = java.util.concurrent.ConcurrentHashMap<String, DateTimeFormatter>()
fun Double.fmt() = numericFormat.get()!!.format(this)
fun Double.signed() = (if (this > 0) "+" else "") + fmt()
fun Long.label(zone: ZoneId, pattern: String = "dd MMM yyyy · HH:mm") = local(zone).format(labels.computeIfAbsent(pattern) { DateTimeFormatter.ofPattern(it) })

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
                        else -> key(s.uid) { Journal(vm,s) }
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
    val scanner = rememberLauncherForActivityResult(ScanContract()) { scan ->
        if (scan != null) {
            crop?.let { java.io.File(it).delete() }
            originalJson=null; crop=scan.imagePath; time=scan.time; text=scan.value; page="edit"
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) scanner.launch(Unit) else denied=true
    }
    val scan = { permission.launch(Manifest.permission.CAMERA) }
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
    val icons = listOf(Icons.Outlined.Home,Icons.Outlined.DateRange,Icons.Outlined.List)
    BackHandler(page.isNotEmpty() || tab!=0) { if (page.isNotEmpty()) close() else tab=0 }
    Scaffold(modifier=Modifier.imePadding(),bottomBar={
        if (page.isEmpty()) NavigationBar(containerColor=MaterialTheme.colorScheme.surface) {
            tabs.forEachIndexed { i,label ->
                NavigationBarItem(tab==i,{tab=i},{if (i==1) Icon(androidx.compose.ui.res.painterResource(ds.meterscanner.R.drawable.ic_timeline),null,Modifier.size(24.dp)) else Icon(icons[i],null)},label={ Text(label) })
            }
        }
    }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().padding(horizontal=MeterLayout.screen)) {
            if (s.demo) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(tr("ДЕМО · приклади", "DEMO · samples"), Modifier.weight(1f), color=accent,
                    style=MaterialTheme.typography.labelMedium)
                TextButton({ vm.logout(s) }) { Text(tr("До входу →", "Sign in →"),style=MaterialTheme.typography.labelMedium) }
            }
            if (log.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (log.error) TextButton({ revision++ }) { Text(tr("Помилка читання · Повторити","Read failed · Retry")) }
            if (log.pending.isNotEmpty() && page.isEmpty()) TextButton({page="settings"}) {
                Text(tr("На пристрої · очікують","On device · pending")+" ${log.pending.size}  →")
            }
            if (denied) TextButton({denied=false;edit(null)}) {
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
                            { rows.lastOrNull()?.let { edit(it) } },{chart.season();tab=1})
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

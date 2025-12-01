package com.example.newtes

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import coil.compose.AsyncImage
import com.android.volley.Request
import com.android.volley.toolbox.StringRequest
import com.android.volley.toolbox.Volley
import com.example.newtes.ml.FaceNetModel
import com.example.newtes.ui.theme.NewTesTheme
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.Executors

// ==========================================
// 1. DATA MODELS & NAVIGATION
// ==========================================

data class UserProfile(
    val username: String = "...",
    val nitad: String = "...",
    val namaLengkap: String = "...",
    val jabatan: String = "...",
    val cabang: String = "...",
    val lokasi: String = "..."
)

data class AttendanceRecord(
    val date: String, val day: String, val clockIn: String, val clockOut: String, val isLate: Boolean = false
)

data class LemburResponse(val message: String, val file_disimpan: String)

sealed class Screen(val route: String) {
    object Home : Screen("home_main")
    object Lembur : Screen("lembur")
    object Profile : Screen("profile")
    object PengajuanCuti : Screen("pengajuan_cuti")
    object FaceAbsen : Screen("face_absen")
    object FaceRegister : Screen("face_register")
    object FaceConfirmation : Screen("face_confirmation")
    object ConfirmAttendance : Screen("confirm_attendance/{scanResult}/{attendanceType}") {
        fun createRoute(scanResult: String, attendanceType: String): String {
            val encodedResult = URLEncoder.encode(scanResult, StandardCharsets.UTF_8.toString())
            return "confirm_attendance/$encodedResult/$attendanceType"
        }
    }
}

class HomeActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val initialTheme = ThemeManager.getTheme(LocalContext.current)
            val isDarkTheme = remember { mutableStateOf(initialTheme) }

            // Theme diterapkan DI SINI (Root Level)
            NewTesTheme(darkTheme = isDarkTheme.value) {
                MainAppScreen(isDarkThemeState = isDarkTheme)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainAppScreen(
    viewModel: MainViewModel = viewModel(),
    isDarkThemeState: MutableState<Boolean>
) {
    val navController = rememberNavController()
    val context = LocalContext.current

    val onThemeChange: (Boolean) -> Unit = { isDark ->
        isDarkThemeState.value = isDark
        ThemeManager.saveTheme(context, isDark)
    }

    // Ambil Data ViewModel
    val userProfile by viewModel.userProfile
    val attendanceStatus by viewModel.attendanceStatus
    val isClockedIn by viewModel.isClockedIn
    val isClockedOut by viewModel.isClockedOut
    val attendanceHistory = viewModel.attendanceHistory
    val lemburStatus by viewModel.lemburStatus
    val isLemburClockedIn by viewModel.isLemburClockedIn
    val isLemburClockedOut by viewModel.isLemburClockedOut
    val lemburHistory = viewModel.lemburHistory
    val fileUriString by viewModel.fileUriString

    val bottomNavItems = listOf(Screen.Home, Screen.Lembur, Screen.Profile)

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.fetchData(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            delay(30000L)
            viewModel.fetchData(context)
        }
    }

    // --- PERBAIKAN: HAPUS NewTesTheme DI SINI (SUDAH ADA DI ONCREATE) ---
    Scaffold(
        bottomBar = {
            val navBackStackEntry by navController.currentBackStackEntryAsState()
            val currentRoute = navBackStackEntry?.destination?.route
            val showBottomBar = currentRoute in listOf(Screen.Home.route, Screen.Lembur.route, Screen.Profile.route)

            if (showBottomBar) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 5.dp) {
                    bottomNavItems.forEach { item ->
                        NavigationBarItem(
                            selected = currentRoute == item.route,
                            onClick = {
                                navController.navigate(item.route) {
                                    popUpTo(navController.graph.startDestinationId) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = {
                                when (item) {
                                    is Screen.Home -> Icon(Icons.Filled.Home, "Home")
                                    is Screen.Lembur -> Icon(Icons.Filled.Notifications, "Lembur")
                                    is Screen.Profile -> Icon(Icons.Filled.Person, "Profile")
                                    else -> {}
                                }
                            },
                            label = {
                                when (item) {
                                    is Screen.Home -> Text("Home")
                                    is Screen.Lembur -> Text("Lembur")
                                    is Screen.Profile -> Text("Profile")
                                    else -> {}
                                }
                            }
                        )
                    }
                }
            }
        }
    ) { paddingValues ->
        NavHost(
            navController = navController,
            startDestination = Screen.Home.route,
            modifier = Modifier.padding(paddingValues)
        ) {
            composable(Screen.Home.route) {
                HomeScreenContent(
                    userProfile = userProfile,
                    navController = navController,
                    attendanceStatus = attendanceStatus,
                    isClockedIn = isClockedIn,
                    isClockedOut = isClockedOut,
                    history = attendanceHistory.toMutableList(),
                    onLogoutClick = { viewModel.doLogout(context) }
                )
            }
            composable(Screen.FaceAbsen.route) {
                FaceAbsenScreen(navController, viewModel, isRegistration = false)
            }
            composable(Screen.FaceRegister.route) {
                FaceAbsenScreen(navController, viewModel, isRegistration = true)
            }
            composable(Screen.FaceConfirmation.route) {
                FaceConfirmationScreen(navController, viewModel)
            }
            composable(
                route = Screen.ConfirmAttendance.route,
                arguments = listOf(
                    navArgument("scanResult") { type = NavType.StringType },
                    navArgument("attendanceType") { type = NavType.StringType }
                )
            ) { backStackEntry ->
                val scanResult = URLDecoder.decode(backStackEntry.arguments?.getString("scanResult") ?: "", StandardCharsets.UTF_8.toString())
                val attendanceType = backStackEntry.arguments?.getString("attendanceType") ?: "in"
                ConfirmationScreen(
                    navController = navController,
                    qrCodeId = scanResult,
                    attendanceType = attendanceType,
                    fileUriString = fileUriString,
                    onConfirm = { _, _ ->
                        viewModel.fetchData(context)
                        navController.popBackStack()
                    }
                )
            }
            composable(Screen.Lembur.route) {
                LemburScreen(
                    userProfile = userProfile,
                    navController = navController,
                    lemburStatus = lemburStatus,
                    isLemburClockedIn = isLemburClockedIn,
                    isLemburClockedOut = isLemburClockedOut,
                    history = lemburHistory.toMutableList(),
                    fileUriString = fileUriString,
                    onFileSelected = viewModel::onFileSelected,
                    onLogoutClick = { viewModel.doLogout(context) },
                    onClearFile = viewModel::onClearFile
                )
            }
            composable(Screen.Profile.route) {
                ProfileScreen(
                    userProfile = userProfile,
                    onLogoutClick = { viewModel.doLogout(context) },
                    isDarkTheme = isDarkThemeState.value,
                    onThemeChange = onThemeChange,
                    navController = navController
                )
            }
            composable(Screen.PengajuanCuti.route) {
                PengajuanCutiScreen(navController = navController)
            }
        }
    }
}

// ==========================================
// 3. UI SCREENS & COMPONENTS
// ==========================================

@Composable
fun MainScreenBackground(content: @Composable () -> Unit) {
    val backgroundBrush = Brush.verticalGradient(
        colors = listOf(
            MaterialTheme.colorScheme.primary.copy(alpha = 0.1f),
            MaterialTheme.colorScheme.background,
            MaterialTheme.colorScheme.background
        )
    )
    Box(modifier = Modifier.fillMaxSize().background(backgroundBrush)) {
        content()
    }
}

@Composable
fun HomeScreenContent(
    userProfile: UserProfile?,
    navController: NavHostController,
    attendanceStatus: String,
    isClockedIn: Boolean,
    isClockedOut: Boolean,
    history: MutableList<AttendanceRecord>,
    onLogoutClick: () -> Unit
) {
    MainScreenBackground {
        LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp)) {
            item { UserHeader(userProfile = userProfile, onLogoutClick = onLogoutClick); Spacer(modifier = Modifier.height(24.dp)) }
            item { ClockSection(navController, attendanceStatus, isClockedIn, isClockedOut, isLembur = false); Spacer(modifier = Modifier.height(24.dp)) }
            item { CutiCard(onClick = { navController.navigate(Screen.PengajuanCuti.route) }); Spacer(modifier = Modifier.height(24.dp)) }
            item {
                Row(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(imageVector = Icons.Filled.History, contentDescription = "History Icon", tint = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.width(12.dp))
                    Text("Riwayat Kehadiran", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                }
                Spacer(modifier = Modifier.height(8.dp))
            }
            if (history.isEmpty()) {
                item { Box(modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) { Text(text = "Memuat riwayat...", color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)) } }
            } else {
                items(history) { record -> HistoryItem(record = record); Spacer(modifier = Modifier.height(12.dp)) }
            }
        }
    }
}

@Composable
fun ClockSection(
    navController: NavHostController,
    attendanceStatus: String,
    isClockedIn: Boolean,
    isClockedOut: Boolean,
    isLembur: Boolean = false
) {
    val context = LocalContext.current
    var currentTime by remember { mutableStateOf("--:--:--") }
    var currentDate by remember { mutableStateOf("") }

    val prefs = remember { context.getSharedPreferences("SITEKAD_PREFS", Context.MODE_PRIVATE) }
    val metodeAbsen = prefs.getString("METODE_ABSEN", "QR") ?: "QR"

    val scanLauncher = rememberLauncherForActivityResult(contract = ScanContract()) { result ->
        if (result.contents != null) {
            val idLokasi = result.contents
            val type = if (!isClockedIn) (if (isLembur) "in-lembur" else "in") else (if (isLembur) "out-lembur" else "out")
            navController.navigate(Screen.ConfirmAttendance.createRoute(idLokasi, type))
        } else {
            Toast.makeText(context, "Scan Dibatalkan", Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(Unit) {
        val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
        val dateFormat = SimpleDateFormat("EEEE, dd MMMM yyyy", Locale("id", "ID"))
        while (true) {
            val now = Date()
            currentTime = timeFormat.format(now)
            currentDate = dateFormat.format(now)
            delay(1000)
        }
    }

    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), elevation = CardDefaults.cardElevation(defaultElevation = 4.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(modifier = Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(text = currentTime, fontSize = 56.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            Text(text = currentDate, fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f))
            Spacer(modifier = Modifier.height(16.dp)); Divider(); Spacer(modifier = Modifier.height(16.dp))
            Text("Status Kehadiran Anda:", color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
            Text(text = attendanceStatus, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = if (isClockedIn && !isClockedOut) Color(0xFF2ECC71) else MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center)
            Spacer(modifier = Modifier.height(24.dp))

            val onClockAction: () -> Unit = {
                if (isLembur) {
                    val options = ScanOptions().apply { setPrompt("Arahkan kamera ke QR Code Absensi"); setBeepEnabled(true); setOrientationLocked(true) }
                    scanLauncher.launch(options)
                } else {
                    if (metodeAbsen == "FACE") navController.navigate(Screen.FaceAbsen.route)
                    else {
                        val options = ScanOptions().apply { setPrompt("Arahkan kamera ke QR Code Absensi"); setBeepEnabled(true); setOrientationLocked(true) }
                        scanLauncher.launch(options)
                    }
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Button(onClick = onClockAction, modifier = Modifier.weight(1f).height(50.dp), enabled = !isClockedIn, shape = RoundedCornerShape(12.dp)) { Text(if(isLembur) "Clock In Lembur" else "Clock In", fontWeight = FontWeight.Bold) }
                Button(onClick = onClockAction, modifier = Modifier.weight(1f).height(50.dp), enabled = isClockedIn && !isClockedOut, shape = RoundedCornerShape(12.dp)) { Text(if(isLembur) "Clock Out Lembur" else "Clock Out", fontWeight = FontWeight.Bold) }
            }
        }
    }
}

@Composable
fun ConfirmationScreen(navController: NavHostController, qrCodeId: String, attendanceType: String, fileUriString: String?, onConfirm: (String, String) -> Unit) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var currentLocation by remember { mutableStateOf<Location?>(null) }
    var locationFetchStatus by remember { mutableStateOf("Meminta izin lokasi...") }
    var isSubmitting by remember { mutableStateOf(false) }
    val timeNow = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
    val dateNow = SimpleDateFormat("EEEE, dd MMMM yyyy", Locale("id", "ID")).format(Date())
    val fusedLocationClient = remember { LocationServices.getFusedLocationProviderClient(context) }

    val permissionLauncher = rememberLauncherForActivityResult(contract = ActivityResultContracts.RequestMultiplePermissions()) { permissions ->
        if (permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true || permissions[Manifest.permission.ACCESS_COARSE_LOCATION] == true) {
            locationFetchStatus = "Mencari lokasi Anda..."
            if (ActivityCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                fusedLocationClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, CancellationTokenSource().token).addOnSuccessListener { location: Location? -> currentLocation = location; locationFetchStatus = if (location != null) "Lokasi ditemukan!" else "Gagal mendapatkan lokasi." }
            }
        } else {
            locationFetchStatus = "Izin lokasi ditolak."; Toast.makeText(context, "Aplikasi memerlukan izin lokasi", Toast.LENGTH_LONG).show(); navController.popBackStack()
        }
    }

    LaunchedEffect(Unit) {
        if (ActivityCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            fusedLocationClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, CancellationTokenSource().token).addOnSuccessListener { location: Location? -> currentLocation = location; locationFetchStatus = if (location != null) "Lokasi ditemukan!" else "Gagal mendapatkan lokasi." }
        } else { permissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) }
    }

    Surface(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Text(text = "Konfirmasi Absensi: $attendanceType", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(24.dp))
            Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Waktu: $timeNow"); Text("Tanggal: $dateNow"); Text("Lokasi ID: $qrCodeId"); Text("Status GPS: $locationFetchStatus", color = if(currentLocation!=null) Color.Green else Color.Red)
                }
            }
            Spacer(modifier = Modifier.height(32.dp))
            Button(onClick = {
                isSubmitting = true
                if (currentLocation == null) { Toast.makeText(context, "Gagal GPS", Toast.LENGTH_LONG).show(); isSubmitting = false; return@Button }
                val token = "Bearer ${context.getSharedPreferences("SITEKAD_PREFS", Context.MODE_PRIVATE).getString("jwt_token", "")}"

                if (attendanceType == "in-lembur") {
                    coroutineScope.launch {
                        val fileUri = fileUriString?.toUri()
                        if (fileUri == null) { isSubmitting = false; return@launch }
                        val stream = context.contentResolver.openInputStream(fileUri)
                        val reqFile = stream?.readBytes()?.toRequestBody("image/*".toMediaTypeOrNull())
                        val body = MultipartBody.Part.createFormData("spl_file", "spl.jpg", reqFile!!)
                        try {
                            val lat = currentLocation!!.latitude.toString().toRequestBody("text/plain".toMediaTypeOrNull())
                            val lon = currentLocation!!.longitude.toString().toRequestBody("text/plain".toMediaTypeOrNull())
                            val aid = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID).toRequestBody("text/plain".toMediaTypeOrNull())
                            val qr = qrCodeId.toRequestBody("text/plain".toMediaTypeOrNull())

                            val res = RetrofitClient.instance.startLembur(token, body, lat, lon, aid, qr)
                            if(res.isSuccessful) { onConfirm(timeNow, qrCodeId) } else { Toast.makeText(context, "Gagal Lembur", Toast.LENGTH_SHORT).show() }
                        } catch(e:Exception){ Toast.makeText(context, "Err: ${e.message}", Toast.LENGTH_SHORT).show() }
                        finally { isSubmitting = false }
                    }
                } else {
                    val url = if (attendanceType == "out-lembur") "https://sitekadfacebe-production.up.railway.app/v1/api/lembur/end" else "https://sitekadfacebe-production.up.railway.app/v1/api/absensi"
                    val method = if (attendanceType == "out-lembur") Request.Method.PUT else Request.Method.POST
                    val req = object : StringRequest(method, url, { onConfirm(timeNow, qrCodeId); isSubmitting = false }, { isSubmitting = false }) {
                        override fun getHeaders() = mapOf("Authorization" to token).toMutableMap()
                        override fun getBodyContentType() = "application/json; charset=utf-8"
                        override fun getBody(): ByteArray {
                            val json = JSONObject()
                            json.put("latitude", currentLocation!!.latitude)
                            json.put("longitude", currentLocation!!.longitude)
                            json.put("android_id", Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID))
                            if(attendanceType != "out-lembur") json.put("kodeqr", qrCodeId)
                            return json.toString().toByteArray(Charsets.UTF_8)
                        }
                    }
                    Volley.newRequestQueue(context).add(req)
                }
            }, enabled = currentLocation != null && !isSubmitting, modifier = Modifier.fillMaxWidth()) {
                if(isSubmitting) CircularProgressIndicator(color = Color.White) else Text("Kirim Absen")
            }
            TextButton(onClick = { navController.popBackStack() }) { Text("Batal") }
        }
    }
}

@Composable
fun LemburScreen(
    userProfile: UserProfile?, navController: NavHostController, lemburStatus: String,
    isLemburClockedIn: Boolean, isLemburClockedOut: Boolean, history: MutableList<AttendanceRecord>,
    fileUriString: String?, onFileSelected: (Uri?) -> Unit, onLogoutClick: () -> Unit, onClearFile: () -> Unit
) {
    val fileUri = fileUriString?.toUri()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { onFileSelected(it) }
    MainScreenBackground {
        LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(24.dp)) {
            item { UserHeader(userProfile, onLogoutClick); Spacer(modifier = Modifier.height(24.dp)) }
            item { Text("Pengajuan Lembur", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold); Spacer(modifier = Modifier.height(24.dp)) }
            if (!isLemburClockedOut) {
                item { Text("1. Upload SPL", fontWeight = FontWeight.Bold); Spacer(modifier = Modifier.height(16.dp))
                    FilePickerBox(fileUri, { launcher.launch("image/*") }, onClearFile, "Pilih Gambar SPL")
                }
                if (fileUriString != null || isLemburClockedIn) {
                    item { Spacer(modifier = Modifier.height(24.dp)); Text("2. Absensi Lembur", fontWeight = FontWeight.Bold); Spacer(modifier = Modifier.height(16.dp))
                        ClockSection(navController, lemburStatus, isLemburClockedIn, isLemburClockedOut, true)
                    }
                }
            } else { item { Text("Lembur Selesai Hari Ini", color = MaterialTheme.colorScheme.primary) } }
            item { Spacer(modifier = Modifier.height(24.dp)); Text("Riwayat Lembur", fontWeight = FontWeight.Bold); Spacer(modifier = Modifier.height(8.dp)) }
            items(history) { record -> HistoryItem(record); Spacer(modifier = Modifier.height(12.dp)) }
        }
    }
}

@Composable
fun ProfileScreen(
    userProfile: UserProfile?,
    onLogoutClick: () -> Unit,
    isDarkTheme: Boolean,
    onThemeChange: (Boolean) -> Unit,
    navController: NavHostController
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("SITEKAD_PREFS", Context.MODE_PRIVATE) }
    var isFaceMode by remember { mutableStateOf(prefs.getString("METODE_ABSEN", "QR") == "FACE") }

    var isFaceRegistered by remember { mutableStateOf(false) }
    var isLoadingStatus by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        val token = "Bearer ${prefs.getString("jwt_token", "")}"
        try {
            val response = RetrofitClient.instance.checkFaceStatus(token)
            if (response.isSuccessful) {
                isFaceRegistered = response.body()?.isRegistered == true
            }
        } catch (e: Exception) {
            Log.e("Profile", "Gagal cek status: ${e.message}")
        } finally {
            isLoadingStatus = false
        }
    }

    MainScreenBackground {
        Column(modifier = Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (userProfile == null) CircularProgressIndicator() else {
                Spacer(modifier = Modifier.height(32.dp))
                Image(painter = painterResource(id = R.drawable.logo), contentDescription = null, modifier = Modifier.size(120.dp).clip(CircleShape).border(4.dp, MaterialTheme.colorScheme.primary, CircleShape))
                Spacer(modifier = Modifier.height(16.dp))
                Text(userProfile.namaLengkap, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(32.dp))

                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column {
                        Row(modifier = Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Mode Gelap", fontWeight = FontWeight.SemiBold)
                            Switch(checked = isDarkTheme, onCheckedChange = onThemeChange)
                        }
                        Divider(modifier = Modifier.padding(horizontal = 16.dp))
                        Row(modifier = Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column { Text(if(isFaceMode) "Metode: Wajah" else "Metode: QR", fontWeight = FontWeight.SemiBold); Text(if(isFaceMode) "Absen Kamera" else "Scan QR", style = MaterialTheme.typography.bodySmall) }
                            Switch(checked = isFaceMode, onCheckedChange = { isActive -> isFaceMode = isActive; prefs.edit().putString("METODE_ABSEN", if (isActive) "FACE" else "QR").apply() })
                        }
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))

                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("Status Biometrik", fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.height(12.dp))
                        if (isLoadingStatus) CircularProgressIndicator(modifier = Modifier.size(24.dp))
                        else {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(if(isFaceRegistered) Icons.Filled.CheckCircle else Icons.Filled.Warning, null, tint = if(isFaceRegistered) Color(0xFF2ECC71) else MaterialTheme.colorScheme.error)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(if(isFaceRegistered) "Wajah Terdaftar" else "Belum Terdaftar", color = if(isFaceRegistered) Color(0xFF2ECC71) else MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                            }
                            if (!isFaceRegistered) {
                                Spacer(modifier = Modifier.height(16.dp))
                                Button(onClick = { navController.navigate(Screen.FaceRegister.route) }, modifier = Modifier.fillMaxWidth()) { Text("Daftarkan Wajah") }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.weight(1f))
                Button(onClick = onLogoutClick, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text("LOGOUT") }
            }
        }
    }
}

@Composable
fun ProfileInfoItem(icon: ImageVector, label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(imageVector = icon, contentDescription = label, tint = MaterialTheme.colorScheme.primary)
        Spacer(modifier = Modifier.width(16.dp))
        Column { Text(text = label, style = MaterialTheme.typography.bodySmall); Text(text = value, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold) }
    }
}

@Composable
fun FilePickerBox(fileUri: Uri?, onClick: () -> Unit, onClearImage: () -> Unit, promptText: String) {
    Card(shape = RoundedCornerShape(16.dp), elevation = CardDefaults.cardElevation(2.dp), colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surface)) {
        Box(modifier = Modifier.fillMaxWidth().height(200.dp).clickable(onClick = onClick)) {
            if (fileUri == null) { Column(modifier = Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) { Icon(Icons.Filled.CloudUpload, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(48.dp)); Text(promptText, color = MaterialTheme.colorScheme.primary) } }
            else { AsyncImage(model = fileUri, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop); IconButton(onClick = onClearImage, modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).background(MaterialTheme.colorScheme.surface.copy(0.5f), CircleShape)) { Icon(Icons.Filled.Close, null) } }
        }
    }
}

fun getFileName(context: Context, uri: Uri): String? {
    var fileName: String? = null
    if (uri.scheme == "content") {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIndex >= 0) fileName = cursor.getString(nameIndex)
            }
        }
    }
    return fileName
}

@Composable
fun UserHeader(userProfile: UserProfile?, onLogoutClick: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Image(painter = painterResource(id = R.drawable.logo), contentDescription = null, modifier = Modifier.size(50.dp).clip(CircleShape).border(2.dp, MaterialTheme.colorScheme.primary, CircleShape))
        Spacer(modifier = Modifier.width(16.dp))
        Column { Text(userProfile?.namaLengkap ?: "Memuat...", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold); Text(userProfile?.nitad ?: "", style = MaterialTheme.typography.bodyMedium) }
        Spacer(modifier = Modifier.weight(1f))
        IconButton(onClick = onLogoutClick) { Icon(Icons.AutoMirrored.Filled.ExitToApp, null) }
    }
}

@Composable
fun HistoryItem(record: AttendanceRecord) {
    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceVariant.copy(0.5f))) {
        Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.size(40.dp).clip(CircleShape).background(if (record.isLate) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) { Icon(if (record.isLate) Icons.Default.Warning else Icons.Default.CheckCircle, null, tint = if (record.isLate) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer) }
            Spacer(modifier = Modifier.width(16.dp))
            Column { Text("${record.day}, ${record.date}", fontWeight = FontWeight.Bold); Text("Masuk: ${record.clockIn} - Keluar: ${record.clockOut}", style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

@Composable
fun CutiCard(onClick: () -> Unit) {
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), elevation = CardDefaults.cardElevation(4.dp), colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surface)) {
        Row(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.EventAvailable, null, modifier = Modifier.size(40.dp).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape).padding(8.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) { Text("Pengajuan Cuti", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold); Text("Ajukan cuti dengan surat", style = MaterialTheme.typography.bodySmall) }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
        }
    }
}

// --- WARNA CUSTOM (RENAME BIAR GAK BENTROK) ---
@Composable
fun cutiInputColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = MaterialTheme.colorScheme.primary,
    unfocusedBorderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f),
    focusedLabelColor = MaterialTheme.colorScheme.primary,
    unfocusedLabelColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
    cursorColor = MaterialTheme.colorScheme.primary,
    focusedLeadingIconColor = MaterialTheme.colorScheme.primary,
    unfocusedLeadingIconColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PengajuanCutiScreen(navController: NavHostController) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var alasan by remember { mutableStateOf("") }
    var deskripsi by remember { mutableStateOf("") }
    var fileUri by remember { mutableStateOf<Uri?>(null) }
    var isAlasanExpanded by remember { mutableStateOf(false) }
    val daftarAlasan = listOf("Sakit", "Cuti Tahunan", "Keperluan Mendesak", "Lainnya")
    var tanggalMulai by remember { mutableStateOf("") }
    var tanggalSelesai by remember { mutableStateOf("") }
    var showTglMulaiPicker by remember { mutableStateOf(false) }
    var showTglSelesaiPicker by remember { mutableStateOf(false) }
    val dateFormatter = remember { SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()) }
    var isLoading by remember { mutableStateOf(false) }
    val imagePickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { fileUri = it }

    if (showTglMulaiPicker) { val state = rememberDatePickerState(); DatePickerDialog(onDismissRequest = { showTglMulaiPicker = false }, confirmButton = { TextButton(onClick = { state.selectedDateMillis?.let { tanggalMulai = dateFormatter.format(Date(it)) }; showTglMulaiPicker = false }) { Text("OK") } }) { DatePicker(state = state) } }
    if (showTglSelesaiPicker) { val state = rememberDatePickerState(); DatePickerDialog(onDismissRequest = { showTglSelesaiPicker = false }, confirmButton = { TextButton(onClick = { state.selectedDateMillis?.let { tanggalSelesai = dateFormatter.format(Date(it)) }; showTglSelesaiPicker = false }) { Text("OK") } }) { DatePicker(state = state) } }

    val dateColors = OutlinedTextFieldDefaults.colors(disabledTextColor = MaterialTheme.colorScheme.onSurface, disabledBorderColor = MaterialTheme.colorScheme.onSurface.copy(0.3f), disabledLabelColor = MaterialTheme.colorScheme.onSurface.copy(0.7f), disabledTrailingIconColor = MaterialTheme.colorScheme.primary)

    Scaffold(topBar = { TopAppBar(title = { Text("Pengajuan Cuti") }, navigationIcon = { IconButton(onClick = { navController.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } }) }) { padding ->
        LazyColumn(modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            item { Spacer(modifier = Modifier.height(16.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Box(Modifier.weight(1f).clickable { showTglMulaiPicker = true }) { OutlinedTextField(value = tanggalMulai, onValueChange = {}, label = { Text("Mulai") }, readOnly = true, colors = dateColors, modifier = Modifier.fillMaxWidth(), trailingIcon = { Icon(Icons.Filled.CalendarToday, null) }, enabled = false) }
                    Box(Modifier.weight(1f).clickable { showTglSelesaiPicker = true }) { OutlinedTextField(value = tanggalSelesai, onValueChange = {}, label = { Text("Selesai") }, readOnly = true, colors = dateColors, modifier = Modifier.fillMaxWidth(), trailingIcon = { Icon(Icons.Filled.CalendarToday, null) }, enabled = false) }
                }
            }
            item { Spacer(modifier = Modifier.height(16.dp))
                ExposedDropdownMenuBox(expanded = isAlasanExpanded, onExpandedChange = { isAlasanExpanded = !isAlasanExpanded }) {
                    OutlinedTextField(value = alasan, onValueChange = {}, readOnly = true, label = { Text("Alasan") }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(isAlasanExpanded) }, colors = cutiInputColors(), modifier = Modifier.fillMaxWidth().menuAnchor())
                    ExposedDropdownMenu(expanded = isAlasanExpanded, onDismissRequest = { isAlasanExpanded = false }) { daftarAlasan.forEach { item -> DropdownMenuItem(text = { Text(item) }, onClick = { alasan = item; isAlasanExpanded = false }) } }
                }
            }
            item { Spacer(modifier = Modifier.height(16.dp)); OutlinedTextField(value = deskripsi, onValueChange = { deskripsi = it }, label = { Text("Deskripsi") }, modifier = Modifier.fillMaxWidth(), colors = cutiInputColors(), minLines = 3) }
            item { Spacer(modifier = Modifier.height(24.dp)); Text("Foto (Opsional)", style = MaterialTheme.typography.titleMedium); Spacer(modifier = Modifier.height(8.dp)); FilePickerBox(fileUri, { imagePickerLauncher.launch("image/*") }, { fileUri = null }, "Upload Surat") }
            item { Spacer(modifier = Modifier.height(32.dp))
                Button(onClick = {
                    if(alasan.isEmpty() || tanggalMulai.isEmpty() || tanggalSelesai.isEmpty()) { Toast.makeText(context, "Data tidak lengkap", Toast.LENGTH_SHORT).show(); return@Button }
                    isLoading = true
                    coroutineScope.launch {
                        try {
                            val token = "Bearer ${context.getSharedPreferences("SITEKAD_PREFS", Context.MODE_PRIVATE).getString("jwt_token", "")}"
                            val api = RetrofitClient.instance // FIX: Gunakan RetrofitClient.instance
                            val partAlasan = alasan.toRequestBody("text/plain".toMediaTypeOrNull())
                            val partMulai = tanggalMulai.toRequestBody("text/plain".toMediaTypeOrNull())
                            val partSelesai = tanggalSelesai.toRequestBody("text/plain".toMediaTypeOrNull())
                            val partKet = deskripsi.toRequestBody("text/plain".toMediaTypeOrNull())
                            val filePart = fileUri?.let { uri -> val s = context.contentResolver.openInputStream(uri); val bytes = s?.readBytes(); MultipartBody.Part.createFormData("suket", "suket.jpg", bytes!!.toRequestBody("image/*".toMediaTypeOrNull())) }

                            val res = api.submitCuti(token, partAlasan, partMulai, partSelesai, partKet, filePart)
                            if(res.isSuccessful) { Toast.makeText(context, "Berhasil", Toast.LENGTH_SHORT).show(); navController.popBackStack() } else Toast.makeText(context, "Gagal", Toast.LENGTH_SHORT).show()
                        } catch(e:Exception){ Toast.makeText(context, "Error: ${e.message}", Toast.LENGTH_SHORT).show() } finally { isLoading = false }
                    }
                }, enabled = !isLoading, modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(12.dp)) { if(isLoading) CircularProgressIndicator(color = Color.White) else Text("AJUKAN") }
            }
        }
    }
}

// ==========================================
// 4. FACE CAMERA LOGIC (ABSEN & REGISTER)
// ==========================================

@androidx.annotation.OptIn(androidx.camera.core.ExperimentalGetImage::class)
@SuppressLint("HardwareIds", "MissingPermission")
@Composable
fun FaceAbsenScreen(navController: NavHostController, viewModel: MainViewModel, isRegistration: Boolean) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var registerStep by remember { mutableStateOf(0) }
    var instructionText by remember { mutableStateOf(if(isRegistration) "Tatap Kamera & Kedipkan Mata" else "Kedip untuk Absen") }

    var isEyeClosed by remember { mutableStateOf(false) }
    var isProcessing by remember { mutableStateOf(false) }

    // Load Model (Bisa error kalau file tflite rusak)
    val faceNetModel = remember {
        try {
            FaceNetModel(context)
        } catch (e: Exception) {
            Toast.makeText(context, "MODEL ERROR: ${e.message}", Toast.LENGTH_LONG).show()
            null
        }
    }

    val faceDetector = remember {
        val options = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
            .setContourMode(FaceDetectorOptions.CONTOUR_MODE_NONE)
            .build()
        FaceDetection.getClient(options)
    }

    val cameraProviderFuture = remember { ProcessCameraProvider.getInstance(context) }
    val executor = remember { Executors.newSingleThreadExecutor() }

    val hasCameraPermission = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}

    if (!hasCameraPermission) {
        LaunchedEffect(Unit) { launcher.launch(Manifest.permission.CAMERA) }
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Izin kamera diperlukan.") }
        return
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(modifier = Modifier.fillMaxSize(), factory = { ctx ->
            val previewView = PreviewView(ctx)
            cameraProviderFuture.addListener({
                val cameraProvider = cameraProviderFuture.get()
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                val imageAnalysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()

                imageAnalysis.setAnalyzer(executor) { imageProxy ->
                    if (isProcessing) { imageProxy.close(); return@setAnalyzer }

                    val mediaImage = imageProxy.image
                    if (mediaImage != null) {
                        val inputImage = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)

                        faceDetector.process(inputImage).addOnSuccessListener { faces ->
                            if (faces.isNotEmpty()) {
                                val face = faces.first()

                                val leftEye = face.leftEyeOpenProbability ?: 1.0f
                                val rightEye = face.rightEyeOpenProbability ?: 1.0f
                                val smileProb = face.smilingProbability ?: 0.0f
                                val headYaw = face.headEulerAngleY

                                if (leftEye < 0.15f && rightEye < 0.15f) isEyeClosed = true

                                var shouldCapture = false

                                if (isRegistration) {
                                    when(registerStep) {
                                        0 -> {
                                            instructionText = "Langkah 1/4: Tatap Depan & Kedip"
                                            if (isEyeClosed && leftEye > 0.8f && rightEye > 0.8f) { shouldCapture = true; isEyeClosed = false }
                                        }
                                        1 -> {
                                            instructionText = "Langkah 2/4: Senyum Lebar :)"
                                            if (smileProb > 0.7f) shouldCapture = true
                                        }
                                        2 -> {
                                            instructionText = "Langkah 3/4: Tengok Kiri Sedikit"
                                            if (headYaw > 20f) shouldCapture = true
                                        }
                                        3 -> {
                                            instructionText = "Langkah 4/4: Tengok Kanan Sedikit"
                                            if (headYaw < -20f) shouldCapture = true
                                        }
                                    }
                                } else {
                                    if (isEyeClosed && leftEye > 0.8f && rightEye > 0.8f) { shouldCapture = true; isEyeClosed = false }
                                }

                                if (shouldCapture && faceNetModel != null) {
                                    isProcessing = true
                                    val bitmap = previewView.bitmap
                                    if (bitmap != null) {
                                        // --- COBA JALANKAN MODEL DAN TANGKAP ERROR ---
                                        try {
                                            val embedding = faceNetModel.getFaceEmbedding(bitmap, face.boundingBox).toList()

                                            // Cek apakah hasilnya 0 semua (Tanda error logika)
                                            val isZero = embedding.all { it == 0f }
                                            if (isZero) {
                                                throw Exception("Output Model 0 Semua! Model tidak kompatibel.")
                                            }

                                            viewModel.setFaceData(embedding, bitmap)

                                            scope.launch {
                                                if (isRegistration) {
                                                    registerFaceToApi(context, embedding) { success, msg ->
                                                        if (success) {
                                                            registerStep++
                                                            if (registerStep > 3) {
                                                                Handler(Looper.getMainLooper()).post {
                                                                    Toast.makeText(context, "Registrasi Selesai!", Toast.LENGTH_LONG).show()
                                                                    navController.popBackStack()
                                                                }
                                                            } else {
                                                                isProcessing = false
                                                                Handler(Looper.getMainLooper()).post { Toast.makeText(context, "Lanjut...", Toast.LENGTH_SHORT).show() }
                                                            }
                                                        } else {
                                                            isProcessing = false
                                                            Handler(Looper.getMainLooper()).post { Toast.makeText(context, "Gagal API: $msg", Toast.LENGTH_SHORT).show() }
                                                        }
                                                    }
                                                } else {
                                                    Handler(Looper.getMainLooper()).post { navController.navigate(Screen.FaceConfirmation.route) }
                                                }
                                            }
                                        } catch (e: Exception) {
                                            isProcessing = false
                                            // INI YANG PENTING: TAMPILKAN ERROR KE LAYAR
                                            val errMsg = "AI Error: ${e.message}"
                                            Log.e("FaceAbsen", errMsg)
                                            Handler(Looper.getMainLooper()).post {
                                                Toast.makeText(context, errMsg, Toast.LENGTH_LONG).show()
                                            }
                                        }
                                    }
                                }
                            }
                        }.addOnCompleteListener { imageProxy.close() }
                    } else imageProxy.close()
                }
                try { cameraProvider.unbindAll(); cameraProvider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_FRONT_CAMERA, preview, imageAnalysis) } catch (e: Exception) { Log.e("Cam", "Error", e) }
            }, ContextCompat.getMainExecutor(ctx))
            previewView
        })

        Box(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier
                .size(320.dp, 400.dp)
                .align(Alignment.Center)
                .border(4.dp, if(isProcessing) Color.Green else Color.White.copy(0.7f), CircleShape) // FIX: Pakai CircleShape untuk Oval
            )

            IconButton(onClick = { navController.popBackStack() }, modifier = Modifier.align(Alignment.TopStart).padding(16.dp).background(Color.Black.copy(0.5f), CircleShape)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White) }

            Card(modifier = Modifier.align(Alignment.BottomCenter).padding(32.dp).fillMaxWidth(), colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surface.copy(0.9f))) {
                Column(modifier = Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(instructionText, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center)
                    Text("Pastikan wajah pas di dalam oval", style = MaterialTheme.typography.bodyMedium)
                    if(isProcessing) LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top=8.dp))
                }
            }
        }
    }
}
@Composable
fun FaceConfirmationScreen(navController: NavHostController, viewModel: MainViewModel) {
    val context = LocalContext.current
    val faceBitmap = viewModel.tempFaceBitmap
    val embedding = viewModel.tempFaceEmbedding

    var locationText by remember { mutableStateOf("Mengambil Lokasi...") }
    var currentLocation by remember { mutableStateOf<Location?>(null) }
    var isSubmitting by remember { mutableStateOf(false) }
    var resultMessage by remember { mutableStateOf<String?>(null) }

    val fusedLocationClient = remember { LocationServices.getFusedLocationProviderClient(context) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        if (ActivityCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            fusedLocationClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, CancellationTokenSource().token)
                .addOnSuccessListener { loc ->
                    if (loc != null) {
                        currentLocation = loc
                        locationText = "Lokasi Terkunci: ${loc.latitude}, ${loc.longitude}"
                    } else {
                        locationText = "Gagal mendapatkan lokasi GPS"
                    }
                }
        } else {
            locationText = "Izin Lokasi Belum Diberikan"
        }
    }

    Scaffold { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text("Konfirmasi Wajah", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(24.dp))

            if (faceBitmap != null) {
                Image(
                    bitmap = faceBitmap.asImageBitmap(),
                    contentDescription = "Captured Face",
                    modifier = Modifier.size(200.dp).clip(RoundedCornerShape(16.dp)).border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(16.dp)),
                    contentScale = ContentScale.Crop
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
            Text(locationText, style = MaterialTheme.typography.bodyMedium, color = if(currentLocation!=null) Color(0xFF2ECC71) else MaterialTheme.colorScheme.error)

            if (resultMessage != null) {
                Spacer(modifier = Modifier.height(16.dp))
                Text(resultMessage!!, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center)
            }

            Spacer(modifier = Modifier.height(32.dp))

            if (isSubmitting) {
                CircularProgressIndicator()
            } else {
                Button(
                    onClick = {
                        if (currentLocation != null && embedding != null) {
                            isSubmitting = true
                            scope.launch {
                                sendFaceDataToApi(context, embedding, currentLocation!!.latitude, currentLocation!!.longitude) { success, msg ->
                                    isSubmitting = false
                                    resultMessage = msg
                                    if (success) {
                                        Toast.makeText(context, "Absen Berhasil!", Toast.LENGTH_LONG).show()
                                        Handler(Looper.getMainLooper()).postDelayed({
                                            navController.popBackStack(Screen.Home.route, false)
                                        }, 2000)
                                    }
                                }
                            }
                        } else {
                            Toast.makeText(context, "Data belum lengkap (Tunggu Lokasi/Wajah)", Toast.LENGTH_SHORT).show()
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    enabled = resultMessage == null && currentLocation != null && embedding != null
                ) {
                    Text("KIRIM ABSENSI", fontWeight = FontWeight.Bold)
                }

                Spacer(modifier = Modifier.height(16.dp))
                TextButton(onClick = { navController.popBackStack() }) {
                    Text("Ambil Ulang Foto")
                }
            }
        }
    }
}

// --- API HELPERS ---

suspend fun sendFaceDataToApi(context: Context, embedding: List<Float>, lat: Double, long: Double, onResult: (Boolean, String) -> Unit) {
    val prefs = context.getSharedPreferences("SITEKAD_PREFS", Context.MODE_PRIVATE)
    val token = "Bearer " + prefs.getString("jwt_token", "")
    val androidId = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
    val request = ScanAbsensiRequest(metode = "FACE", latitude = lat, longitude = long, androidId = androidId, faceEmbedding = embedding)

    try {
        val response = RetrofitClient.instance.scanAbsensi(token, request)
        if (response.isSuccessful) onResult(true, "Absen Berhasil: ${response.body()?.message ?: "OK"}")
        else onResult(false, "Gagal: ${response.errorBody()?.string() ?: "Unknown error"}")
    } catch (e: Exception) { onResult(false, "Error: ${e.message}") }
}

suspend fun registerFaceToApi(context: Context, embedding: List<Float>, onResult: (Boolean, String) -> Unit) {
    val prefs = context.getSharedPreferences("SITEKAD_PREFS", Context.MODE_PRIVATE)
    val token = "Bearer " + prefs.getString("jwt_token", "")
    val request = RegisterFaceRequest(embedding = embedding)

    try {
        val response = RetrofitClient.instance.registerFace(token, request)
        if (response.isSuccessful) onResult(true, "Data Wajah Disimpan!")
        else onResult(false, "Gagal Register: ${response.errorBody()?.string()}")
    } catch (e: Exception) { onResult(false, "Error: ${e.message}") }
}
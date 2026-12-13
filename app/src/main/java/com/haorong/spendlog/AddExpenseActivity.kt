// Haorong Song  3184339
// new expense and edit use this same page
// no expense_id means it's a new one
// I only read the location when I press Save. if I leave, I take the listener off

package com.haorong.spendlog

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AddExpenseActivity : ComponentActivity() {

    private lateinit var db: ExpenseDb
    private var editingId: Long = -1

    private var name by mutableStateOf("")
    private var amountText by mutableStateOf("")
    private var category by mutableStateOf("food")
    private var date by mutableStateOf(LocalDate.now())
    private var note by mutableStateOf("")
    private var showPicker by mutableStateOf(false)
    private var formReady by mutableStateOf(false)
    private var waiting = false
    private var saved = false

    private var locationManager: LocationManager? = null
    private var listener: LocationListener? = null
    private val handler = Handler(Looper.getMainLooper())
    private var giveUp: Runnable? = null

    private val askLocation = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) {
            readThenSave()
        } else {
            Toast.makeText(this, "Location was refused, so this row was not saved.", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        db = ExpenseDb.open(this)

        editingId = intent.getLongExtra("expense_id", -1)
        val state = savedInstanceState
        if (state != null && state.getBoolean("ready")) {
            name = state.getString("name") ?: ""
            amountText = state.getString("amount") ?: ""
            category = state.getString("category") ?: "food"
            val savedDay = state.getString("date")
            if (savedDay != null) date = LocalDate.parse(savedDay)
            note = state.getString("note") ?: ""
            showPicker = state.getBoolean("picker")
            formReady = true
        } else if (editingId >= 0) {
            lifecycleScope.launch {
                val old = withContext(Dispatchers.IO) { db.getOne(editingId) }
                if (old == null) {
                    finish()
                    return@launch
                }
                if (isDestroyed) return@launch
                name = old.name
                amountText = String.format(java.util.Locale.US, "%.2f", old.amount)
                category = old.category
                date = LocalDate.parse(old.date)
                note = old.note
                formReady = true
            }
        } else {
            formReady = true
        }

        val title = if (editingId < 0) "Add expense" else "Edit expense"
        setContent {
            SpendLogTheme {
                if (!formReady) {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .statusBarsPadding()
                            .padding(24.dp),
                    )
                } else {
                    FormPage(
                        title = title,
                        name = name,
                        amountText = amountText,
                        category = category,
                        dateText = showDate(date.toString()),
                        note = note,
                        onName = { name = it },
                        onAmount = { amountText = keepAmount(it) },
                        onCategory = { category = it },
                        onNote = { note = it },
                        onChangeDate = { showPicker = true },
                        onClose = { finish() },
                        onSave = { save() },
                    )
                }
                if (showPicker) {
                    DateBox(
                        start = date,
                        onOk = { picked ->
                            date = picked
                            showPicker = false
                        },
                        onCancel = { showPicker = false },
                    )
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("ready", formReady)
        outState.putString("name", name)
        outState.putString("amount", amountText)
        outState.putString("category", category)
        outState.putString("date", date.toString())
        outState.putString("note", note)
        outState.putBoolean("picker", showPicker)
    }

    override fun onPause() {
        // I left, or I turned the phone. don't leave the listener running
        stopListening()
        super.onPause()
    }

    override fun onDestroy() {
        stopListening()
        super.onDestroy()
    }

    private fun stopListening() {
        val lm = locationManager
        val current = listener
        listener = null
        if (lm != null && current != null) {
            try {
                lm.removeUpdates(current)
            } catch (e: Exception) {
                // already taken off, that's fine
            }
        }
        val pending = giveUp
        giveUp = null
        if (pending != null) handler.removeCallbacks(pending)
        waiting = false
    }

    private fun save() {
        val cleanName = name.trim()
        if (cleanName == "") {
            Toast.makeText(this, "Enter a name", Toast.LENGTH_SHORT).show()
            return
        }
        val amount = amountText.toDoubleOrNull()
        if (amount == null || amount <= 0) {
            Toast.makeText(this, "Enter an amount", Toast.LENGTH_SHORT).show()
            return
        }

        if (editingId >= 0) {
            lifecycleScope.launch {
                val old = withContext(Dispatchers.IO) { db.getOne(editingId) }
                if (isDestroyed) return@launch
                val oldLat = old?.lat
                val oldLng = old?.lng
                if (oldLat != null && oldLng != null) {
                    write(oldLat, oldLng)
                } else {
                    askOrRead()
                }
            }
            return
        }
        askOrRead()
    }

    private fun askOrRead() {
        if (isDestroyed || isFinishing) return
        if (!hasLocationPermission()) {
            askLocation.launch(Manifest.permission.ACCESS_FINE_LOCATION)
            return
        }
        readThenSave()
    }

    private fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
        val coarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION)
        if (fine == PackageManager.PERMISSION_GRANTED) return true
        if (coarse == PackageManager.PERMISSION_GRANTED) return true
        return false
    }

    @SuppressLint("MissingPermission")
    private fun readThenSave() {
        if (isDestroyed || isFinishing) return
        val lm = getSystemService(LOCATION_SERVICE) as LocationManager
        locationManager = lm
        val last = newestFix(lm)
        if (last != null) {
            write(last.latitude, last.longitude)
            return
        }
        val gpsOn = lm.isProviderEnabled(LocationManager.GPS_PROVIDER)
        val netOn = lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        if (!gpsOn && !netOn) {
            Toast.makeText(this, "Turn location on. Nothing was saved.", Toast.LENGTH_LONG).show()
            return
        }
        if (waiting) return
        waiting = true
        Toast.makeText(this, "Reading location...", Toast.LENGTH_SHORT).show()
        val watch = object : LocationListener {
            override fun onLocationChanged(loc: Location) {
                if (!waiting || isDestroyed) return
                takeFix(loc.latitude, loc.longitude)
            }
        }
        listener = watch
        try {
            if (gpsOn) lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 0L, 0f, watch)
            if (netOn) lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 0L, 0f, watch)
        } catch (e: SecurityException) {
            stopListening()
            Toast.makeText(this, "Location was refused, so this row was not saved.", Toast.LENGTH_LONG).show()
            return
        }
        val pending = Runnable {
            if (!waiting || isDestroyed) return@Runnable
            val again = newestFix(lm)
            if (again != null) {
                takeFix(again.latitude, again.longitude)
            } else {
                stopListening()
                if (!isDestroyed) {
                    Toast.makeText(this, "No location yet. Nothing was saved. Press Save again.", Toast.LENGTH_LONG).show()
                }
            }
        }
        giveUp = pending
        handler.postDelayed(pending, 8000)
    }

    private fun takeFix(lat: Double, lng: Double) {
        stopListening()
        if (isDestroyed || isFinishing) return
        write(lat, lng)
    }

    @SuppressLint("MissingPermission")
    private fun newestFix(lm: LocationManager): Location? {
        val names = arrayOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
        var best: Location? = null
        for (i in names.indices) {
            var loc: Location? = null
            try {
                loc = lm.getLastKnownLocation(names[i])
            } catch (e: SecurityException) {
                loc = null
            }
            if (loc == null) continue
            if (best == null || loc.time > best.time) best = loc
        }
        return best
    }

    private fun write(lat: Double, lng: Double) {
        if (saved || isDestroyed || isFinishing) return
        val cleanName = name.trim()
        val amount = amountText.toDoubleOrNull()
        if (amount == null) return
        saved = true
        val day = date.toString()
        val text = note.trim()
        if (editingId < 0) {
            db.insert(cleanName, amount, category, day, text, lat, lng)
        } else {
            db.update(editingId, cleanName, amount, category, day, text, lat, lng)
        }
        finish()
    }
}

// only digits and one dot, two numbers after the dot
private fun keepAmount(raw: String): String {
    var s = ""
    var dot = false
    var after = 0
    for (i in raw.indices) {
        val ch = raw[i]
        if (ch == ',' || ch == '.') {
            if (!dot) {
                s = s + "."
                dot = true
            }
        } else if (ch.isDigit()) {
            if (dot) {
                if (after < 2) {
                    s = s + ch
                    after = after + 1
                }
            } else {
                s = s + ch
            }
        }
    }
    return s
}

@Composable
private fun FormPage(
    title: String,
    name: String,
    amountText: String,
    category: String,
    dateText: String,
    note: String,
    onName: (String) -> Unit,
    onAmount: (String) -> Unit,
    onCategory: (String) -> Unit,
    onNote: (String) -> Unit,
    onChangeDate: () -> Unit,
    onClose: () -> Unit,
    onSave: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .imePadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
        TextButton(onClick = onClose) { Text("Close") }
        Text(text = title, fontSize = 26.sp, modifier = Modifier.padding(bottom = 8.dp))

        OutlinedTextField(
            value = name,
            onValueChange = onName,
            label = { Text("What") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = amountText,
            onValueChange = onAmount,
            label = { Text("Amount") },
            prefix = { Text("€") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
        )

        Text(text = "Category", modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            CatButton("Food", "food", category, onCategory, Modifier.weight(1f))
            CatButton("Transport", "transport", category, onCategory, Modifier.weight(1f).padding(start = 8.dp))
        }
        Row(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
            CatButton("Shopping", "shopping", category, onCategory, Modifier.weight(1f))
            CatButton("Other", "other", category, onCategory, Modifier.weight(1f).padding(start = 8.dp))
        }

        OutlinedTextField(
            value = dateText,
            onValueChange = {},
            readOnly = true,
            label = { Text("Date") },
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
        )
        TextButton(onClick = onChangeDate) { Text("Change date") }

        OutlinedTextField(
            value = note,
            onValueChange = onNote,
            label = { Text("Note") },
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            minLines = 3,
        )
        Text(
            text = "Place is read from the phone when you save.",
            modifier = Modifier.padding(top = 8.dp),
        )
        Button(
            onClick = onSave,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp, bottom = 24.dp),
        ) {
            Text("Save")
        }
    }
}

// green when this is the one I'm saving. outline when it isn't
@Composable
private fun CatButton(
    label: String,
    value: String,
    picked: String,
    onPick: (String) -> Unit,
    modifier: Modifier,
) {
    val on = value == picked
    if (on) {
        Button(
            onClick = { onPick(value) },
            modifier = modifier,
            colors = ButtonDefaults.buttonColors(
                containerColor = Color(0xFF1F4D3A),
                contentColor = Color.White,
            ),
        ) { Text(label) }
    } else {
        OutlinedButton(
            onClick = { onPick(value) },
            modifier = modifier,
        ) { Text(label) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateBox(start: LocalDate, onOk: (LocalDate) -> Unit, onCancel: () -> Unit) {
    val millis = start.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val state = rememberDatePickerState(initialSelectedDateMillis = millis)
    DatePickerDialog(
        onDismissRequest = onCancel,
        confirmButton = {
            TextButton(onClick = {
                val picked = state.selectedDateMillis
                if (picked != null) {
                    onOk(Instant.ofEpochMilli(picked).atZone(ZoneOffset.UTC).toLocalDate())
                } else {
                    onCancel()
                }
            }) { Text("OK") }
        },
        dismissButton = {
            TextButton(onClick = onCancel) { Text("Cancel") }
        },
    ) {
        DatePicker(state = state)
    }
}

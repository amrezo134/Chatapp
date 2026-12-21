package com.creatix.chatapp.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.creatix.chatapp.i18n.I18n
import com.creatix.chatapp.R

/**
 * الموقع المباشر: صاحب الموقع بيكتب موقعه كل شوية في users/{uid}/live/current لمدة 15 دقيقة،
 * وأصحابه بيشوفوه في شريط فوق الشات. بيشتغل طول ما التطبيق مفتوح عند صاحب الموقع (من غير خدمة خلفية).
 */
object LiveLocationSender {
    private const val DURATION_MS = 15 * 60 * 1000L
    private var listener: LocationListener? = null
    private var lm: LocationManager? = null

    @SuppressLint("MissingPermission")
    fun start(ctx: Context) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        stop(ctx)
        val until = System.currentTimeMillis() + DURATION_MS
        val ref = FirebaseFirestore.getInstance().collection("users").document(uid).collection("live").document("current")
        val manager = ctx.applicationContext.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val l = object : LocationListener {
            override fun onLocationChanged(loc: Location) {
                if (System.currentTimeMillis() > until) { stop(ctx); return }
                ref.set(mapOf("lat" to loc.latitude, "lon" to loc.longitude, "until" to until, "at" to System.currentTimeMillis()))
            }
            @Deprecated("old") override fun onStatusChanged(p: String?, s: Int, e: android.os.Bundle?) {}
            override fun onProviderEnabled(p: String) {}
            override fun onProviderDisabled(p: String) {}
        }
        listener = l; lm = manager
        manager.getProviders(true).forEach { p ->
            runCatching { manager.requestLocationUpdates(p, 10_000L, 10f, l, android.os.Looper.getMainLooper()) }
        }
    }

    fun stop(ctx: Context) {
        listener?.let { runCatching { lm?.removeUpdates(it) } }
        listener = null
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        FirebaseFirestore.getInstance().collection("users").document(uid).collection("live").document("current").delete()
    }
}

/** يرجّع دالة بتطلب الإذن لو لازم وبتبدأ الموقع المباشر وبتبعت رسالة تعريفية */
@Composable
fun rememberLiveLocationStarter(onText: (String) -> Unit): () -> Unit {
    val ctx = LocalContext.current
    val cb = rememberUpdatedState(onText)
    fun go() {
        LiveLocationSender.start(ctx)
        cb.value(I18n.s(R.string.i_started_sharing_live_location_15_minutes))
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) go() else Toast.makeText(ctx, I18n.s(R.string.location_permission_needed), Toast.LENGTH_SHORT).show()
    }
    return {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) go()
        else launcher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
    }
}

/** شريط فوق الشات لو الطرف التاني بيشارك موقعه المباشر دلوقتي */
@Composable
fun LiveLocationBanner(otherUid: String, otherName: String, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    var live by remember { mutableStateOf<Triple<Double, Double, Long>?>(null) }
    DisposableEffect(otherUid) {
        val reg = FirebaseFirestore.getInstance().collection("users").document(otherUid)
            .collection("live").document("current")
            .addSnapshotListener { s, _ ->
                val lat = s?.getDouble("lat"); val lon = s?.getDouble("lon"); val until = s?.getLong("until")
                live = if (lat != null && lon != null && until != null && until > System.currentTimeMillis()) Triple(lat, lon, until) else null
            }
        onDispose { reg.remove() }
    }
    val l = live ?: return
    Surface(color = MaterialTheme.colorScheme.primaryContainer, modifier = modifier.fillMaxWidth().clickable {
        val i = Intent(Intent.ACTION_VIEW, Uri.parse("https://maps.google.com/?q=${l.first},${l.second}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { ctx.startActivity(i) }
    }) {
        Text(I18n.s(R.string.sharing_their_live_location_tap_open_map, otherName), modifier = Modifier.padding(10.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

package com.creatix.chatapp.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat

@SuppressLint("MissingPermission")
private fun bestLocation(ctx: Context): Location? {
    val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    return lm.getProviders(true).mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
        .maxByOrNull { it.time }
}

/** يرجّع دالة: لما تتنده بتطلب الإذن لو لازم وتبعت الموقع الحالي كرابط خريطة */
@Composable
fun rememberLocationSharer(onText: (String) -> Unit): () -> Unit {
    val ctx = LocalContext.current
    val cb = rememberUpdatedState(onText)
    fun go() {
        val l = bestLocation(ctx)
        if (l == null) {
            Toast.makeText(ctx, "مش قادر أحدد موقعك. شغّل الـ GPS وجرّب تاني", Toast.LENGTH_LONG).show()
        } else {
            cb.value("\uD83D\uDCCD موقعي: https://maps.google.com/?q=${l.latitude},${l.longitude}")
        }
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) go() else Toast.makeText(ctx, "محتاج إذن الموقع", Toast.LENGTH_SHORT).show()
    }
    return {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) go()
        else launcher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
    }
}

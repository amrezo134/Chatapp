package com.creatix.chatapp.update

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.launch

/**
 * بيتنادى مرة واحدة جوه شجرة الواجهة. بيسأل عن تحديث أول ما التطبيق يفتح، ولو فيه نسخة أحدث
 * بيعرض رسالة فيها "تحديث الآن" و"لاحقًا". التحميل والتثبيت بيحصلوا من هنا.
 */
@Composable
fun UpdatePrompt() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // بنستخدم دورة حياة الـ Activity نفسها (مش محتاجين مكتبة زيادة)
    val activityLifecycle = (context as? ComponentActivity)?.lifecycle

    var info by remember { mutableStateOf<UpdateInfo?>(null) }
    var stage by remember { mutableStateOf("idle") } // idle | perm | downloading | error
    var errorText by remember { mutableStateOf("") }

    // سؤال الـ Worker مرة واحدة عند فتح التطبيق
    LaunchedEffect(Unit) {
        info = UpdateChecker.checkForUpdate(context)
    }

    fun beginDownload(u: UpdateInfo) {
        scope.launch {
            stage = "downloading"
            val id = UpdateChecker.startDownload(context, u)
            if (id == null) {
                errorText = "مش قادر أبدأ التحميل"
                stage = "error"
                return@launch
            }
            if (!UpdateChecker.awaitDownload(context, id)) {
                errorText = "التحميل فشل أو وقف في النص"
                stage = "error"
                return@launch
            }
            val file = UpdateChecker.downloadedFile(context, u)
            if (file == null) {
                errorText = "الملف مش موجود بعد التحميل"
                stage = "error"
                return@launch
            }
            // فحص البصمة: لو الملف ناقص أو اتغيّر منرفضهوش
            if (u.sha256.isNotBlank()) {
                val actual = UpdateChecker.sha256Of(file)
                if (!actual.equals(u.sha256, ignoreCase = true)) {
                    file.delete()
                    errorText = "الملف اللي اتنزّل مش سليم، اتمسح. جرب تاني"
                    stage = "error"
                    return@launch
                }
            }
            stage = "idle"
            try {
                UpdateChecker.install(context, file)
            } catch (e: Exception) {
                errorText = "مش قادر أفتح شاشة التثبيت"
                stage = "error"
            }
        }
    }

    // لما يرجع من شاشة السماح بالتثبيت، نكمل التحميل لوحده
    DisposableEffect(stage) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && stage == "perm") {
                val u = info
                if (u != null && UpdateChecker.canInstall(context)) beginDownload(u)
            }
        }
        activityLifecycle?.addObserver(observer)
        onDispose { activityLifecycle?.removeObserver(observer) }
    }

    val u = info ?: return

    when (stage) {
        "idle" -> AlertDialog(
            onDismissRequest = { info = null }, // "لاحقًا" بالضغط بره كمان
            title = { Text("تحديث متاح — نسخة ${u.versionName}") },
            text = {
                Text(
                    buildString {
                        if (u.notes.isNotBlank()) append(u.notes.trim().take(600)).append("\n\n")
                        if (u.size > 0) append("الحجم: ${UpdateChecker.sizeLabel(u.size)}\n")
                        append("هيتحمّل جوه التطبيق، وبعدها شاشة التثبيت بتاعة أندرويد زي أي تحديث عادي.")
                    }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (UpdateChecker.canInstall(context)) beginDownload(u)
                    else {
                        stage = "perm"
                        UpdateChecker.openInstallPermissionSettings(context)
                    }
                }) { Text("تحديث الآن") }
            },
            dismissButton = {
                TextButton(onClick = { info = null }) { Text("لاحقًا") }
            }
        )

        "perm" -> AlertDialog(
            onDismissRequest = { stage = "idle" },
            title = { Text("محتاجين إذن مرة واحدة") },
            text = {
                Text(
                    "أندرويد لازم يسمح لتطبيق Chatapp إنه يثبّت التحديث. في الشاشة اللي فتحت " +
                        "شغّل \"السماح من المصدر ده\" وارجع، والتحميل هيكمل لوحده.\n\n" +
                        "دي مرة واحدة بس، ومش بتأثر على أي حاجة تانية."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    UpdateChecker.openInstallPermissionSettings(context)
                }) { Text("افتح الإعدادات") }
            },
            dismissButton = {
                TextButton(onClick = { stage = "idle" }) { Text("مش دلوقتي") }
            }
        )

        "downloading" -> AlertDialog(
            onDismissRequest = { }, // مش بنقفلها وهو بينزّل
            title = { Text("بيحمّل التحديث") },
            text = { Text("سايبه ينزّل في الخلفية. لما يخلص هتفتح شاشة التثبيت لوحده.") },
            confirmButton = {
                TextButton(onClick = { stage = "idle"; info = null }) { Text("تمام") }
            }
        )

        "error" -> AlertDialog(
            onDismissRequest = { stage = "idle" },
            title = { Text("التحديث مكملش") },
            text = { Text(errorText.ifBlank { "حصل خطأ غير متوقع" }) },
            confirmButton = {
                TextButton(onClick = { beginDownload(u) }) { Text("حاول تاني") }
            },
            dismissButton = {
                TextButton(onClick = { stage = "idle"; info = null }) { Text("قفل") }
            }
        )
    }
}

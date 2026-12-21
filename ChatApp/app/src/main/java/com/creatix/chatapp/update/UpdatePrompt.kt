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
import com.creatix.chatapp.i18n.I18n
import com.creatix.chatapp.R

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
                errorText = I18n.s(R.string.cant_start_download)
                stage = "error"
                return@launch
            }
            if (!UpdateChecker.awaitDownload(context, id)) {
                errorText = I18n.s(R.string.download_failed_stopped_partway)
                stage = "error"
                return@launch
            }
            val file = UpdateChecker.downloadedFile(context, u)
            if (file == null) {
                errorText = I18n.s(R.string.file_isnt_there_after_downloading)
                stage = "error"
                return@launch
            }
            // فحص البصمة: لو الملف ناقص أو اتغيّر منرفضهوش
            if (u.sha256.isNotBlank()) {
                val actual = UpdateChecker.sha256Of(file)
                if (!actual.equals(u.sha256, ignoreCase = true)) {
                    file.delete()
                    errorText = I18n.s(R.string.downloaded_file_was_broken_deleted_try)
                    stage = "error"
                    return@launch
                }
            }
            stage = "idle"
            try {
                UpdateChecker.install(context, file)
            } catch (e: Exception) {
                errorText = I18n.s(R.string.cant_open_install_screen)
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
            title = { Text(I18n.s(R.string.update_available_version, u.versionName)) },
            text = {
                Text(
                    buildString {
                        if (u.notes.isNotBlank()) append(u.notes.trim().take(600)).append("\n\n")
                        if (u.size > 0) append(I18n.s(R.string.size_n, UpdateChecker.sizeLabel(u.size)))
                        append(I18n.s(R.string.downloads_inside_app_then_androids_install))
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
                }) { Text(I18n.s(R.string.update_now)) }
            },
            dismissButton = {
                TextButton(onClick = { info = null }) { Text(I18n.s(R.string.later_2)) }
            }
        )

        "perm" -> AlertDialog(
            onDismissRequest = { stage = "idle" },
            title = { Text(I18n.s(R.string.one_permission_needed)) },
            text = {
                Text(
                    I18n.s(R.string.android_needs_let_chatapp_install_update) +
                        I18n.s(R.string.turn_allow_source_come_back_download) +
                        I18n.s(R.string.its_one_time_only_doesnt_affect_anything)
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    UpdateChecker.openInstallPermissionSettings(context)
                }) { Text(I18n.s(R.string.open_settings)) }
            },
            dismissButton = {
                TextButton(onClick = { stage = "idle" }) { Text(I18n.s(R.string.not_now)) }
            }
        )

        "downloading" -> AlertDialog(
            onDismissRequest = { }, // مش بنقفلها وهو بينزّل
            title = { Text(I18n.s(R.string.downloading_update)) },
            text = { Text(I18n.s(R.string.keeps_downloading_in_background_when_its)) },
            confirmButton = {
                TextButton(onClick = { stage = "idle"; info = null }) { Text(I18n.s(R.string.ok_2)) }
            }
        )

        "error" -> AlertDialog(
            onDismissRequest = { stage = "idle" },
            title = { Text(I18n.s(R.string.update_didnt_finish)) },
            text = { Text(errorText.ifBlank { I18n.s(R.string.something_unexpected_happened) }) },
            confirmButton = {
                TextButton(onClick = { beginDownload(u) }) { Text(I18n.s(R.string.try_again_3)) }
            },
            dismissButton = {
                TextButton(onClick = { stage = "idle"; info = null }) { Text(I18n.s(R.string.close_2)) }
            }
        )
    }
}

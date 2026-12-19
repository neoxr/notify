package com.neoxr.notify.push

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream

// Persist only the four public client fields needed by Firebase Messaging.
internal class FirebaseClient(
    val project: String, val sender: String, val appId: String, val apiKey: String
) {
    init {
        require(project.matches(Regex("[a-z][a-z0-9-]{4,28}[a-z0-9]")))
        require(sender.matches(Regex("[0-9]+")))
        require(appId.matches(Regex("1:$sender:android:[a-fA-F0-9]+")))
        require(apiKey.matches(Regex("A[\\w-]{38}")))
    }

    fun options(): FirebaseOptions = FirebaseOptions.Builder().setProjectId(project)
        .setGcmSenderId(sender).setApplicationId(appId).setApiKey(apiKey).build()

    fun encode(): ByteArray = JSONObject().put("project", project).put("sender", sender)
        .put("appId", appId).put("apiKey", apiKey).toString().toByteArray()

    companion object {
        fun decode(data: ByteArray): FirebaseClient {
            val json = JSONObject(data.decodeToString())
            return FirebaseClient(json.getString("project"), json.getString("sender"),
                json.getString("appId"), json.getString("apiKey"))
        }

        fun parse(input: InputStream, packageName: String): FirebaseClient {
            val bytes = ByteArray(512 * 1024 + 1)
            var count = 0
            while (count < bytes.size) {
                val n = input.read(bytes, count, bytes.size - count)
                if (n < 0) break
                require(n > 0)
                count += n
            }
            require(count in 1 until bytes.size)
            val root = JSONObject(bytes.decodeToString(0, count).removePrefix("\uFEFF"))
            require(!root.has("private_key") && root.optString("type") != "service_account")
            val info = root.getJSONObject("project_info")
            val client = root.getJSONArray("client").objects().first {
                it.optJSONObject("client_info")?.optJSONObject("android_client_info")
                    ?.optString("package_name") == packageName
            }
            return FirebaseClient(info.getString("project_id"), info.getString("project_number"),
                client.getJSONObject("client_info").getString("mobilesdk_app_id"),
                client.getJSONArray("api_key").objects().map { it.optString("current_key") }.first { it.isNotBlank() })
        }

        private fun JSONArray.objects() = (0 until length()).asSequence().mapNotNull { optJSONObject(it) }
    }
}

internal object FirebaseConfig {
    val project = MutableStateFlow<String?>(null)
    private fun file(context: Context) = AtomicFile(File(context.noBackupFilesDir, "firebase-client.json"))

    // Called before device state is restored, including background service starts.
    fun load(context: Context) {
        val store = file(context)
        val app = runCatching {
            if (store.baseFile.exists() || File(store.baseFile.path + ".bak").exists()) FirebaseApp.initializeApp(context, FirebaseClient.decode(store.readFully()).options())
            else FirebaseApp.initializeApp(context)
        }.getOrNull()
        project.value = app?.options?.projectId
    }

    fun importClient(context: Context, uri: Uri) {
        require(uri.scheme == "content")
        val client = requireNotNull(context.contentResolver.openInputStream(uri)).use {
            FirebaseClient.parse(it, context.packageName)
        }
        val previous = current()
        applyClient(context, client)
        com.neoxr.notify.data.SettingsRepository.get(context).update { settings ->
            val clients = listOfNotNull(client,previous).map { JSONObject(it.encode().decodeToString()) } + objects(settings.clients)
            settings.copy(clients = JSONArray(clients.distinctBy { it.getString("appId") }.take(16)).toString())
        }
    }

    fun current(): FirebaseClient? {
        if (project.value == null) return null
        val options = FirebaseApp.getInstance().options
        return FirebaseClient(requireNotNull(options.projectId), requireNotNull(options.gcmSenderId),
            options.applicationId, requireNotNull(options.apiKey))
    }

    fun applyClient(context: Context, client: FirebaseClient) {
        synchronized(Push) {
            check(Push.device.value == null)
            val store = file(context)
            val previous = runCatching { FirebaseApp.getInstance() }.getOrNull()
            val oldOptions = previous?.options
            val options = client.options()
            val stream = store.startWrite()
            try {
                stream.write(client.encode())
                if (oldOptions != options) {
                    previous?.delete()
                    FirebaseApp.initializeApp(context, options)
                }
                store.finishWrite(stream)
                project.value = client.project
            } catch (e: Exception) {
                store.failWrite(stream)
                if (oldOptions != null && oldOptions != options) {
                    runCatching { FirebaseApp.getInstance().delete() }
                    FirebaseApp.initializeApp(context, oldOptions)
                }
                throw e
            }
        }
    }
}

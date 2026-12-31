package com.sisland.app.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.sisland.app.geometry.Calibration
import com.sisland.app.geometry.MotionFlow
import com.sisland.app.geometry.MotionSettings
import com.sisland.app.state.*
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.flow.first

private val Context.profiles by preferencesDataStore("island")
data class Saved(val onboarded: Boolean,val profiles: Map<String,Calibration>,val options: Options,val hasBackup: Boolean)
enum class Maintenance { BACKUP, RESTORE, RESET }

class CalibrationRepository(private val context: Context) {
    private val switches = context.getSharedPreferences("island_switches", Context.MODE_PRIVATE)
    var userEnabled: Boolean
        get() = switches.getBoolean("userEnabled",false)
        set(value) { switches.edit().putBoolean("userEnabled",value).apply() }

    private val onboarding = booleanPreferencesKey("onboarded")
    private val options = stringPreferencesKey("options")
    private val backup = stringPreferencesKey("backup")
    suspend fun read(): Saved {
        val prefs = context.profiles.data.first()
        val values = mutableMapOf<String, Calibration>()
        for ((key, raw) in prefs.asMap()) {
            if (!key.name.startsWith("profile_") || raw !is String) continue
            Calibration.decode(raw)?.let { values[key.name.removePrefix("profile_")] = it }
        }
        return Saved(prefs[onboarding] ?: false,values,OptionsJson.decode(prefs[options]),prefs[backup]!=null)
    }
    suspend fun save(done: Boolean, changed: Map<String, Calibration>, config: Options) {
        context.profiles.edit { prefs ->
            prefs[options] = OptionsJson.encode(config)
            if (done) prefs[onboarding] = true
            for ((profile, c) in changed) {
                prefs[stringPreferencesKey("profile_$profile")] = c.safe().encode()
            }
        }
    }
    suspend fun maintain(mode: Maintenance): Saved {
        context.profiles.edit { prefs ->
            val fields = prefs.asMap().filterKeys { it.name.startsWith("profile_") || it == options }
            if (mode == Maintenance.BACKUP) {
                prefs[backup] = JSONObject().apply { fields.forEach { (k,v) -> put(k.name,v) } }.toString()
            } else {
                val old = if (mode == Maintenance.RESTORE) JSONObject(requireNotNull(prefs[backup])) else JSONObject()
                fields.keys.forEach { prefs.remove(stringPreferencesKey(it.name)) }
                for (key in old.keys()) if (key.startsWith("profile_") || key == options.name)
                    prefs[stringPreferencesKey(key)] = old.getString(key)
            }
        }
        return read()
    }
}

/** Each backup keeps the same options JSON string as the current preferences. */
internal object OptionsJson {
    fun encode(o: Options) = JSONObject().apply {
        put("preset",o.preset.name); put("side",o.side.name); put("sense",o.sensitivity)
        put("hide",o.hideText); put("banners",o.banners); put("transparent",o.transparent)
        put("lensIdleV2",true)
        put("nativeIconsHidden",o.nativeIconsHidden)
        put("drift",o.drift); put("fullscreen",o.fullscreen)
        put("statusStrip",o.cleanStatus); put("lockStatusStrip",o.cleanLockStatus)
        put("noticeMs",o.noticeMs.bannerRange()); put("eventMs",o.eventMs.bannerRange())
        put("clock24",o.clock24); put("carrier",o.carrier); put("networkLabel",o.networkLabel)
        put("ink",o.ink.name)
        put("torchShortcut",o.torchShortcut); put("referenceEvents",o.referenceEvents)
        put("showLocked",o.showLocked); put("unlockCheck",o.unlockCheck)
        put("keyboard",o.hideKeyboard); put("secure",o.secureCapture); put("spectrum",o.spectrum)
        put("blocked", JSONArray(o.blocked)); put("allowed",JSONArray(o.allowed))
        put("dockTransparency",o.dockTransparency.dockTransparencyRange())
        val motion=o.motion.safe()
        put("motionOpenMs",motion.openMs); put("motionCloseMs",motion.closeMs); put("motionFlow",motion.flow.name)
    }.toString()
    fun decode(json: String?): Options = runCatching {
        val obj = JSONObject(json ?: "{}")
        fun packages(key: String): Set<String> {
            val a = obj.optJSONArray(key) ?: return emptySet()
            return (0 until a.length()).map { a.getString(it) }.toSet()
        }
        // Older builds persisted an opaque idle pill even without an explicit choice.
        // Migrate that default once; a later manual opt-in survives save and restore.
        val lensIdle = !obj.optBoolean("lensIdleV2",false) || obj.optBoolean("transparent",true)
        Options(Preset.entries.firstOrNull { it.name==obj.optString("preset") } ?: Preset.NORMAL,
            Side.valueOf(obj.optString("side","RIGHT")),
            obj.optInt("sense",100).coerceIn(60,160),obj.optBoolean("hide",true),obj.optBoolean("banners",true),
            lensIdle,obj.optBoolean("drift",true),obj.optBoolean("fullscreen",true),
            packages("blocked"), packages("allowed"),obj.optBoolean("keyboard",false),
            obj.optBoolean("secure",false),obj.optBoolean("spectrum",false),
            cleanStatus=obj.optBoolean("statusStrip",false),showLocked=obj.optBoolean("showLocked",true),
            unlockCheck=obj.optBoolean("unlockCheck",true),cleanLockStatus=obj.optBoolean("lockStatusStrip",false),
            noticeMs=obj.optInt("noticeMs",4500).bannerRange(),eventMs=obj.optInt("eventMs",3000).bannerRange(),
            clock24=obj.optBoolean("clock24",false),carrier=obj.optBoolean("carrier",false),
            networkLabel=obj.optBoolean("networkLabel",true),
            torchShortcut=!lensIdle && obj.optBoolean("torchShortcut",false),
            referenceEvents=obj.optBoolean("referenceEvents",obj.optInt("eventMs",3000)==3000),
            ink=StatusInk.entries.firstOrNull { it.name==obj.optString("ink") } ?: StatusInk.AUTO,
            dockTransparency=obj.optInt("dockTransparency",DEFAULT_DOCK_TRANSPARENCY).dockTransparencyRange(),
            nativeIconsHidden=obj.optBoolean("nativeIconsHidden",false),
            motion=MotionSettings(obj.optInt("motionOpenMs",360),obj.optInt("motionCloseMs",420),
                MotionFlow.entries.firstOrNull { it.name==obj.optString("motionFlow") } ?: MotionFlow.SMOOTH).safe())
    }.getOrDefault(Options())
}
